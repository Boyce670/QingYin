package com.boyce.guangjian.camera

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class SonySourceTest {
    private val host = "http://192.168.122.1:60151"
    private fun request(item: String, title: String = "DSC1.JPG", id: String = "7") =
        """<DIDL-Lite xmlns:dc="urn:dc"><item id="$id" parentID="Album"><dc:title>$title</dc:title>$item</item></DIDL-Lite>"""
    private fun asset(path: String, kind: String, mime: String = "image/jpeg") =
        """<res protocolInfo="http-get:*:$mime:$kind">$host/$path?%21id%21</res>"""
    private fun page(xml: String) = SonyDirectory.page(SonyDirectory.response(xml, "Browse"), "PushRoot")

    @Test fun cameraJpegIsNeverArw() {
        val files = page(request(asset("LRG_DSC1.ARW", "DLNA.ORG_PN=JPEG_LRG;DLNA.ORG_CI=1") +
            asset("TN_DSC1.ARW", "DLNA.ORG_PN=JPEG_TN;DLNA.ORG_CI=1"), "DSC1.ARW")).photos
        assertTrue(files.single().file.cameraJpeg)
        assertFalse(files.single().file.isRaw)
        assertEquals("DSC1.JPG", files.single().file.name)
        assertTrue(page(request(asset("TN_DSC1.ARW", "DLNA.ORG_PN=JPEG_TN"), "DSC1.ARW")).photos.isEmpty())
    }

    @Test fun rawJpegPairSelectsOriginalAndNotThumbnail() {
        val items = page(request(asset("ORG_DSC1.ARW", "*", "application/octet-stream") +
            asset("ORG_DSC1.JPG", "*") + asset("TN_DSC1.JPG", "DLNA.ORG_PN=JPEG_TN"))).photos
        assertEquals(2, items.size)
        val index = PhotoIndex()
        index.add(items.map { it.file })
        assertEquals("DSC1.ARW", index.photos.single().raw?.name)
        assertEquals("DSC1.JPG", index.photos.single().jpeg?.name)
        assertTrue(items.all { it.original.path.startsWith("/ORG_") && it.thumb?.path == "/TN_DSC1.JPG" })
    }

    @Test fun rejectsUnsafeLocationOrDocument() {
        val valid = request(asset("ORG_DSC1.JPG", "*"))
        for (url in listOf("https://192.168.122.1:60151", "http://192.168.122.1:8080",
            "http://other.invalid:60151", "http://test@192.168.122.1:60151")) {
            assertTrue(page(valid.replace(host, url)).photos.isEmpty())
        }
        assertFails { page("<!DOCTYPE bad>" + valid) }
        assertFails { SonyDirectory.request("Browse", "</ObjectID>", 0) }
    }

    private class Reply(val expectedPort: Int, body: ByteArray, status: Int = 200) : Socket() {
        val sent = ByteArrayOutputStream()
        private val input = ByteArrayInputStream(
            "HTTP/1.1 $status OK\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray() + body)
        override fun getInputStream() = input
        override fun getOutputStream() = sent
        override fun setSoTimeout(timeout: Int) { assertTrue(timeout > 0) }
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            assertEquals(InetSocketAddress("192.168.122.1", expectedPort), endpoint)
        }
    }

    private fun soap(action: String, body: String = "") = Reply(64321,
        """<Envelope><Body><${action}Response>$body</${action}Response></Body></Envelope>""".toByteArray())
    private fun listing(content: String, count: Int) = "<Result>" + content.replace("<","&lt;").replace(">","&gt;") +
        "</Result><TotalMatches>$count</TotalMatches>"

    @Test fun pagedDirectoryTransfer() = runBlocking<Unit> {
        val pic = byteArrayOf(-1, -40, -1, 0, 4, 11, -1, -39)
        val page2 = soap("Browse", listing(request(asset("ORG_a.JPG", "*"), "a.JPG", "9"), 2))
        val download = Reply(60151, pic)
        val mocks = listOf(soap("X_TransferStart"), soap("X_GetPushRoot"),
            soap("Browse", listing("""<DIDL-Lite><container id="card"/></DIDL-Lite>""", 1)),
            soap("Browse", listing(request(asset("ORG_DSC1.JPG", "*")), 2)), page2, download).iterator()
        val source = SonySource({ mocks.next() }, {})
        source.connect()
        assertTrue(source.nextPage().hasMore)
        assertEquals("DSC1.JPG", source.nextPage().files.single().name)
        val last = source.nextPage()
        assertFalse(last.hasMore)
        assertContains(page2.sent.toString(), "<StartingIndex>1</StartingIndex>")
        val stream = ByteArrayOutputStream()
        source.download(last.files.single(),stream) {}
        assertContentEquals(pic,stream.toByteArray())
        assertContains(download.sent.toString(),"GET /ORG_a.JPG?%21id%21 HTTP/")
        source.close()
        assertTrue(source.isClosed)
    }

    @Test fun unsupportedBrowseUsesPushListAndRejectsRedirect() = runBlocking<Unit> {
        val mocks = listOf(soap("X_TransferStart"), soap("X_GetPushRoot"),
            Reply(64321, byteArrayOf(), 404),
            soap("X_GetContentList", listing(request(asset("ORG_a.JPG", "*")), 1)),
            Reply(60151, byteArrayOf(), 302)).iterator()
        val source = SonySource({ mocks.next() }, {})
        source.connect()
        val file = source.nextPage().files.single()
        assertFailsWith<IOException> { source.download(file, ByteArrayOutputStream()) {} }
        source.close()
    }
}
