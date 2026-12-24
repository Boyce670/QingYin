// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LunaHttpTest {
    // Synthetic marker stream with an embedded thumbnail in APP1, followed by a scan.
    private val start = byteArrayOf(-1, -40, -1, -31, 0, 6, -1, -40, -1, -39, -1, -38, 0, 8) + ByteArray(6)
    private val jpeg = start + byteArrayOf(1, 2, -1, -39)
    private fun reply(
        bytes: ByteArray = jpeg,
        headers: String = "Content-Length: ${bytes.size}",
        status: Int = 200,
    ): DataInputStream {
        val head = "HTTP/1.1 $status Response\r\n$headers\r\n\r\n"
        return DataInputStream((head.encodeToByteArray() + bytes).inputStream())
    }

    @Test fun acceptsWholeRangeAcrossMarkerBoundaryAndReportsActualWrites() {
        val image = start + ByteArray(65535 - start.size) + byteArrayOf(-1, -39, 1, 2)
        val headers = "Content-Length: ${image.size}\r\nContent-Range: bytes 0-${image.lastIndex}/${image.size}"
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Long>()
        LunaHttp.copy(reply(image, headers, 206), false, image.size.toLong(), out) {
            assertEquals(out.size().toLong(), it)
            progress.add(it)
        }
        assertEquals(listOf(65536L, image.size.toLong()), progress)
        assertContentEquals(image, out.toByteArray())
    }

    @Test fun rejectsIncompleteAmbiguousOrRedirectedResponses() {
        val length = "Content-Length: ${jpeg.size}"
        for (bad in listOf(
            reply(status = 302), reply(status = 401), reply(status = 206),
            reply(jpeg, "$length\r\nContent-Range: bytes 0-${jpeg.lastIndex}/999", 206),
            reply(jpeg, "$length\r\nTransfer-Encoding: chunked"),
            reply(jpeg, "$length\r\nContent-Encoding: gzip"), reply(jpeg, "$length\r\n$length"),
            reply(jpeg, "Content-Length: 99999999999999999999"), reply(jpeg, "Content-Length: 536870913"),
            reply(jpeg, "X: " + "a".repeat(17000)), reply(jpeg, "Connection: close"),
            reply(jpeg.copyOf(jpeg.size - 1), length), reply(jpeg + 1.toByte(), length),
            reply(start), reply(ByteArray(24)),
        )) {
            assertFailsWith<IOException> { LunaHttp.copy(bad, false, 0, ByteArrayOutputStream()) {} }
        }
        assertFailsWith<IOException> { LunaHttp.copy(reply(), false, 1, ByteArrayOutputStream()) {} }
    }

    @Test fun failedWriteDoesNotReportProgress() {
        val sink = object : OutputStream() {
            override fun write(b: Int) { throw IOException("Full") }
        }
        assertFailsWith<IOException> { LunaHttp.copy(reply(), false, 0, sink) { error("Unwritten progress") } }
    }

    @Test fun checksBothTiffByteOrdersAndDirectoryBounds() {
        for (order in listOf(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN)) {
            val magic = if (order == ByteOrder.BIG_ENDIAN) 0x4d4d else 0x4949
            val file = ByteBuffer.allocate(26).order(order).putShort(magic.toShort())
                .putShort(42).putInt(8).putShort(1)
            val out = ByteArrayOutputStream()
            LunaHttp.copy(reply(file.array()), true, 26, out) {}
            assertContentEquals(file.array(), out.toByteArray())
            file.putInt(4, Int.MAX_VALUE)
            assertFailsWith<IOException> { LunaHttp.copy(reply(file.array()), true, 0, out) {} }
            file.putInt(4, 8).putShort(8, 2)
            assertFailsWith<IOException> { LunaHttp.copy(reply(file.array()), true, 0, out) {} }
        }
    }
}
