// Adapted from NikonConnect-Android ptp-core and PtpIpCameraSession.kt (MIT).
// Copyright (c) 2026 Nikon Connect Android contributors
package com.boyce.guangjian.camera

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class NikonOp(val code: Int) {
    DEVICE_INFO(0x1001), OPEN_SESSION(0x1002), STORAGE_IDS(0x1004), HANDLES(0x1007),
    OBJECT_INFO(0x1008), OBJECT(0x1009), THUMB(0x100A),
}

internal class NikonResponse(val code: Int) : IOException(
    if (code == 0x2019) "尼康相机忙，请稍后重试。" else "相机返回错误 0x${code.toString(16)}",
)

private const val RESPONSE = 7
private const val START_DATA = 9
private const val DATA = 10
private const val END_DATA = 12
private val initiator = UUID.randomUUID()

internal fun nikonCheck(valid: Boolean) {
    if (!valid) throw IOException("尼康相机返回的 PTP/IP 数据无效或不完整。")
}

internal class NikonPtp(private val socket: Socket) {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = socket.getOutputStream()
    private val buffer = ByteArray(64 * 1024)
    private var transaction = 0
    private var payload = 0

    private fun send(type: Int, size: Int = 0, body: ByteBuffer.() -> Unit = {}) {
        val packet = ByteBuffer.allocate(8 + size).order(LITTLE_ENDIAN)
        packet.putInt(packet.capacity()).putInt(type)
        packet.body()
        output.write(packet.array())
        output.flush()
    }

    private fun int() = Integer.reverseBytes(input.readInt())

    private fun checkOpen() {
        if (socket.isClosed) throw IOException("相机连接已关闭。")
    }

    private fun header(): Int {
        checkOpen()
        val length = int()
        nikonCheck(length >= 8)
        payload = length - 8
        return int()
    }

    fun initCommand(): Int {
        val name = "QingYin\u0000".toByteArray(Charsets.UTF_16LE)
        send(1, 20 + name.size) {
            putLong(initiator.mostSignificantBits).putLong(initiator.leastSignificantBits)
            put(name).putInt(0x0001_0000)
        }
        val type = header()
        if (type == 5) throw IOException("相机拒绝了 PTP/IP 连接。")
        nikonCheck(type == 2 && payload in 26..536 && payload % 2 == 0)
        val connection = int()
        input.readFully(buffer, 0, payload - 10) // GUID and responder name, excluding terminator
        nikonCheck(input.readShort().toInt() == 0)
        nikonCheck(int() ushr 16 == 1)
        return connection
    }

    fun initEvent(connection: Int) {
        send(3, 4) { putInt(connection) }
        nikonCheck(header() == 4 && payload == 0)
    }

    fun readEvents() {
        while (true) {
            when (header()) {
                8 -> {
                    nikonCheck(payload in 6..18)
                    input.readFully(buffer, 0, payload)
                }
                13 -> {
                    nikonCheck(payload == 0)
                    send(14)
                }
                else -> throw IOException("无效的 PTP/IP 事件。")
            }
        }
    }

    private fun request(op: NikonOp, params: IntArray) {
        transaction++
        send(6, 10 + params.size * 4) {
            putInt(1).putShort(op.code.toShort()).putInt(transaction)
            params.forEach { putInt(it) }
        }
    }

    private fun response(type: Int) {
        nikonCheck(type == RESPONSE && payload in 6..26 && (payload - 6) % 4 == 0)
        val code = java.lang.Short.reverseBytes(input.readShort()).toInt() and 0xffff
        nikonCheck(int() == transaction)
        input.readFully(buffer, 0, payload - 6)
        if (code != 0x2001) throw NikonResponse(code)
    }

    fun openSession() {
        request(NikonOp.OPEN_SESSION, intArrayOf(1))
        response(header())
    }

    suspend fun data(op: NikonOp, limit: Int, vararg params: Int, expected: Long = 0): ByteArray {
        val bytes = ByteArrayOutputStream()
        transfer(op, params, limit, expected, bytes) {}
        return bytes.toByteArray()
    }

    suspend fun transfer(
        op: NikonOp,
        params: IntArray,
        limit: Int,
        expected: Long,
        sink: OutputStream,
        progress: (Long) -> Unit,
    ) {
        val context = currentCoroutineContext()
        context.ensureActive()
        request(op, params)
        val first = header()
        if (first == RESPONSE) {
            response(first)
            nikonCheck(op == NikonOp.THUMB)
            return
        }
        nikonCheck(first == START_DATA && payload == 12 && int() == transaction)
        val total = java.lang.Long.reverseBytes(input.readLong())
        nikonCheck(total in 0L..limit.toLong() && (expected == 0L || total == expected))
        nikonCheck(total > 0 || op == NikonOp.THUMB)
        var written = 0L
        var packets = 0
        while (true) {
            val type = header()
            nikonCheck(++packets <= 1_000_000 && (type == DATA || type == END_DATA))
            nikonCheck(payload >= 4 && int() == transaction)
            var left = payload - 4
            // Check the entire frame before forwarding even its first byte.
            nikonCheck(left.toLong() <= total - written)
            if (type == END_DATA) nikonCheck(written + left == total) else nikonCheck(left > 0)
            while (left > 0) {
                context.ensureActive()
                val count = minOf(left, buffer.size)
                input.readFully(buffer, 0, count)
                checkOpen()
                sink.write(buffer, 0, count)
                written += count
                progress(written)
                left -= count
            }
            if (type == END_DATA) break
        }
        response(header())
        context.ensureActive()
        checkOpen()
        sink.flush()
    }
}
