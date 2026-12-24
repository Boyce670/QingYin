// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

// Raw HTTP keeps both sockets bound to the same Android Network and directly abortable.
// Only a single unencoded, length-delimited, complete resource is accepted.
internal object LunaHttp {
    const val HOST = "192.168.42.1"
    const val MAX_BYTES = 512L * 1024 * 1024

    fun get(path: String): ByteArray = (
        "GET $path HTTP/1.1\r\nHost: $HOST\r\nRange: bytes=0-\r\n" +
            "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
        ).toByteArray(Charsets.US_ASCII)

    private fun length(input: DataInputStream): Long {
        var budget = 16 * 1024
        fun line(): String {
            val text = StringBuilder()
            while (--budget > 0) {
                val c = input.read()
                if (c == 13) {
                    lunaCheck(input.read() == 10)
                    return text.toString()
                }
                lunaCheck(c in 32..126 || c == 9)
                text.append(c.toChar())
            }
            throw IOException("Excessive Luna HTTP headers")
        }
        val status = line().split(' ', limit = 3)
        lunaCheck(status.size >= 2 && status[0] in listOf("HTTP/1.0", "HTTP/1.1"))
        lunaCheck(status[1] == "200" || status[1] == "206", "Luna photo request failed")
        var size = 0L
        var range: String? = null
        while (true) {
            val line = line()
            if (line.isEmpty()) break
            val name = line.substringBefore(':')
            lunaCheck(':' in line && name.isNotEmpty() && name == name.trim())
            val value = line.substringAfter(':').trim()
            when (name.lowercase(Locale.ROOT)) {
                "content-length" -> {
                    lunaCheck(size == 0L && value.all { it in '0'..'9' })
                    size = value.toLongOrNull() ?: throw IOException("Invalid Luna file size")
                    lunaCheck(size in 8..MAX_BYTES)
                }
                "content-range" -> {
                    lunaCheck(range == null)
                    range = value
                }
                "transfer-encoding" -> throw IOException("Unsupported Luna transfer encoding")
                "content-encoding" -> lunaCheck(value.equals("identity", ignoreCase = true))
            }
        }
        val expectedRange = if (status[1] == "206") "bytes 0-${size - 1}/$size" else null
        lunaCheck(size > 0 && range == expectedRange)
        return size
    }

    fun copy(
        input: DataInputStream, raw: Boolean, expected: Long, output: OutputStream,
        progress: (Long) -> Unit,
    ) {
        val size = length(input)
        lunaCheck(expected == 0L || expected == size, "Luna file size mismatch")
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        val jpeg = if (raw) null else JpegMarkers()
        while (written < size) {
            val count = minOf(size - written, buffer.size.toLong()).toInt()
            input.readFully(buffer, 0, count)
            if (written == 0L) {
                if (raw) checkDng(buffer, size)
                else lunaCheck(buffer[0] == (-1).toByte() && buffer[1] == 0xd8.toByte() && buffer[2] == (-1).toByte())
            }
            jpeg?.accept(buffer, count)
            output.write(buffer, 0, count)
            written += count
            progress(written)
        }
        lunaCheck(jpeg == null || jpeg.ended, "Incomplete Luna JPEG")
        lunaCheck(input.read() == -1, "Excess Luna photo bytes")
    }

    private fun checkDng(buffer: ByteArray, size: Long) {
        // Classic TIFF directory offset and, when in the first block, its entry table.
        val header = ByteBuffer.wrap(buffer)
        when (header.int) {
            0x49492a00 -> header.order(ByteOrder.LITTLE_ENDIAN)
            0x4d4d002a -> Unit
            else -> throw IOException("Invalid Luna DNG")
        }
        val offset = header.int
        lunaCheck(offset.toLong() in 8..(size - 6))
        if (offset <= buffer.size - 2) {
            val entries = header.getShort(offset).toInt() and 0xffff
            lunaCheck(entries > 0 && offset + 6L + entries * 12L <= size)
        }
    }

    // Skip length-prefixed segments (including embedded EXIF JPEGs). Luna may append
    // metadata after the main EOI, and markers can straddle two network blocks.
    private class JpegMarkers {
        private var skip = 0
        private var marker = false
        private var lengthBytes = 0
        private var length = 0
        private var scan = false
        var ended = false
            private set

        fun accept(bytes: ByteArray, count: Int) {
            if (ended) return
            for (i in 0 until count) {
                val b = bytes[i].toInt() and 255
                when {
                    skip > 0 -> skip--
                    lengthBytes > 0 -> {
                        length = length * 256 + b
                        if (--lengthBytes == 0) {
                            lunaCheck(length >= 2)
                            skip = length - 2
                        }
                    }
                    !marker -> marker = b == 255
                    b != 255 -> {
                        marker = false
                        when (b) {
                            0, 1, in 0xd0..0xd8 -> Unit
                            0xd9 -> {
                                lunaCheck(scan, "Missing Luna JPEG scan")
                                ended = true
                                return
                            }
                            else -> {
                                if (b == 0xda) scan = true
                                length = 0
                                lengthBytes = 2
                            }
                        }
                    }
                }
            }
        }
    }
}
