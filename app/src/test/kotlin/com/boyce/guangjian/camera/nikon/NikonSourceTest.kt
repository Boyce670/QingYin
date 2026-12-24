package com.boyce.guangjian.camera

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

class NikonSourceTest {
    private fun ints(vararg values: Int) = ByteBuffer.allocate(values.size * 4).order(LITTLE_ENDIAN)
        .apply { values.forEach { putInt(it) } }.array()

    private fun packet(type: Int, body: ByteArray = byteArrayOf()) = ints(body.size + 8, type) + body
    private fun start(tx: Int, size: Int) = packet(9, ints(tx, size, 0))
    private fun end(tx: Int, bytes: ByteArray) = packet(12, ints(tx) + bytes)
    private fun ok(tx: Int) = packet(7, byteArrayOf(1, 32) + ints(tx))
    private fun data(tx: Int, bytes: ByteArray) = start(tx, bytes.size) + end(tx, bytes) + ok(tx)
    private fun string(value: String) = byteArrayOf((value.length + 1).toByte()) +
        (value + "\u0000").toByteArray(Charsets.UTF_16LE)

    private fun handshake(maker: String = "NIKON CORPORATION") =
        packet(2, ints(42) + ByteArray(18) + ints(65536)) +
            data(1, ByteArray(31) + string(maker)) + ok(2)

    private fun info(tx: Int, name: String, size: Int = 3, format: Int = 0x3801) =
        data(tx, ints(1, format, size) + ByteArray(40) + string(name))

    // No Android calls or real network. Block at EOF only where a test models a live socket.
    private class ScriptSocket(bytes: ByteArray, block: Boolean = false) : Socket() {
        val sent = ByteArrayOutputStream()
        val waiting = CountDownLatch(1)
        private val released = CountDownLatch(if (block) 1 else 0)
        private val source = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (available() == 0) {
                    waiting.countDown()
                    released.await(5, TimeUnit.SECONDS)
                }
                return super.read(b, off, len)
            }
        }

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            assertEquals(InetSocketAddress("192.168.1.1", 15740), endpoint)
            assertTrue(timeout > 0)
        }

        override fun setSoTimeout(timeout: Int) {}
        override fun setTcpNoDelay(on: Boolean) {}
        override fun getInputStream(): java.io.InputStream = source
        override fun getOutputStream() = sent
        override fun close() {
            super.close()
            released.countDown()
        }
    }

    private fun session(command: ScriptSocket, event: ScriptSocket = ScriptSocket(packet(4), true)): NikonSession {
        val sockets = listOf(command, event).iterator()
        return NikonSession { sockets.next() }
    }

    @Test fun twoSlotsFilterPhotosAndStreamAnOriginal() = runBlocking<Unit> {
        val original = ByteArray(70_000) { it.toByte() }
        val command = ScriptSocket(
            handshake() + data(3, ints(2, 1, 2)) +
                data(4, ints(4, 1, 3, 5, 7)) + data(5, ints(5, 1, 2, 4, 6, -2)) +
                info(6, "DSC.NEF", original.size) + info(7, "A.jPeG") +
                info(8, "movie.MOV") + info(9, "../bad.jpg") +
                info(10, "folder.JPG", format = 0x3001) + info(11, "B.NRW") +
                info(12, "C.DNG") + info(13, "D.JPG") +
                data(14, byteArrayOf(4, 5)) + data(15, byteArrayOf(6, 7, 8)) +
                start(16, original.size) + packet(10, ints(16) + original.copyOf(2)) +
                end(16, original.copyOfRange(2, original.size)) + ok(16),
        )
        val event = ScriptSocket(packet(4) + packet(13), true)
        session(command, event).use { camera ->
            camera.connect()
            assertTrue(event.waiting.await(2, TimeUnit.SECONDS))
            assertContentEquals(packet(3, ints(42)) + packet(14), event.sent.toByteArray())
            val page = camera.nextPage()
            assertFalse(page.hasMore)
            assertEquals(listOf("7", "4294967294", "4", "1", "2"), page.files.map { it.id })
            val raw = page.files.first()
            assertContentEquals(byteArrayOf(4, 5), camera.preview(raw, true))
            assertContentEquals(byteArrayOf(6, 7, 8), camera.preview(page.files[1], true))
            val sink = ByteArrayOutputStream()
            val progress = mutableListOf<Long>()
            camera.download(raw, sink) { count ->
                assertEquals(sink.size().toLong(), count)
                progress.add(count)
            }
            assertContentEquals(original, sink.toByteArray())
            assertEquals(listOf(2L, 65_538L, 70_000L), progress)
            // Last request is GetObject(handle=7), data phase 1, transaction 16.
            assertContentEquals(
                packet(6, ints(1) + byteArrayOf(9, 16) + ints(16, 7)),
                command.sent.toByteArray().takeLast(22).toByteArray(),
            )
        }
        assertTrue(command.isClosed && event.isClosed)
    }

    @Test fun videoOnlyPageDoesNotScanTheEntireCard() = runBlocking<Unit> {
        val script = ByteArrayOutputStream()
        script.write(handshake() + data(3, ints(0)) + data(4, ints(25, *IntArray(25) { it + 1 })))
        repeat(24) { script.write(info(5 + it, "clip.mp4")) }
        script.write(info(29, "last.raw") + packet(7, byteArrayOf(0x10, 32) + ints(30)))
        session(ScriptSocket(script.toByteArray())).use { camera ->
            camera.connect()
            assertEquals(CameraPage(emptyList(), true), camera.nextPage())
            val file = camera.nextPage().files.single()
            assertEquals("1", file.id)
            assertFailsWith<IllegalArgumentException> { camera.preview(file.copy(id = "2"), false) }
            assertNull(camera.preview(file, false))
            assertEquals(CameraPage(emptyList(), false), camera.nextPage())
        }
    }

    @Test fun malformedTransfersAreRejectedBeforeWritingInvalidFrames() = runBlocking<Unit> {
        val bytes = byteArrayOf(1, 2, 3)
        for (wire in listOf(
            ints(-1, 9), packet(9, ints(1, -1, -1)), start(1, 4), start(2, 3),
            start(1, 3) + end(2, bytes), start(1, 3) + end(1, ByteArray(4)),
            start(1, 3) + end(1, ByteArray(2)), start(1, 3) + ints(Int.MAX_VALUE, 10, 1),
            start(1, 3) + end(1, bytes).dropLast(1).toByteArray(), ok(1),
        )) {
            val sink = ByteArrayOutputStream()
            assertFailsWith<IOException> {
                NikonPtp(ScriptSocket(wire)).transfer(NikonOp.OBJECT, intArrayOf(1), 10, 3, sink) {}
            }
            assertEquals(0, sink.size())
        }
    }

    @Test fun requiresFinalSuccessForTheSameTransaction() = runBlocking<Unit> {
        for (reply in listOf(ok(2), byteArrayOf(), packet(7, byteArrayOf(25, 32) + ints(1)))) {
            val wire = start(1, 3) + end(1, ByteArray(3)) + reply
            assertFailsWith<IOException> {
                NikonPtp(ScriptSocket(wire)).transfer(NikonOp.OBJECT, intArrayOf(1), 10, 3, ByteArrayOutputStream()) {}
            }
        }
    }

    @Test fun refusesOtherManufacturersAndBogusArrayCounts() = runBlocking<Unit> {
        session(ScriptSocket(handshake("Other"))).use {
            assertFailsWith<IOException> { it.connect() }
        }
        session(ScriptSocket(handshake() + data(3, ints(Int.MAX_VALUE)))).use {
            it.connect()
            assertFailsWith<IOException> { it.nextPage() }
        }
    }

    @Test fun closingFromProgressAbortsEvenWithBufferedResponse() = runBlocking<Unit> {
        val command = ScriptSocket(
            handshake() + data(3, ints(1, 1)) + data(4, ints(1, 7)) +
                info(5, "photo.jpg") + data(6, byteArrayOf(1, 2, 3)),
        )
        session(command).use { camera ->
            camera.connect()
            val file = camera.nextPage().files.single()
            assertFailsWith<IOException> {
                camera.download(file, ByteArrayOutputStream()) { camera.close() }
            }
            assertTrue(command.isClosed)
        }
    }

    @Test fun closeInterruptsBlockedHandshake() = runBlocking<Unit> {
        val socket = ScriptSocket(byteArrayOf(), true)
        val camera = session(socket)
        val worker = async(Dispatchers.IO) { assertFailsWith<IOException> { camera.connect() } }
        assertTrue(socket.waiting.await(2, TimeUnit.SECONDS))
        camera.close()
        camera.close()
        assertTrue(socket.isClosed)
        worker.await()
    }
}
