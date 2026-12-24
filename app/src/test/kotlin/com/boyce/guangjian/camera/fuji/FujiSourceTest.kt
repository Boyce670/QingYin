package com.boyce.guangjian.camera

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlinx.coroutines.*

class FujiSourceTest {
    @Test fun galleryPaginationAndOriginalTransfer() = runBlocking {
        val jpeg = ByteArray(1024 * 1024 + 9) { it.toByte() }
        byteArrayOf(-1, -40, -1).copyInto(jpeg)
        jpeg[jpeg.lastIndex - 1] = -1
        jpeg[jpeg.lastIndex] = -39
        val thumb = byteArrayOf(-1, -40, -1, 0, -1, -39)
        val peer = Camera()
        peer.start(25, waitForUser = true)
        peer.info(1, "DSCF0001.JPG", 0x3801)
        peer.info(2, "DSCF0001.RAF", 0xb103)
        peer.info(3, "DSCF0002.RAF", 0x3801) // JPEG proxy
        peer.info(4, "../DSCF0003.JPG", 0x3801)
        peer.get(0x1008, null, 5, status = 0x2009)
        for (id in 6..24) peer.info(id, "MOV$id.MOV", 0x300d)
        peer.info(25, "DSCF0025.JPG", 0x3801)
        peer.info(1, "DSCF0001.JPG", 0x3801)
        peer.get(0x100a, thumb, 1)
        peer.events()
        peer.set(0xd227, 1)
        peer.info(1, "DSCF0001.JPG", 0x3801, jpeg.size)
        val split = 1024 * 1024
        peer.partial(jpeg.copyOfRange(0, split), 0, split)
        peer.partial(jpeg.copyOfRange(split, jpeg.size), split, 9)
        peer.events()
        peer.set(0xd227, 0)

        peer.source.use { session ->
            session.connect()
            val first = session.nextPage()
            assertTrue(first.hasMore)
            assertEquals(listOf("DSCF0001.JPG", "DSCF0001.RAF"), first.files.map { it.name })
            val photo = first.files.first()
            assertEquals(0L, photo.bytes) // listing size is a placeholder
            val last = session.nextPage()
            assertFalse(last.hasMore)
            assertEquals("25", last.files.single().id)
            assertTrue(session.nextPage().files.isEmpty())
            assertFailsWith<IllegalArgumentException> { session.preview(photo.copy(id = "3"), false) }
            assertContentEquals(thumb, session.preview(photo, true))
            val out = ByteArrayOutputStream()
            val progress = mutableListOf<Long>()
            session.download(photo, out) { progress += it }
            assertContentEquals(jpeg, out.toByteArray())
            assertEquals(listOf(split.toLong(), jpeg.size.toLong()), progress)
        }
        peer.verify()
    }

    @Test fun albumOnlyNegotiationAndRawSignature() = runBlocking {
        for (valid in listOf(true, false)) {
            val raw = ByteArray(256)
            if (valid) "FUJIFILMCCD-RAW ".toByteArray().copyInto(raw)
            else byteArrayOf(-1, -40, -1).copyInto(raw)
            val peer = Camera()
            peer.start(1, remote = true)
            peer.info(1, "DSCF0012.RAF", 0xb103)
            peer.events()
            peer.set(0xd227, 1)
            peer.info(1, "DSCF0012.RAF", 0xb103, raw.size)
            peer.set(0xd227, 0)
            peer.partial(raw, 0, raw.size)
            if (valid) peer.events()
            peer.source.use { session ->
                session.connect()
                val file = session.nextPage().files.single()
                val out = ByteArrayOutputStream()
                if (valid) {
                    session.download(file, out) {}
                    assertContentEquals(raw, out.toByteArray())
                } else {
                    assertFailsWith<IOException> { session.download(file, out) {} }
                    assertEquals(0, out.size())
                }
            }
            peer.verify()
        }
    }

    @Test fun rejectsCorruptOrIncompleteTransfers() = runBlocking {
        for (fault in listOf("empty", "count", "tail", "oversize", "status", "truncated", "changed")) {
            val peer = Camera()
            peer.start(1)
            peer.info(1, "A.JPG", 0x3801)
            peer.events()
            peer.set(0xd227, 1)
            peer.info(1, if (fault == "changed") "B.JPG" else "A.JPG", 0x3801, 6)
            val bytes = byteArrayOf(-1, -40, -1, 1, -1, -39)
            when (fault) {
                "empty" -> peer.partial(byteArrayOf(), 0, 6)
                "count" -> peer.partial(bytes, 0, 6, reported = 5)
                "tail" -> peer.partial(bytes.also { it[5] = 0 }, 0, 6)
                "oversize" -> peer.partial(bytes + 1.toByte(), 0, 6)
                "status" -> peer.get(0x101b, bytes, 1, 0, 6, status = 0x2007)
                "truncated" -> peer.partial(bytes, 0, 6).also { peer.truncate = 3 }
            }
            val session = peer.source
            session.connect()
            val file = session.nextPage().files.single()
            val out = ByteArrayOutputStream()
            assertFailsWith<IOException>(fault) { session.download(file, out) {} }
            assertTrue(session.isClosed)
            assertEquals(0, out.size())
            peer.verify()
        }
    }

    @Test fun noAlbumAccessOnDenialUnexpectedModeOrBadFrame() = runBlocking {
        for (fault in listOf("denied", "foreign", "selected", "malformed", "transaction", "length", "remote")) {
            val peer = Camera()
            when (fault) {
                "denied" -> peer.hello(5)
                "foreign" -> peer.hello(model = "Unrelated device")
                "selected" -> { peer.open(); peer.events(0xdf00 to 1) }
                "malformed" -> { peer.open(); peer.get(0x1015, byteArrayOf(1, 0), 0xd212) }
                "transaction" -> { peer.hello(); peer.command(0x1002, 1); peer.frame(3, 0x2001, tx = 2) }
                "length" -> { peer.hello(); peer.command(0x1002, 1); peer.reply.int(Int.MAX_VALUE) }
                "remote" -> peer.start(1, remote = true, confirmed = false)
            }
            assertFailsWith<IOException>(fault) { peer.source.connect() }
            assertTrue(peer.source.isClosed)
            peer.verify()
        }
    }

    @Test fun missingThumbnailAndShortPartialChunksKeepStreamAligned() = runBlocking {
        val peer = Camera()
        peer.start(1)
        repeat(2) { peer.info(1, "A.JPG", 0x3801) }
        peer.get(0x100a, null, 1, status = 0x2010)
        peer.events()
        peer.set(0xd227, 1)
        peer.info(1, "A.JPG", 0x3801, 6)
        peer.partial(byteArrayOf(-1, -40), 0, 6)
        peer.partial(byteArrayOf(-1, 1, -1), 2, 4)
        peer.get(0x101b, byteArrayOf(-39), 1, 5, 1) // no optional byte count
        peer.events()
        peer.set(0xd227, 0)
        peer.source.use { session ->
            session.connect()
            val photo = session.nextPage().files.single()
            assertNull(session.preview(photo, false))
            val out = ByteArrayOutputStream()
            session.download(photo, out) {}
            assertContentEquals(byteArrayOf(-1, -40, -1, 1, -1, -39), out.toByteArray())
        }
        peer.verify()
    }

    @Test fun closeInterruptsPendingRead() = runBlocking {
        val entered = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        val peer = object : Camera() {
            override fun getInputStream() = object : InputStream() {
                override fun read(): Int {
                    entered.countDown()
                    check(aborted.await(3, TimeUnit.SECONDS))
                    throw IOException("closed")
                }
            }
            override fun close() {
                super.close()
                aborted.countDown()
            }
        }
        val job = async(Dispatchers.IO) { assertFailsWith<IOException> { peer.source.connect() } }
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        peer.source.close()
        peer.source.close()
        withTimeout(1500) { job.await() }
        assertTrue(peer.isClosed)
    }

    // A scripted, fragmenting socket. The response stream is built independently
    // of the client and the complete outbound transcript must match byte for byte.
    private open class Camera : Socket() {
        val reply = ByteArrayOutputStream()
        private val expected = ByteArrayOutputStream()
        private val sent = ByteArrayOutputStream()
        private var boundToNetwork = false
        private var connects = 0
        private var transaction = 0
        var truncate = 0
        val source = FujiSession(this) { assertSame(this, it); boundToNetwork = true }

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            assertTrue(boundToNetwork)
            assertTrue(timeout in 1..10000)
            assertEquals("192.168.0.1", (endpoint as InetSocketAddress).address.hostAddress)
            assertEquals(55740, endpoint.port)
            connects++
        }
        override fun setTcpNoDelay(on: Boolean) = Unit
        override fun setSoTimeout(timeout: Int) = assertTrue(timeout > 0)
        override fun getOutputStream() = sent
        override fun getInputStream(): InputStream =
            object : ByteArrayInputStream(reply.toByteArray(), 0, reply.size() - truncate) {
                override fun read(b: ByteArray, off: Int, len: Int) =
                    super.read(b, off, minOf(len, if (len <= 12) 1 else 337))
            }

        fun verify() {
            assertEquals(1, connects)
            assertTrue(isClosed)
            assertContentEquals(expected.toByteArray(), sent.toByteArray())
        }

        fun hello(type: Int = 2, model: String = "X-A2") {
            with(expected) {
                int(82); int(1); int(0x8f53e4f2.toInt())
                int(0x5d48a5ad); int(0xb7fb287); int(0xd0ded5d3.toInt()); int(0)
                write("QingYin".toByteArray(Charsets.UTF_16LE).copyOf(54))
            }
            with(reply) {
                int(68); int(type); write(ByteArray(20))
                write(model.toByteArray(Charsets.UTF_16LE).copyOf(40))
            }
        }
        fun command(op: Int, vararg params: Int) {
            with(expected) {
                int(12 + 4 * params.size); short(1); short(op); int(++transaction)
                for (param in params) int(param)
            }
        }
        fun frame(type: Int, code: Int, data: ByteArray = byteArrayOf(), tx: Int = transaction) {
            with(reply) {
                int(12 + data.size); short(type); short(code); int(tx); write(data)
            }
        }
        fun open() {
            hello()
            command(0x1002, 1)
            frame(3, 0x2001)
        }
        fun get(op: Int, bytes: ByteArray?, vararg args: Int, status: Int = 0x2001) {
            command(op, *args)
            if (bytes != null) frame(2, op, bytes)
            frame(3, status)
        }
        fun set(code: Int, value: Int) {
            command(0x1016, code)
            val wide = code == 0xdf22 || code == 0xdf25
            with(expected) {
                int(if (wide) 16 else 14); short(2); short(0x1016); int(transaction)
                if (wide) int(value) else short(value)
            }
            frame(3, 0x2001)
        }
        fun events(vararg pairs: Pair<Int, Int>) {
            val data = ByteArrayOutputStream()
            data.short(pairs.size)
            for ((key, value) in pairs) { data.short(key); data.int(value) }
            get(0x1015, data.toByteArray(), 0xd212)
        }
        fun start(count: Int, waitForUser: Boolean = false, remote: Boolean = false, confirmed: Boolean = true) {
            open()
            if (waitForUser) events(0xdf00 to 0)
            events(0xdf00 to (if (remote) 6 else 2), 0xd222 to count)
            set(0xdf01, if (remote) 11 else 2)
            events()
            val property = if (remote) 0xdf25 else 0xdf22
            get(0x1015, byteArrayOf(2, 0, 0, 0), property)
            set(property, if (remote) 5 else 2)
            if (remote && confirmed) events(0xdf00 to 11, 0xd222 to count) else events()
        }
        fun info(id: Int, name: String, format: Int, size: Int = 167936) {
            val data = ByteArrayOutputStream()
            with(data) {
                int(0x10000001); short(format); short(0); int(size); write(ByteArray(40))
                write(name.length + 1); write(name.toByteArray(Charsets.UTF_16LE)); short(0)
                write(ByteArray(3))
            }
            get(0x1008, data.toByteArray(), id)
        }
        fun partial(bytes: ByteArray, offset: Int, request: Int, reported: Int = bytes.size) {
            command(0x101b, 1, offset, request)
            frame(2, 0x101b, bytes)
            frame(3, 0x2001, ByteArrayOutputStream().apply { int(reported) }.toByteArray())
        }
    }
}

private fun ByteArrayOutputStream.short(n: Int) { write(n); write(n ushr 8) }
private fun ByteArrayOutputStream.int(n: Int) { short(n); short(n ushr 16) }
