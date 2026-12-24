// Adapted from LAMYW-code/NikonConnect-Android, PtpIpCameraSession and AssetSelection.
// Copyright (c) 2026 Nikon Connect Android contributors (MIT)
package com.boyce.guangjian.camera

import android.net.Network
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.concurrent.thread
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class NikonSource(network: Network) : CameraSource by NikonSession({
    network.socketFactory.createSocket()
})

private const val MAX_PHOTO = 512 * 1024 * 1024
private const val MAX_PREVIEW = 12 * 1024 * 1024
private const val MAX_STORAGES = 4
private const val MAX_HANDLES = 100_000
private const val PAGE_SCAN = 24

// Only close() races the IO caller. Publish each raw socket before the blocking connect.
internal class NikonSession(private val createSocket: () -> Socket) : CameraSource {
    private val sockets = mutableListOf<Socket>()
    @Volatile private var closed = false
    override val isClosed get() = closed
    private lateinit var command: NikonPtp
    private var handles: List<Int>? = null
    private var cursor = 0
    private val photos = mutableMapOf<String, CameraFile>()

    private fun channel(): Socket {
        val socket = createSocket()
        synchronized(sockets) {
            if (closed) {
                socket.close()
                throw IOException("相机连接已关闭。")
            }
            sockets.add(socket)
        }
        val host = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1))
        socket.connect(InetSocketAddress(host, 15740), 8_000)
        socket.soTimeout = 15_000
        socket.tcpNoDelay = true
        return socket
    }

    override suspend fun connect() {
        check(!closed && !::command.isInitialized)
        try {
            command = NikonPtp(channel())
            val connection = command.initCommand()
            val socket = channel()
            val event = NikonPtp(socket)
            event.initEvent(connection)
            socket.soTimeout = 0 // Idle event channels are normal. Closing the socket wakes the reader.
            thread(name = "Nikon-PTP-events", isDaemon = true) {
                try {
                    event.readEvents()
                } catch (_: IOException) {
                    close()
                }
            }
            verifyNikon(command.data(NikonOp.DEVICE_INFO, 256 * 1024))
            command.openSession()
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    // Only a complete OperationResponse leaves the channel reusable after an error.
    private suspend fun <T> connected(block: suspend () -> T): T {
        if (closed || !::command.isInitialized) throw IOException("相机未连接。")
        currentCoroutineContext().ensureActive()
        try {
            return block()
        } catch (error: NikonResponse) {
            throw error
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    private suspend fun listHandles(): List<Int> {
        val ids = readIds(command.data(NikonOp.STORAGE_IDS, 4 + 4 * MAX_STORAGES))
        var remaining = MAX_HANDLES
        val cards = ids.ifEmpty { listOf(-1) }.distinct().map { storage ->
            val card = readIds(command.data(NikonOp.HANDLES, 4 + 4 * remaining, storage, 0, 0))
            remaining -= card.size
            card.asReversed()
        }
        // Newest first, alternating cards so neither slot monopolizes the first page.
        val ordered = linkedSetOf<Int>()
        repeat(cards.maxOf { it.size }) { index ->
            for (card in cards) {
                val handle = card.getOrNull(index) ?: continue
                if (handle != 0 && handle != -1) ordered.add(handle)
            }
        }
        return ordered.toList()
    }

    override suspend fun nextPage(): CameraPage = connected {
        val all = handles ?: listHandles().also { handles = it }
        val files = mutableListOf<CameraFile>()
        val start = System.nanoTime()
        var next = cursor
        while (next < all.size && next - cursor < PAGE_SCAN) {
            val handle = all[next++]
            val info = try {
                command.data(NikonOp.OBJECT_INFO, 4096, handle)
            } catch (error: NikonResponse) {
                if (error.code != 0x2009) throw error // Object removed since enumeration
                null
            }
            if (info != null) parsePhoto(info, handle)?.let(files::add)
            if (System.nanoTime() - start >= 1_500_000_000L) break
        }
        cursor = next
        files.forEach { photos[it.id] = it }
        CameraPage(files, cursor < all.size)
    }

    private fun handle(file: CameraFile): Int {
        require(photos[file.id] == file) { "照片不属于当前相机列表。" }
        return file.id.toUInt().toInt()
    }

    override suspend fun preview(file: CameraFile, large: Boolean): ByteArray? {
        val id = handle(file)
        return connected {
            if (large && !file.isRaw && file.bytes in 1L..MAX_PREVIEW.toLong()) {
                command.data(NikonOp.OBJECT, MAX_PREVIEW, id, expected = file.bytes)
            } else {
                try {
                    command.data(NikonOp.THUMB, MAX_PREVIEW, id).takeIf { it.isNotEmpty() }
                } catch (_: NikonResponse) {
                    null
                }
            }
        }
    }

    override suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit) {
        val id = handle(file)
        connected {
            command.transfer(NikonOp.OBJECT, intArrayOf(id), MAX_PHOTO, file.bytes, output, progress)
        }
    }

    override fun close() {
        val active = synchronized(sockets) {
            if (closed) return
            closed = true
            sockets.toList().also { sockets.clear() }
        }
        active.forEach { runCatching { it.close() } }
    }
}

private fun readIds(bytes: ByteArray): List<Int> {
    val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    nikonCheck(bytes.size >= 4 && bytes.size % 4 == 0)
    val count = input.int
    nikonCheck(count == input.remaining() / 4)
    return List(count) { input.int }
}

private fun ByteBuffer.ptpString(): String {
    nikonCheck(hasRemaining())
    val length = (get().toInt() and 255) * 2
    if (length == 0) return ""
    nikonCheck(length <= remaining())
    val value = String(array(), position(), length - 2, Charsets.UTF_16LE)
    position(position() + length - 2)
    nikonCheck(short.toInt() == 0)
    return value
}

private fun verifyNikon(bytes: ByteArray) {
    val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    nikonCheck(bytes.size >= 11)
    input.position(8)
    input.ptpString() // VendorExtensionDesc
    nikonCheck(input.remaining() >= 2)
    input.short // FunctionalMode
    repeat(5) { // operations, events, properties, capture and image formats
        nikonCheck(input.remaining() >= 4)
        val count = input.int
        nikonCheck(count in 0..input.remaining() / 2)
        input.position(input.position() + 2 * count)
    }
    val manufacturer = input.ptpString().trim().substringBefore(' ')
    if (!manufacturer.equals("NIKON", ignoreCase = true)) {
        throw IOException("设备未识别为尼康相机。")
    }
}

private fun parsePhoto(bytes: ByteArray, handle: Int): CameraFile? {
    nikonCheck(bytes.size >= 53)
    val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    when (input.getShort(4).toInt() and 0xffff) {
        0x3001, 0x300A, 0x300B, 0x300C, 0x300D, 0xB97E -> return null
    }
    val size = input.getInt(8).toLong() and 0xffff_ffffL
    input.position(52) // ObjectInfo fixed fields precede Filename
    val name = input.ptpString()
    if (size > MAX_PHOTO || name.startsWith('.') || name.any { it.isISOControl() || it in "/\\:" }) return null
    // StorageID and ParentObject disambiguate repeated DSC names across cards and folders.
    val folder = "${input.getInt(0)}:${input.getInt(38)}"
    return CameraFile(handle.toUInt().toString(), name, size, folder).takeIf { it.isPhoto }
}
