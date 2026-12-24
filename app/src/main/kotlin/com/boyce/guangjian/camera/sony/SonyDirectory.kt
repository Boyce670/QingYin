// Adapted from OpenAlpha (c) 2023 Cole Roberts and ImagingEdge-Next (c) 2025 kalicyh, MIT.
// Only the selected camera's XPushList and ContentDirectory photo resources are used.
package com.boyce.guangjian.camera

import java.io.IOException
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

internal const val SONY_HOST = "192.168.122.1"
internal const val SONY_PORT = 64321
internal const val SONY_PAGE = 50
internal const val SONY_LIMIT = 512L * 1024 * 1024

internal data class SonyResource(val file: CameraFile, val original: URI, val thumb: URI?, val large: URI?)
internal data class SonyPage(
    val photos: List<SonyResource>, val folders: List<String>, val returned: Int, val total: Int?
)

internal object SonyDirectory {
    private const val X_PUSH = "urn:schemas-sony-com:service:XPushList:1"
    private const val CONTENT = "urn:schemas-upnp-org:service:ContentDirectory:1"
    private val folderId = Regex("[A-Za-z0-9_.:/ -]{1,192}")

    fun service(action: String) = if (action == "Browse") CONTENT else X_PUSH

    fun request(action: String, container: String, offset: Int): ByteArray {
        require(folderId.matches(container) && offset >= 0)
        val body = when (action) {
            "Browse" -> "<ObjectID>$container</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>" +
                "<Filter>*</Filter><StartingIndex>$offset</StartingIndex><RequestedCount>$SONY_PAGE</RequestedCount><SortCriteria/>"
            "X_GetContentList" -> "<ContainerID>$container</ContainerID><StartIndex>$offset</StartIndex>" +
                "<RequestCount>$SONY_PAGE</RequestCount>"
            "X_TransferStart", "X_GetPushRoot" -> ""
            else -> error("Unsupported Sony action")
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            <s:Body><u:$action xmlns:u="${service(action)}">$body</u:$action></s:Body></s:Envelope>"""
            .trimIndent().toByteArray()
    }

    private fun xml(text: String): Element {
        // Reject declarations before parsing BOTH the outer SOAP and escaped DIDL documents.
        require(text.length <= 2_097_152 && text.count { it == '<' } <= 12_000)
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true))
        val builder = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
        }.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw IOException("No external camera XML resources") }
        return builder.parse(InputSource(StringReader(text.trim().removePrefix("\uFEFF")))).documentElement
    }

    private val Element.tag get() = tagName.substringAfterLast(':')
    private fun Element.children(): List<Element> = buildList {
        var n = firstChild
        while (n != null) {
            if (n is Element) add(n)
            n = n.nextSibling
        }
    }

    fun response(text: String, action: String): Element {
        val root = xml(text)
        if (root.tag == "DIDL-Lite" && action in listOf("Browse", "X_GetContentList")) return root
        val body = root.children().single { it.tag == "Body" }
        return body.children().single { it.tag == action + "Response" }
    }

    fun pushRoot(reply: Element): String =
        reply.children().firstOrNull { it.tag == "PushRoot" || it.tag == "ContainerID" }
            ?.textContent?.trim()?.takeIf(folderId::matches) ?: "PushRoot"

    fun page(reply: Element, folder: String): SonyPage {
        val fields = reply.children()
        val result = fields.firstOrNull { it.tag == "Result" || it.tag == "ContentList" }
        val didl = when {
            reply.tag == "DIDL-Lite" -> reply
            result != null -> result.children().singleOrNull() ?: result.textContent.trim().takeIf { it.isNotEmpty() }?.let(::xml)
            else -> fields.single { it.tag == "DIDL-Lite" }
        }
        require(didl == null || didl.tag == "DIDL-Lite")
        val entries = didl?.children().orEmpty().filter { it.tag == "item" || it.tag == "container" }
        val total = fields.firstOrNull { it.tag == "TotalMatches" }?.textContent?.trim()?.toInt()
        require(entries.size <= 500 && (total == null || total in 0..100_000))
        val folders = entries.filter { it.tag == "container" }.map { it.getAttribute("id") }.filter(folderId::matches)
        val photos = entries.filter { it.tag == "item" }.flatMap { resources(it, folder) }
        return SonyPage(photos, folders, entries.size, total)
    }

    private data class Asset(val uri: URI, val info: String, val bytes: Long) {
        val name = uri.path.substringAfterLast('/')
        val jpeg = info.contains(":image/jpeg:", true)
        val original = "ORG_CI=1" !in info && (name.startsWith("ORG_", true) ||
            (!name.startsWith("TN_") && !name.startsWith("SM_") && !name.startsWith("LRG_") &&
                "ORG_PN=JPEG_" !in info && (jpeg || name.endsWith(".arw", true))))
    }

    private fun resources(item: Element, folder: String): List<SonyResource> {
        val fields = item.children()
        val title = fields.firstOrNull { it.tag == "title" }?.textContent?.trim().orEmpty()
        if (fields.any { it.tag == "class" && !it.textContent.trim().startsWith("object.item.imageItem") }) return emptyList()
        if (title.substringAfterLast('.').lowercase() !in setOf("jpg", "jpeg", "arw")) return emptyList()
        if (title.length !in 5..190 || title.startsWith('.') || title.any { it.isISOControl() || it in "/\\:*?\"<>|" }) return emptyList()
        val assets = fields.filter { it.tag == "res" }.mapNotNull { res ->
            val uri = runCatching { URI(res.textContent.trim()) }.getOrNull() ?: return@mapNotNull null
            if (uri.scheme != "http" || uri.host != SONY_HOST || uri.port !in setOf(60151, SONY_PORT) ||
                uri.userInfo != null || uri.fragment != null || uri.rawPath.length !in 2..512 ||
                uri.toString().length > 4096 || uri.path.contains("..") || uri.path.startsWith("/upnp/") ||
                uri.path.any { it.isISOControl() || it == '\\' }) return@mapNotNull null
            val bytes = res.getAttribute("size").toLongOrNull() ?: 0L
            if (bytes !in 0..SONY_LIMIT) return@mapNotNull null
            Asset(uri, res.getAttribute("protocolInfo"), bytes)
        }
        val thumb = assets.firstOrNull { it.jpeg && ("JPEG_TN" in it.info || it.name.startsWith("TN_")) }
        val small = assets.firstOrNull { it.jpeg && ("JPEG_SM" in it.info || it.name.startsWith("SM_")) }
        val large = assets.firstOrNull { it.jpeg && ("JPEG_LRG" in it.info || it.name.startsWith("LRG_")) }
        val jpeg = assets.firstOrNull { it.jpeg && it.original }
        val raw = assets.firstOrNull { it.original && !it.jpeg && it.name.endsWith(".arw", true) &&
            (it.info.contains("arw", true) || "application/octet-stream" in it.info || "image/x-sony" in it.info) }
        val directory = item.getAttribute("parentID").takeIf(folderId::matches) ?: folder
        val key = item.getAttribute("id").takeIf(folderId::matches) ?: title
        fun resource(asset: Asset, isRaw: Boolean): SonyResource {
            val ext = if (isRaw) "ARW" else "JPG"
            val name = if (isRaw == title.endsWith(".ARW", true)) title else title.substringBeforeLast('.') + "." + ext
            val file = CameraFile("$directory/$key/$ext", name, asset.bytes, directory, cameraJpeg = !asset.original || (!isRaw && title.endsWith(".ARW", true)))
            return SonyResource(file, asset.uri, (thumb ?: small ?: large)?.uri, (large ?: small ?: thumb)?.uri)
        }
        // A RAW title can expose only JPEG_LRG generated by the camera. Never save this
        // as ARW or promote JPEG_TN / JPEG_SM to a downloadable photograph.
        return buildList {
            if (raw != null) add(resource(raw, true))
            if (jpeg != null) add(resource(jpeg, false))
            else if (raw == null && large != null) add(resource(large, false))
        }
    }
}
