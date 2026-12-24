// Adapted from https://github.com/petabyt/libfuji (8b1f56bb), src/{fuji.c,fujiptp.h,data.c}.
// Copyright (c) 2026 Daniel Cook (MIT). Kotlin port for GuangJian, GPL-3.0.
package com.boyce.guangjian.camera

import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

internal fun fujiCheck(ok: Boolean) {
    if (!ok) throw IOException("富士相机返回的数据不完整或与请求不符。")
}

internal class FujiResponse(val code: Int) : IOException("富士相机响应 0x${code.toString(16)}")

private fun buffer(size: Int) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN)

// Fuji's init is followed by USB-style PTP containers on the same TCP stream.
// No event channel, endpoint negotiation, HTTP client or camera-supplied address.
internal class FujiPtp(private val socket: Socket) {
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()
    private var transaction = 0

    private fun read(size: Int): ByteBuffer {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val n = input.read(bytes, offset, size - offset)
            if (n <= 0) throw EOFException("富士相机传输中断。")
            offset += n
        }
        return ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    }

    fun hello() {
        val request = buffer(82)
        request.putInt(82).putInt(1).putInt(0x8f53e4f2.toInt())
        request.putInt(0x5d48a5ad).putInt(0x0b7fb287).putInt(0xd0ded5d3.toInt()).putInt(0)
        request.put("QingYin".toByteArray(Charsets.UTF_16LE))
        output.write(request.array())
        val header = read(8)
        val length = header.int
        if (header.int != 2) throw IOException("请在富士相机上确认手机连接。")
        fujiCheck(length in 32..512 && length % 2 == 0)
        val reply = read(length - 8).array()
        val model = String(reply, 20, reply.size - 20, Charsets.UTF_16LE).substringBefore('\u0000')
        fujiCheck(model.none { it.isISOControl() })
        val family = model.trim().uppercase()
        fujiCheck(family.startsWith("FUJIFILM") || family.startsWith("FINEPIX") ||
            family.startsWith("GFX") || family.startsWith("X-") ||
            family.startsWith("XQ") || (family.startsWith("X") && family.getOrNull(1)?.isDigit() == true))
    }

    fun openSession() {
        // Fuji starts both the session and the transaction sequence at one.
        exchange(0x1002, intArrayOf(1))
    }

    fun property(code: Int): ByteArray = data(0x1015, 8192, code)

    fun galleryMode(mode: Int) {
        fujiCheck(mode == 2 || mode == 11)
        set(0xdf01, buffer(2).putShort(mode.toShort()))
    }

    fun galleryVersion(remote: Boolean) {
        val code = if (remote) 0xdf25 else 0xdf22
        val bytes = property(code)
        fujiCheck(bytes.size == 4)
        val version = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).int
        fujiCheck(version > 0)
        set(code, buffer(4).putInt(if (remote) 5 else version))
    }

    fun accurateSize(enable: Boolean) {
        set(0xd227, buffer(2).putShort(if (enable) 1 else 0))
    }

    private fun set(code: Int, value: ByteBuffer) {
        exchange(0x1016, intArrayOf(code), payload = value.array())
    }

    fun info(handle: Int) = data(0x1008, 8192, handle)
    fun thumbnail(handle: Int) = data(0x100a, 4 * 1024 * 1024, handle)
    fun partial(handle: Int, offset: Int, count: Int) = data(0x101b, count, handle, offset, count)

    private fun data(op: Int, limit: Int, vararg params: Int): ByteArray =
        exchange(op, params, limit) ?: throw IOException("富士相机未返回数据。")

    private fun exchange(
        op: Int, params: IntArray, limit: Int = 0, payload: ByteArray? = null
    ): ByteArray? {
        fujiCheck(!socket.isClosed)
        val tx = ++transaction
        val commandSize = 12 + params.size * 4
        val request = buffer(commandSize + if (payload == null) 0 else 12 + payload.size)
        request.putInt(commandSize).putShort(1).putShort(op.toShort()).putInt(tx)
        for (param in params) request.putInt(param)
        if (payload != null) {
            request.putInt(12 + payload.size).putShort(2).putShort(op.toShort()).putInt(tx)
            request.put(payload)
        }
        output.write(request.array())

        var body: ByteArray? = null
        while (true) {
            val length = read(4).int
            fujiCheck(length >= 12)
            val header = read(8)
            val type = header.short.toInt()
            val code = header.short.toInt() and 0xffff
            fujiCheck(header.int == tx)
            val size = length - 12
            when (type) {
                2 -> {
                    fujiCheck(limit > 0 && body == null && code == op && size <= limit)
                    body = read(size).array()
                }
                3 -> {
                    fujiCheck(size <= 20 && size % 4 == 0)
                    val result = read(size)
                    if (code != 0x2001) throw FujiResponse(code)
                    if (op == 0x101b && size > 0) fujiCheck(result.int == body?.size)
                    return body
                }
                else -> throw IOException("无法识别富士相机响应。")
            }
        }
    }
}
