// Browse resource selection adapted from PigHoush/g9-remote, G9Client.kt (MIT).
// Copyright (c) 2026 PigHoush. See PanasonicSource.kt for revision and references.
package com.boyce.guangjian.camera

import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

internal const val LUMIX_CDS = "urn:schemas-upnp-org:service:ContentDirectory:1"
internal const val LUMIX_PAGE = 50
internal const val LUMIX_HOST = "192.168.54.1"
internal const val LUMIX_MEDIA = 50001
internal const val LUMIX_LIMIT = 512L * 1024 * 1024

internal data class LumixResource(val path: String, val size: Long)
internal data class LumixPhoto(
    val file: CameraFile, val original: LumixResource, val thumb: LumixResource?, val large: LumixResource?,
)
internal data class LumixPage(val count: Int, val total: Int, val photos: List<LumixPhoto>)

internal class LumixNode(val name: String, val info: String?, val size: String?) {
    val children = mutableListOf<LumixNode>()
    val text = StringBuilder()
    val value get() = text.toString().trim()
    fun child(tag: String) = children.singleOrNull { it.name == tag }
        ?: throw IOException("Missing or duplicate LUMIX field $tag")
}

// Both SOAP and the escaped DIDL are untrusted. Supply only UTF-8 decoded characters
// to the parser, prohibit DTDs before parsing, and bound the tree even on Android SAX.
internal fun lumixXml(xml: String, root: String): LumixNode {
    if ("<!DOCTYPE" in xml || "<!ENTITY" in xml) throw IOException("Unexpected XML declaration")
    val doc = LumixNode("", null, null)
    val stack = mutableListOf(doc)
    var count = 0
    val handler = object : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("External entities forbidden")

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            if (++count > 4096 || stack.size > 20 || attributes.length > 48) throw SAXException("XML limit")
            val node = LumixNode(localName, attributes.getValue("protocolInfo"), attributes.getValue("size"))
            stack.last().children.add(node)
            stack.add(node)
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            stack.last().text.append(ch, start, length)
        }
        override fun endElement(uri: String, localName: String, qName: String) {
            stack.removeAt(stack.lastIndex)
        }
    }
    try {
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        factory.newSAXParser().parse(InputSource(StringReader(xml)), handler)
    } catch (e: SAXException) {
        throw IOException("Malformed LUMIX XML", e)
    }
    return doc.child(root)
}

internal fun lumixPage(xml: String, start: Int): LumixPage {
    val response = lumixXml(xml, "Envelope").child("Body").child("BrowseResponse")
    val count = response.child("NumberReturned").value.toIntOrNull() ?: -1
    val total = response.child("TotalMatches").value.toIntOrNull() ?: -1
    if (count !in 0..LUMIX_PAGE || total !in (start + count)..100_000 || (count == 0 && start < total)) {
        throw IOException("Invalid LUMIX page counters")
    }
    val result = response.child("Result")
    val entries = when {
        result.children.isNotEmpty() -> result.child("DIDL-Lite").children
        count == 0 && result.value.isEmpty() -> emptyList()
        else -> lumixXml(result.value, "DIDL-Lite").children
    }
    if (entries.size != count) throw IOException("Incomplete LUMIX directory")
    return LumixPage(count, total, entries.filter { it.name == "item" }.flatMap { it.photos() })
}

// Only accept a literal camera origin and a single known media path. Never resolve a
// hostname, percent-decode, follow a URL, or manufacture a missing companion file.
private val mediaPath = Regex("""/D[OTSL][0-9]{1,20}\.(?:JPG|JPEG|RW2|RAW)""", RegexOption.IGNORE_CASE)
private val profile = Regex("""(?:^|[;:])PANASONIC\.COM_PN=([^;]*)""")

private fun LumixNode.photos(): List<LumixPhoto> {
    if (children.any { it.name == "class" && !it.value.startsWith("object.item.imageItem") }) return emptyList()
    val originals = mutableMapOf<String, LumixResource>()
    var small: LumixResource? = null
    var large: LumixResource? = null
    for (res in children.filter { it.name == "res" }) {
        val prefix = "http://$LUMIX_HOST:$LUMIX_MEDIA"
        if (res.children.isNotEmpty() || !res.value.startsWith(prefix)) continue
        val path = res.value.removePrefix(prefix)
        if (!mediaPath.matches(path)) continue
        val size = if (res.size == null) 0L else res.size.toLongOrNull() ?: continue
        if (size !in 0..LUMIX_LIMIT) continue
        val resource = LumixResource(path, size)
        val jpeg = path.substringAfterLast('.').startsWith('J', ignoreCase = true)
        val kind = profile.find(res.info.orEmpty())?.groupValues?.get(1)
        when (path[2].uppercaseChar()) {
            'T' -> if (jpeg && (kind == null || kind == "CAM_TN")) small = resource
            'S', 'L' -> if (jpeg && (kind == null || kind == "CAM_LRGTN")) large = resource
            'O' -> {
                val allowed = when (kind) {
                    null -> true
                    "CAM_ORG", "CAM_RAW_JPG", "CAM_HSP_JPG", "CAM_HSP_RAW_JPG" -> jpeg
                    "CAM_RAW", "CAM_HSP_RAW" -> !jpeg
                    else -> false
                }
                if (allowed) originals.getOrPut(if (jpeg) "jpeg" else "raw") { resource }
            }
        }
    }
    return originals.values.map {
        LumixPhoto(CameraFile(it.path, it.path.drop(1), it.size), it, small, large)
    }
}
