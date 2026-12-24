// Access negotiation, Browse request and resource roles adapted from PigHoush/g9-remote
// 580dac62b4fb78969e9fda5c5bc21178bcdda788, G9Client.kt and g9-protocol.md.
// MIT License, Copyright (c) 2026 PigHoush. See THIRD-PARTY-NOTICES.md.
// Also checked the RAW+JPEG wire examples in gphoto/libgphoto2 camlibs/lumix/lumix.c
// (Copyright 2019 Robert Hasson and Marcus Meissner, LGPL-2.0-or-later).
package com.boyce.guangjian.camera

import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Proxy
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.delay

/** One selected LUMIX Direct network. CameraAlbum serializes operations on IO. */
internal class PanasonicSource internal constructor(
    makeSocket: () -> Socket,
    bind: (Socket) -> Unit,
) : CameraSource {
    constructor(network: Network) : this({ Socket(Proxy.NO_PROXY) }, network::bindSocket)

    private val http = LumixHttp(makeSocket, bind)
    private val files = mutableMapOf<String, LumixPhoto>()
    private var connected = false
    private var start = 0
    private var total: Int? = null
    private var lastBrowse = 0L

    override val isClosed get() = http.closed
    override fun close() = http.close()

    override suspend fun connect() {
        check(!isClosed && !connected)
        // Identify this connection, never reuse another device's ID or claim to be Image App.
        val path = "/cam.cgi?mode=accctrl&type=req_acc&value=${UUID.randomUUID()}&value2=QingYin"
        repeat(8) { attempt ->
            if (attempt > 0) delay(1500)
            val reply = http.text(path).trim().substringBefore(',')
            when (reply) {
                "ok" -> {
                    delay(400)
                    requirePlayback()
                    connected = true
                    return
                }
                "ok_under_research", "ok_under_research_no_msg" -> Unit
                else -> throw IOException("LUMIX access denied")
            }
        }
        throw IOException("LUMIX access not confirmed")
    }

    private suspend fun requirePlayback() {
        val reply = lumixXml(http.text("/cam.cgi?mode=getstate"), "camrply")
        if (reply.child("result").value != "ok" || reply.child("state").child("cammode").value != "play") {
            throw IOException("LUMIX playback required")
        }
    }

    override suspend fun nextPage(): CameraPage {
        check(connected && !isClosed)
        if (start == total) return CameraPage(emptyList(), false)
        // The G9 cannot sustain back-to-back Browse requests. Never prefetch the card.
        if (lastBrowse != 0L) delay(1000 - (System.nanoTime() - lastBrowse) / 1_000_000)
        if (total != null) requirePlayback()
        val soap = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            <s:Body><u:Browse xmlns:u="$LUMIX_CDS">
            <ObjectID>0</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter>
            <StartingIndex>$start</StartingIndex><RequestedCount>$LUMIX_PAGE</RequestedCount><SortCriteria></SortCriteria>
            </u:Browse></s:Body></s:Envelope>
        """.trimIndent()
        val xml = try {
            http.browse(soap)
        } finally {
            lastBrowse = System.nanoTime()
        }
        val page = lumixPage(xml, start)
        val fresh = page.photos.filter { it.file.id !in files }.distinctBy { it.file.id }
        if (page.photos.isNotEmpty() && fresh.isEmpty() && start + page.count < page.total) {
            throw IOException("LUMIX repeated page")
        }
        fresh.forEach { files[it.file.id] = it }
        start += page.count
        total = page.total
        return CameraPage(fresh.map { it.file }, start < page.total)
    }

    private fun photo(file: CameraFile): LumixPhoto {
        check(connected && !isClosed)
        return files[file.id]?.takeIf { it.file == file } ?: throw IOException("Unknown LUMIX photo")
    }

    override suspend fun preview(file: CameraFile, large: Boolean): ByteArray? {
        val item = photo(file)
        val resource = (if (large) item.large ?: item.thumb else item.thumb ?: item.large) ?: return null
        val output = ByteArrayOutputStream()
        http.image(resource, output, preview = true) {}
        return output.toByteArray()
    }

    override suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit) {
        val item = photo(file)
        requirePlayback()
        http.image(item.original, output, preview = false, progress)
    }
}
