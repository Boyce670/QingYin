package com.boyce.guangjian.camera

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

class PanasonicSourceTest {
    private val host = "http://192.168.54.1:50001"
    private val jpeg = byteArrayOf(-1, -40, -1, -32, 1, 2, 3, 4, -1, -39)
    private val raw = ByteArray(40_000).also { byteArrayOf(73, 73, 85, 0, 24).copyInto(it) }

    private class Wire(private val input: InputStream) : Socket() {
        var boundToNetwork = false
        var released = false
        var portUsed = 0
        val bytes = ByteArrayOutputStream()
        val request get() = bytes.toString("UTF-8")
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            assertTrue(boundToNetwork)
            assertTrue(timeout in 1..10_000)
            assertTrue(soTimeout in 1..20_000)
            endpoint as InetSocketAddress
            assertEquals("192.168.54.1", endpoint.address.hostAddress)
            portUsed = endpoint.port
            assertTrue(portUsed in setOf(80, 60606, 50001))
        }
        override fun getOutputStream() = bytes
        override fun getInputStream() = input
        override fun close() {
            released = true
            input.close()
            super.close()
        }
    }

    private class Camera {
        val wires = mutableListOf<Wire>()
        var sent = 0
        val source = PanasonicSource({ wires[sent++] }, { (it as Wire).boundToNetwork = true })
        fun reply(bytes: ByteArray) { wires.add(Wire(ByteArrayInputStream(bytes))) }
        fun http(body: ByteArray, length: Int = body.size) =
            reply("HTTP/1.1 200 OK\r\nContent-Length: $length\r\n\r\n".toByteArray() + body)
        fun text(value: String) = http(value.toByteArray())
        fun play() = text("<camrply><result>ok</result><state><cammode>play</cammode></state></camrply>")
        fun accepted() {
            text("ok,G9-TEST,remote,open")
            play()
        }
    }

    private fun resource(path: String, role: String, size: Int = 0) =
        """<res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=$role" size="$size">$host/$path</res>"""

    private fun soap(items: String, count: Int = 1, total: Int = count): String {
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">$items</DIDL-Lite>"""
        val escaped = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
            <Result>$escaped</Result><NumberReturned>$count</NumberReturned><TotalMatches>$total</TotalMatches>
            </u:BrowseResponse></s:Body></s:Envelope>"""
    }

    @Test fun authorizedBrowsePagesPairAndDownloadAdvertisedFiles() = runBlocking {
        val cam = Camera()
        cam.text("ok_under_research,G9-TEST,remote,open")
        cam.accepted()
        val pair = """<item id="1030516">
            ${resource("DO1030516.JPG", "CAM_RAW_JPG", jpeg.size)}
            ${resource("DT1030516.JPG", "CAM_TN")}
            ${resource("DL1030516.JPG", "CAM_LRGTN")}
            ${resource("DO1030516.RW2", "CAM_RAW", raw.size)}
            </item>"""
        val video = """<item id="2">${resource("DO2.MOV", "CAM_ORG")}${resource("DT2.JPG", "CAM_TN")}</item>"""
        val first = soap(video + pair, 2, 3)
        cam.reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n${first.length.toString(16)}\r\n$first\r\n0\r\n\r\n".toByteArray())
        cam.http(jpeg)
        cam.http(jpeg)
        cam.play()
        cam.http(raw)
        cam.play()
        cam.http(jpeg)
        cam.play()
        cam.text(soap("<item>${resource("DO0000007.JPG", "CAM_ORG")}</item>", 1, 3))

        cam.source.use { source ->
            source.connect()
            assertEquals(cam.wires[0].request, cam.wires[1].request)
            assertTrue(cam.wires[0].request.startsWith("GET /cam.cgi?mode=accctrl&type=req_acc&value="))
            assertTrue("&value2=QingYin " in cam.wires[0].request)
            val page = source.nextPage()
            assertTrue(page.hasMore)
            assertEquals(listOf("DO1030516.JPG", "DO1030516.RW2"), page.files.map { it.name })
            val (jpg, rw2) = page.files
            assertEquals(raw.size.toLong(), rw2.bytes)
            assertContentEquals(jpeg, source.preview(rw2, false))
            assertContentEquals(jpeg, source.preview(jpg, true))
            val output = ByteArrayOutputStream()
            val progress = mutableListOf<Long>()
            source.download(rw2, output) { progress.add(it) }
            assertContentEquals(raw, output.toByteArray())
            assertTrue(progress.zipWithNext().all { (a,b) -> a < b })
            assertEquals(raw.size.toLong(), progress.last())
            output.reset()
            source.download(jpg, output) {}
            assertContentEquals(jpeg, output.toByteArray())
            val last = source.nextPage()
            assertFalse(last.hasMore)
            assertEquals("DO0000007.JPG", last.files.single().name)
            assertEquals(CameraPage(emptyList(), false), source.nextPage())
        }
        assertTrue(cam.wires.all { it.released && "camcmd" !in it.request })
        val posts = cam.wires.filter { it.portUsed == 60606 }.map { it.request }
        assertTrue(posts.all { it.startsWith("POST /Server0/CDS_control HTTP/1.1") && "#Browse\"" in it })
        assertTrue("<StartingIndex>0</StartingIndex><RequestedCount>50" in posts.first())
        assertTrue("<StartingIndex>2</StartingIndex>" in posts.last())
        assertEquals(listOf("/DT1030516.JPG", "/DL1030516.JPG", "/DO1030516.RW2", "/DO1030516.JPG"),
            cam.wires.filter { it.portUsed == 50001 }.map { it.request.split(" ")[1] })
    }

    @Test fun rejectForeignResourcesAndPreviewSubstitution() {
        val valid = resource("DO8.JPG", "CAM_ORG")
        val invalid = listOf("https://192.168.54.1:50001", "http://192.168.54.1:50002",
            "$host@192.0.2.1", "http://192.0.2.1:50001", "$host/..", "$host/%2f", "$host?x=")
        val items = invalid.map { valid.replace(host, it) } + listOf(
            resource("DO7.JPG", "CAM_TN"), resource("DO7.RW2", "CAM_ORG"),
            resource("DT7.JPG", "CAM_ORG"), resource("DO9.JPG#url", "CAM_ORG"),
            resource("DO9.JPG?cmd=1", "CAM_ORG"), resource("DO9.JPG%0a", "CAM_ORG"))
        val page = lumixPage(soap("<item>${items.joinToString("")}$valid</item>"), 0)
        assertEquals("DO8.JPG", page.photos.single().file.name)
        assertNull(page.photos.single().thumb)
    }

    @Test fun rejectMalformedDirectoryAndDtdAtBothLevels() {
        val valid = soap("<item/>")
        for (bad in listOf("<!DOCTYPE x SYSTEM 'file:///missing'>$valid",
            valid.replace("<Result>", "<Result>&lt;!DOCTYPE x SYSTEM 'file:///missing'&gt;"),
            soap("<item/>", 2), soap("", 0, 9), soap("<item/>", 1, 0),
            soap("<item/>", 1, 100001), soap("<item>".repeat(40) + "</item>".repeat(40)))) {
            assertFailsWith<IOException> { lumixPage(bad, 0) }
        }
        assertTrue(lumixPage(soap("", 0), 0).photos.isEmpty())
    }

    @Test fun noAuthorizationFallbackOrModeChange() = runBlocking {
        for (reply in listOf("err_reject", "err_unsuitable_app", "ok_something", "ok")) {
            val cam = Camera()
            cam.text(reply)
            if (reply == "ok") cam.text("<camrply><result>ok</result><state><cammode>rec</cammode></state></camrply>")
            assertFailsWith<IOException> { cam.source.connect() }
            assertFailsWith<IllegalStateException> { cam.source.nextPage() }
            assertTrue(cam.wires.all { it.released && it.portUsed == 80 && "camcmd" !in it.request })
        }
    }

    @Test fun rejectRedirectTruncationInvalidRawAndUnknownIds() = runBlocking {
        val cam = Camera()
        cam.accepted()
        cam.text(soap("<item>${resource("DO2.RW2", "CAM_RAW")}${resource("DT2.JPG", "CAM_TN")}</item>"))
        cam.reply("HTTP/1.1 302 Found\r\nLocation: http://192.0.2.1/\r\n\r\n".toByteArray())
        cam.http(jpeg.dropLast(2).toByteArray())
        cam.http(jpeg, 9000000)
        cam.reply("HTTP/1.1 200 OK\r\nContent-Length: 10\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray())
        cam.reply("HTTP/1.1 200 OK\r\nX-Header: ${"a".repeat(17000)}\r\n\r\n".toByteArray())
        cam.play()
        cam.http(raw, raw.size + 1)
        cam.play()
        cam.http(jpeg)
        cam.play()
        cam.reply("HTTP/1.1 200 OK\r\nX-FILE_SIZE: 40001\r\nContent-Length: 40000\r\n\r\n".toByteArray() + raw)
        cam.source.use { source ->
            source.connect()
            val file = source.nextPage().files.single()
            assertFailsWith<IOException> { source.download(file.copy(id = "/cam.cgi"), ByteArrayOutputStream()) {} }
            repeat(5) { assertFailsWith<IOException> { source.preview(file, false) } }
            repeat(3) { assertFailsWith<IOException> { source.download(file, ByteArrayOutputStream()) {} } }
        }
        assertEquals(cam.wires.size, cam.sent)
        assertTrue(cam.wires.all { it.released })
    }

    @Test fun directorySizeMismatchFailsBeforePublishingBytes() = runBlocking {
        val cam = Camera()
        cam.accepted()
        cam.text(soap("<item>${resource("DO1001001.JPG", "CAM_ORG", jpeg.size + 1)}</item>"))
        cam.play()
        cam.http(jpeg)
        cam.source.use { source ->
            source.connect()
            val file = source.nextPage().files.single()
            val output = ByteArrayOutputStream()
            assertFailsWith<IOException> { source.download(file, output) {} }
            assertEquals(0, output.size())
        }
        assertTrue(cam.wires.all { it.released })
    }

    @Test fun closeInterruptsBlockedRead() = runBlocking {
        val reading = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val cam = Camera()
        cam.wires.add(Wire(object : InputStream() {
            override fun read(): Int {
                reading.countDown()
                assertTrue(stopped.await(3, TimeUnit.SECONDS))
                throw SocketException("closed")
            }
            override fun close() = stopped.countDown()
        }))
        val call = async(Dispatchers.IO) { runCatching { cam.source.connect() }.exceptionOrNull() }
        assertTrue(reading.await(2, TimeUnit.SECONDS))
        cam.source.close()
        cam.source.close()
        assertIs<IOException>(call.await())
        assertTrue(cam.source.isClosed)
        assertTrue(cam.wires.single().released)
    }
}
