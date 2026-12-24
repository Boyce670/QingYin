package com.boyce.guangjian.camera

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Socket

internal class LumixHttp(makeSocket: () -> Socket, bind: (Socket) -> Unit) {
    private val http = CameraHttp(LUMIX_HOST, makeSocket, bind)
    val closed get() = http.closed
    fun close() = http.close()

    suspend fun text(path: String): String = readText(80, path, null, 64 * 1024L)
    suspend fun browse(soap: String): String = readText(60606, "/Server0/CDS_control", soap, 1024 * 1024L)

    private suspend fun readText(port: Int, path: String, body: String?, limit: Long): String {
        val bytes = ByteArrayOutputStream()
        http.request(port, path, body, limit, 0, body?.let { "$LUMIX_CDS#Browse" }) { data, n, _ -> bytes.write(data, 0, n) }
        return bytes.toString("UTF-8").removePrefix("\uFEFF")
    }

    suspend fun image(resource: LumixResource, output: OutputStream, preview: Boolean, progress: (Long) -> Unit) {
        val limit = if (preview) 8L * 1024 * 1024 else LUMIX_LIMIT
        val jpeg = resource.path.substringAfterLast('.').startsWith('J', ignoreCase = true)
        val header = ByteArray(8)
        var last = 0
        var endMarker = false
        val received = http.request(LUMIX_MEDIA, resource.path, null, limit, resource.size, media = true) { data, n, count ->
            val before = count - n
            if (before < header.size) data.copyInto(header, before.toInt(), 0, minOf(n, 8 - before.toInt()))
            if (jpeg) {
                // Some cameras append sector padding after EOI.
                for (i in n - 1 downTo 0) {
                    if (data[i] == 0.toByte()) continue
                    endMarker = data[i] == (-39).toByte() && (if (i == 0) last else data[i - 1].toInt()) == -1
                    break
                }
                last = data[n - 1].toInt()
            }
            output.write(data, 0, n)
            progress(count)
        }
        val valid = if (jpeg) {
            header[0].toInt() == -1 && header[1].toInt() == -40 && header[2].toInt() == -1 && endMarker
        } else {
            val offset = (4..7).fold(0L) { v, i -> v or ((header[i].toLong() and 255) shl (8 * (i - 4))) }
            header[0].toInt() == 73 && header[1].toInt() == 73 && header[2].toInt() == 85 &&
                header[3].toInt() == 0 && offset in 8 until received
        }
        if (!valid || received < 8) throw IOException("Invalid LUMIX photo")
    }
}
