// XPushList and DIDL browsing adapted from OpenAlpha (2023 Cole Roberts) and
// ImagingEdge-Next (2025 kalicyh), both MIT. See THIRD-PARTY-NOTICES.md.
package com.boyce.guangjian.camera

import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Proxy
import java.net.Socket
import java.net.URI
import org.w3c.dom.Element

/** Send to Smartphone mode, not the separate remote-shooting or Creators' App APIs. */
internal class SonySource internal constructor(
    makeSocket: () -> Socket, bind: (Socket) -> Unit
) : CameraSource {
    constructor(network: Network) : this({ Socket(Proxy.NO_PROXY) }, network::bindSocket)

    private val http = CameraHttp(SONY_HOST, makeSocket, bind)
    private val inventory = mutableMapOf<String, SonyResource>()
    private val folders = ArrayDeque<String>()
    private val visited = mutableSetOf<String>()
    private var offset = 0
    private var previous: Pair<List<String>, List<String>>? = null
    private var connected = false
    private var usePushList = false
    override val isClosed get() = http.closed
    override fun close() = http.close()

    private suspend fun soap(action: String, folder: String = "PushRoot"): Element {
        val path = if (action == "Browse") "/upnp/control/ContentDirectory" else "/upnp/control/XPushList"
        val message = SonyDirectory.request(action, folder, offset)
        val bytes = ByteArrayOutputStream()
        http.request(SONY_PORT, path, message.toString(Charsets.UTF_8), 2L * 1024 * 1024, 0,
            "${SonyDirectory.service(action)}#$action") { data, count, _ -> bytes.write(data, 0, count) }
        return SonyDirectory.response(bytes.toString("UTF-8"), action)
    }

    override suspend fun connect() {
        check(!connected && !isClosed)
        soap("X_TransferStart")
        // Some firmware only implements the mandatory transfer start + standard Browse.
        val root = try { SonyDirectory.pushRoot(soap("X_GetPushRoot")) }
        catch (e: CameraHttpError) {
            if (e.status != 404 && e.status != 500) throw e
            "PushRoot"
        }
        folders.add(root)
        visited.add(root)
        connected = true
    }

    private suspend fun browse(folder: String): SonyPage {
        if (!usePushList) {
            try { return SonyDirectory.page(soap("Browse", folder), folder) }
            catch (e: CameraHttpError) {
                if (e.status !in listOf(404, 500) || offset != 0) throw e
                usePushList = true
            }
        }
        return SonyDirectory.page(soap("X_GetContentList", folder), folder)
    }

    override suspend fun nextPage(): CameraPage {
        check(connected && !isClosed)
        val folder = folders.firstOrNull() ?: return CameraPage(emptyList(), false)
        val page = browse(folder)
        val signature = page.folders to page.photos.map { it.file.id }
        if (page.returned > 0 && signature == previous &&
            (page.folders.isNotEmpty() || page.photos.isNotEmpty())) throw IOException("Repeated Sony page")
        if (page.returned == 0 && (page.total ?: 0) > offset) throw IOException("Missing Sony page")
        for (id in page.folders) if (visited.add(id)) folders.add(id)
        val files = page.photos.filter { it.file.id !in inventory }.distinctBy { it.file.id }
        if (visited.size > 4096 || inventory.size + files.size > 100_000) throw IOException("Sony album too large")
        files.forEach { inventory[it.file.id] = it }
        offset += page.returned
        previous = signature
        if (page.total?.let { offset >= it } ?: (page.returned < SONY_PAGE)) {
            folders.removeFirst()
            offset = 0
            previous = null
        }
        return CameraPage(files.map { it.file }, folders.isNotEmpty())
    }

    private fun resource(file: CameraFile) =
        inventory[file.id]?.takeIf { it.file == file } ?: throw IOException("Unknown Sony file")

    private suspend fun get(
        uri: URI, stream: OutputStream, expected: Long, limit: Long, progress: (Long) -> Unit
    ) {
        val path = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
        http.request(uri.port, path, null, limit, expected, media = true) { bytes, count, done ->
            stream.write(bytes, 0, count)
            progress(done)
        }
    }

    override suspend fun preview(file: CameraFile, large: Boolean): ByteArray? {
        val item = resource(file)
        val uri = (if (large) item.large else item.thumb) ?: return null
        val bytes = ByteArrayOutputStream()
        get(uri, bytes, 0, 12L * 1024 * 1024) {}
        return bytes.toByteArray()
    }

    override suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit) {
        get(resource(file).original, output, file.bytes, SONY_LIMIT, progress)
    }
}
