// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LunaProtocolTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.input() = DataInputStream(inputStream())
    private val identity = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
    private val greeting = hex("55434432010c050100000000112834b2")

    @Test fun capturedWireAndLengthChecks() {
        // Sanitized fixtures from OpenCine Tests/Insta360ProtocolTests/ProtocolTests.swift.
        assertContentEquals(greeting, LunaWire.packet(1))
        val get = hex("55434432010c04100f0000000800020100008000000830080f080b7c008e7c")
        val request = LunaWire.message(8, Int.MIN_VALUE or 1, hex("0830080f080b"))
        assertContentEquals(get, LunaWire.packet(16, request))
        assertContentEquals(request, LunaWire.read(get.input(), 15).array())
        get[14] = 1
        assertFailsWith<IOException> { LunaWire.read(get.input(), 15) }
        for (length in listOf(-1, 1, 16, Int.MAX_VALUE)) {
            val bad = ByteBuffer.wrap(get).order(LITTLE_ENDIAN).putInt(8, length).array()
            assertFailsWith<IOException> { LunaWire.read(bad.input(), 15) }
        }
        for (bad in listOf("0880", "0affffffffffffffffff01", "08ffffffffffffffffff02", "0a02ff")) {
            assertFailsWith<IOException> { LunaProto(hex(bad)) }
        }
    }

    private fun response(id: Int, body: ByteArray, code: Int = 200) =
        LunaWire.packet(id, LunaWire.message(code, id, body))

    private fun info(serial: String?, model: String = "Insta360 Luna Ultra"): ByteArray {
        val options = LunaProto.string(48, model) + (serial?.let { LunaProto.string(15, it) } ?: byteArrayOf())
        return response(1, byteArrayOf(18, options.size.toByte()) + options)
    }

    @Test fun authorizedHandoffAndAlbumMode() {
        val replies = greeting + info("TEST") + greeting + response(0, byteArrayOf(), 8198) +
            response(2, byteArrayOf()) + response(3, byteArrayOf())
        val out = ByteArrayOutputStream()
        val control = LunaControl(replies.input(), out)
        control.greet()
        control.authorize(identity, "TEST")
        val wire = out.toByteArray().input()
        assertContentEquals(hex("11000000060000affaaffaaffaaffaaffa"), ByteArray(17).also { wire.readFully(it) })
        assertFalse(LunaWire.read(wire, 0).hasRemaining())
        fun message() = LunaWire.read(wire, 256).array()
        assertContentEquals(hex("0800020100008000000830080f081e"), message())
        val uuid = identity.toString().uppercase()
        assertContentEquals(hex("270002020000800000") + LunaProto.string(1, uuid) +
            hex("1001") + LunaProto.string(3, uuid), message())
        assertContentEquals(hex("7600020300008000000801"), message())
        assertEquals(-1, wire.read())
    }

    @Test fun failedIdentityCheckNeverSendsUuid() {
        for (reply in listOf(info("OTHER"), info(null), info("TEST", "Other camera"))) {
            val out = ByteArrayOutputStream()
            val control = LunaControl(reply.input(), out)
            assertFailsWith<IOException> { control.authorize(identity, "TEST") }
            val wire = out.toByteArray().input()
            LunaWire.read(wire, 256)
            assertEquals(-1, wire.read())
        }
    }

    @Test fun savedWifiStillRequiresTcpApproval() {
        for (denied in listOf(response(2, hex("0801")), response(3, byteArrayOf()),
            response(2, hex("08010800")), response(2, byteArrayOf(), 500))) {
            val out = ByteArrayOutputStream()
            val control = LunaControl((info(null) + denied).input(), out)
            assertFailsWith<IOException> { control.authorize(identity, null) }
            val wire = out.toByteArray().input()
            repeat(2) { LunaWire.read(wire, 256) }
            assertEquals(-1, wire.read())
        }
    }

    @Test fun thumbnailUsesValidatedNv12Dimensions() {
        val header = ByteBuffer.allocate(40).order(LITTLE_ENDIAN).putInt(1).putInt(46)
            .putInt(16, 2).putInt(20, 2)
        val data = header.array() + hex("010203040506")
        assertContentEquals(hex("010203040605"), LunaThumbnail(data).nv21)
        for (width in listOf(-2, 0, 1, 4, Int.MAX_VALUE)) {
            ByteBuffer.wrap(data).order(LITTLE_ENDIAN).putInt(16, width)
            assertFailsWith<IOException> { LunaThumbnail(data) }
        }
    }

    private fun page(vararg paths: String, total: Int = paths.size): ByteArray =
        paths.fold(byteArrayOf()) { b, path -> b + LunaProto.string(1, path) } +
            byteArrayOf(16) + LunaProto.varint(total)

    @Test fun offsetsCountVideosAndOnlyListedDcimPhotosAreAdmitted() {
        val jpg = "/storage_internal/DCIM/Camera01/IMG_1.JPG"
        val dng = "/storage_sd/DCIM/Camera01/IMG_1.dng"
        val album = LunaAlbum()
        val pages = listOf(
            "080218402002" to page("/DCIM/VID.mp4", jpg, total = 3),
            "0802100218402002" to page(jpg, total = 3),
            "080318402002" to page("/DCIM/IMG_1.raw", "/DCIM/IMG_1.insp"),
            "080218402003" to page("//evil/DCIM/x.jpg", "/DCIM/../x.jpg", "/DCIM/%2e%2e/x.jpg",
                "/DCIM/x\r\nHostevil.jpg", "http://evil/DCIM/x.jpg", "/DCIM/x.jpg?next=y.jpg"),
            "080318402003" to page(dng),
        ).iterator()
        fun next() = album.next { query, _ ->
            val (expected, result) = pages.next()
            assertContentEquals(hex(expected), query)
            result
        }
        val first = next()
        assertTrue(first.hasMore)
        assertEquals(jpg, album.path(first.files.single()))
        assertFailsWith<IOException> { album.path(CameraFile("/DCIM/other.jpg", "other.jpg")) }
        val last = next()
        assertFalse(last.hasMore)
        assertEquals(dng, album.path(last.files.single()))
        assertTrue(last.files.single().isRaw)
        assertEquals(CameraPage(emptyList(), false), next())
    }

    @Test fun pageWorkAndNonAdvancingListsAreBounded() {
        val album = LunaAlbum()
        var calls = 0
        val empty = album.next { _, _ -> page("/DCIM/VID_${++calls}.mp4", total = 10) }
        assertEquals(4, calls)
        assertTrue(empty.hasMore && empty.files.isEmpty())
        assertFailsWith<IOException> { album.next { _, _ -> page("/DCIM/VID_4.mp4", total = 10) } }
        assertFailsWith<IOException> { LunaAlbum().next { _, _ -> page(*Array(65) { "/DCIM/X.jpg" }) } }
        assertFailsWith<IOException> { LunaAlbum().next { _, _ -> page(total = Int.MAX_VALUE) } }
    }
}
