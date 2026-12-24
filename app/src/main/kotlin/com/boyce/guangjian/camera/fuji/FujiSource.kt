// Adapted from https://github.com/petabyt/libfuji (8b1f56bb), src/{fuji.c,fuji.h,fujiptp.h,module.c}.
// Copyright (c) 2026 Daniel Cook (MIT). Kotlin port for GuangJian, GPL-3.0.
/*
MIT License

Copyright (c) 2026 Daniel Cook

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
package com.boyce.guangjian.camera

import android.net.Network
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ALBUM = 2
private const val REMOTE_CAPABLE = 6
private const val REMOTE_ALBUM = 11
private const val MAX_OBJECTS = 100_000
private const val MAX_FILE = 512 * 1024 * 1024
private const val MAX_PARTIAL = 1024 * 1024
private val rafHeader = "FUJIFILMCCD-RAW ".toByteArray(Charsets.US_ASCII)
private val jpgHeader = byteArrayOf(-1, -40, -1)

internal class FujiSource(network: Network) : CameraSource by FujiSession(
    Socket(Proxy.NO_PROXY), network::bindSocket
)

// One session per user-selected Wi-Fi network. CameraAlbum serializes operations.
// The socket exists before bind/connect, so close never waits on an IO lock.
internal class FujiSession(
    private val socket: Socket,
    private val bind: (Socket) -> Unit
) : CameraSource {
    private val closed = AtomicBoolean()
    override val isClosed get() = closed.get()
    private lateinit var wire: FujiPtp
    private var state = -1
    private var count = -1
    private var cursor = 1
    private val listed = mutableMapOf<String, CameraFile>()

    override fun close() {
        if (closed.compareAndSet(false, true)) runCatching { socket.close() }
    }

    // SO_TIMEOUT limits idle reads. A separate deadline also bounds slow streams
    // and blocked writes. Never reuse a possibly desynchronized session.
    private suspend fun <T> operation(seconds: Long, block: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            fujiCheck(!isClosed)
            val timeout = launch(Dispatchers.Default) {
                delay(seconds * 1000)
                close()
            }
            try {
                val result = block()
                fujiCheck(!isClosed)
                result
            } catch (failure: Throwable) {
                close()
                throw failure
            } finally {
                timeout.cancel()
            }
        }

    override suspend fun connect() = operation(60) {
        check(!::wire.isInitialized)
        bind(socket)
        val camera = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 0, 1))
        socket.connect(InetSocketAddress(camera, 55740), 8000)
        socket.tcpNoDelay = true
        socket.soTimeout = 30_000 // the body may prompt the user during init or mode selection
        wire = FujiPtp(socket)
        wire.hello()
        delay(60)
        wire.openSession()
        events()
        while (state == -1 || state == 0) {
            delay(150)
            events()
        }
        // Only negotiate the album itself. Never request remote control, set
        // CameraState, start capture, or emulate a Bluetooth/XApp handover.
        val mode = when (state) {
            ALBUM -> ALBUM
            REMOTE_CAPABLE, REMOTE_ALBUM -> REMOTE_ALBUM
            else -> throw IOException("请选择富士相机的手机浏览照片模式。")
        }
        wire.galleryMode(mode)
        events()
        fujiCheck(state == mode || (mode == REMOTE_ALBUM && state == REMOTE_CAPABLE))
        wire.galleryVersion(mode == REMOTE_ALBUM)
        events()
        if (state != mode) throw IOException("机身未开放无线相册。")
        if (count < 0) {
            val bytes = wire.property(0xd222)
            fujiCheck(bytes.size == 4)
            count = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).int
        }
        fujiCheck(count in 0..MAX_OBJECTS)
        socket.soTimeout = 15_000
    }

    private fun events() {
        val packet = ByteBuffer.wrap(wire.property(0xd212)).order(LITTLE_ENDIAN)
        fujiCheck(packet.remaining() >= 2)
        val n = packet.short.toInt() and 0xffff
        fujiCheck(packet.remaining() == n * 6)
        repeat(n) {
            val key = packet.short.toInt() and 0xffff
            val value = packet.int
            when (key) {
                0xdf00 -> {
                    fujiCheck(value in 0..0xffff)
                    state = value
                }
                0xd222 -> {
                    fujiCheck(value in 0..MAX_OBJECTS)
                    count = value
                }
            }
        }
    }

    private fun checkAlbum() {
        val previous = state
        val total = count
        events()
        fujiCheck(state == previous && count == total && (state == ALBUM || state == REMOTE_ALBUM))
    }

    override suspend fun nextPage(): CameraPage = operation(45) {
        fujiCheck(count >= 0)
        val files = mutableListOf<CameraFile>()
        val end = minOf(count + 1, cursor + 24)
        while (cursor < end) {
            currentCoroutineContext().ensureActive()
            val photo = try {
                photoInfo(cursor)
            } catch (response: FujiResponse) {
                if (response.code != 0x2009) throw response
                null // removed or unavailable handle
            }
            if (photo != null) {
                listed[photo.id] = photo
                files.add(photo)
            }
            cursor++
        }
        CameraPage(files, cursor <= count)
    }

    private fun handle(file: CameraFile): Int {
        require(listed[file.id] == file) { "照片不属于当前富士相册。" }
        return file.id.toInt()
    }

    override suspend fun preview(file: CameraFile, large: Boolean): ByteArray? {
        val id = handle(file)
        return operation(25) {
            // Some bodies require GetObjectInfo immediately before GetThumb.
            // Both preview sizes use the camera thumbnail. Never fetch an original on scroll.
            try {
                if (photoInfo(id) != file) return@operation null
                wire.thumbnail(id).takeIf { it.hasPrefix(jpgHeader) }
            } catch (response: FujiResponse) {
                if (response.code !in setOf(0x2005, 0x2009, 0x2010, 0x2019)) throw response
                null
            }
        }
    }

    override suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit) {
        val id = handle(file)
        operation(600) {
            checkAlbum()
            // Normal gallery ObjectInfo often contains a placeholder length.
            // D227 requests the real transfer size. Never request D226's small proxy.
            wire.accurateSize(true)
            val actual = photoInfo(id, accurate = true) ?: throw IOException("富士照片不可用。")
            fujiCheck(actual.copy(bytes = 0) == file && actual.bytes in 1L..MAX_FILE.toLong())
            val raf = file.extension == "raf"
            if (raf) wire.accurateSize(false) // libfuji clears D227 before non-JPEG data
            transfer(id, actual.bytes.toInt(), raf, output, progress)
            checkAlbum()
            if (!raf) wire.accurateSize(false)
        }
    }

    private suspend fun transfer(
        id: Int, size: Int, raf: Boolean, output: OutputStream, progress: (Long) -> Unit
    ) {
        val header = if (raf) rafHeader else jpgHeader
        var offset = 0
        var tail = 0
        var chunks = 0
        while (offset < size) {
            currentCoroutineContext().ensureActive()
            fujiCheck(++chunks <= 4096)
            val data = wire.partial(id, offset, minOf(MAX_PARTIAL, size - offset))
            fujiCheck(data.isNotEmpty())
            if (offset < header.size) {
                for (i in 0 until minOf(data.size, header.size - offset)) {
                    fujiCheck(data[i] == header[offset + i])
                }
            }
            if (!raf) {
                for (i in maxOf(0, data.size - 2) until data.size) {
                    tail = ((tail shl 8) or (data[i].toInt() and 255)) and 0xffff
                }
            }
            offset += data.size
            if (offset == size) fujiCheck(if (raf) size >= 108 else size >= 5 && tail == 0xffd9)
            output.write(data)
            progress(offset.toLong())
        }
        fujiCheck(offset == size)
    }

    private fun photoInfo(id: Int, accurate: Boolean = false): CameraFile? {
        val info = ByteBuffer.wrap(wire.info(id)).order(LITTLE_ENDIAN)
        fujiCheck(info.remaining() >= 53)
        val format = info.getShort(4).toInt() and 0xffff
        val length = (info.get(52).toInt() and 255) * 2
        if (length == 0) return null
        fujiCheck(53 + length <= info.limit() && info.getShort(51 + length).toInt() == 0)
        val name = String(info.array(), 53, length - 2, Charsets.UTF_16LE)
        if (name.startsWith('.') || name.toByteArray().size !in 5..220 ||
            name.any { it.isISOControl() || it in "/\\:*?\"<>|\ufffd" }) return null
        when (name.substringAfterLast('.').lowercase()) {
            "jpg", "jpeg" -> if (format != 0x3801 && format != 0x3808) return null
            "raf" -> if (format != 0xb103 && format != 0x3000 && format != 0x3800) return null
            else -> return null
        }
        val size = if (accurate) info.getInt(8).toLong() and 0xffffffffL else 0L
        val folder = "${info.getInt(0)}:${info.getInt(38)}"
        return CameraFile(id.toString(), name, size, folder)
    }
}

private fun ByteArray.hasPrefix(prefix: ByteArray) =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
