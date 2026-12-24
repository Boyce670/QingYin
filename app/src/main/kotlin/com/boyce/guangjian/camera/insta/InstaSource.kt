// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit.SECONDS

/** Luna Ultra on its own Wi-Fi AP. Originals are JPEG and DNG only. */
internal class InstaSource(
    private val network: Network,
    private val identity: UUID,
    private val expectedSerial: String?,
) : CameraSource {
    private val album = LunaAlbum()
    private val control = Socket(Proxy.NO_PROXY)
    @Volatile private var transfer: Socket? = null
    @Volatile private var closed = false
    override val isClosed get() = closed
    private lateinit var channel: LunaControl
    // A blocked heartbeat must leave a worker free for the deadline.
    private val timer = ScheduledThreadPoolExecutor(2) { task ->
        Thread(task, "Luna heartbeat").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    private fun checkOpen() = lunaCheck(!closed, "Luna connection closed")

    private fun open(socket: Socket, port: Int): DataInputStream {
        checkOpen()
        network.bindSocket(socket)
        socket.soTimeout = 10_000
        socket.connect(InetSocketAddress(LunaHttp.HOST, port), 5_000)
        return DataInputStream(socket.getInputStream().buffered())
    }

    // Also bound a peer sending a trickle of bytes without ever hitting SO_TIMEOUT.
    private fun <T> bounded(socket: Socket, seconds: Long, block: () -> T): T {
        checkOpen()
        val timeout = timer.schedule({ socket.abort() }, seconds, SECONDS)
        try {
            val result = block()
            checkOpen()
            lunaCheck(!socket.isClosed, "Luna request timed out")
            return result
        } finally {
            timeout.cancel(false)
        }
    }

    override suspend fun connect() {
        try {
            val input = open(control, 6666)
            channel = LunaControl(input, control.getOutputStream())
            bounded(control, 15) {
                channel.greet()
                timer.scheduleWithFixedDelay({
                    try {
                        channel.send()
                    } catch (_: IOException) {
                        close()
                    }
                }, 2, 2, SECONDS)
                channel.authorize(identity, expectedSerial)
            }
        } catch (failure: Exception) {
            close()
            throw failure
        }
    }

    override suspend fun nextPage(): CameraPage = bounded(control, 15) {
        album.next { query, optional -> channel.request(13, query, optional) }
    }

    private fun extra(file: CameraFile, type: Byte): ByteArray? = bounded(control, 12) {
        channel.request(11, LunaProto.string(1, album.path(file)) + byteArrayOf(16, type), optional = true)
    }

    override suspend fun preview(file: CameraFile, large: Boolean): ByteArray? {
        // Only one thumbnail resolution is exposed. Never fetch the original for a preview.
        val thumb = LunaThumbnail(extra(file, 2) ?: return null)
        val image = YuvImage(thumb.nv21, ImageFormat.NV21, thumb.width, thumb.height, null)
        val bytes = ByteArrayOutputStream()
        val bounds = Rect(0, 0, thumb.width, thumb.height)
        if (!image.compressToJpeg(bounds, if (large) 94 else 82, bytes)) return null
        checkOpen()
        return bytes.toByteArray()
    }

    override suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit) {
        val path = album.path(file)
        // cmd 13 returns only paths. Prefer per-file metadata over cmd 38's unpaged full inventory.
        val metadataSize = extra(file, 1)?.let { LunaProto(it).number(9) } ?: 0L
        lunaCheck(metadataSize == 0L || file.bytes == 0L || file.bytes == metadataSize)
        val expected = if (metadataSize != 0L) metadataSize else file.bytes
        lunaCheck(expected in 0..LunaHttp.MAX_BYTES)
        Socket(Proxy.NO_PROXY).use { socket ->
            transfer = socket
            try {
                bounded(socket, 300) {
                    val input = open(socket, 80)
                    socket.getOutputStream().write(LunaHttp.get(path))
                    LunaHttp.copy(input, file.isRaw, expected, output, progress)
                }
            } finally {
                transfer = null
            }
        }
    }

    // No writer locks, protocol commands, joins or application stream operations on the UI thread.
    override fun close() {
        closed = true
        control.abort()
        transfer?.abort()
        timer.shutdownNow()
    }

    private fun Closeable.abort() {
        try { close() } catch (_: IOException) { }
    }
}
