package com.boyce.guangjian.camera

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A fresh, explicitly bound socket per request. No URL handler, proxy, cookies or redirect logic. */
internal class CameraHttp(
    private val host: String, private val makeSocket: () -> Socket, private val bind: (Socket) -> Unit
) {
    init { require(host == LUMIX_HOST || host == SONY_HOST) }
    private val address = InetAddress.getByAddress(host.split('.').map { it.toInt().toByte() }.toByteArray())
    private var active: Socket? = null
    @Volatile var closed = false
        private set

    fun close() {
        val socket = synchronized(this) {
            closed = true
            active
        }
        socket?.abort()
    }

    private fun Socket.abort() {
        try { close() } catch (_: IOException) {}
    }

    suspend fun request(
        port: Int, path: String, body: String?, limit: Long, expected: Long,
        soapAction: String? = null, media: Boolean = false,
        consume: (ByteArray, Int, Long) -> Unit,
    ): Long = coroutineScope {
        ensureActive()
        require(if (host == SONY_HOST) port == 60151 || port == SONY_PORT
            else port == 80 || port == 60606 || port == LUMIX_MEDIA)
        require(path.startsWith("/") && path.all { it.code in 33..126 })
        require((body == null) == (soapAction == null))
        val socket = synchronized(this@CameraHttp) {
            if (closed || active != null) throw IOException("Camera connection unavailable")
            makeSocket().also { active = it }
        }
        val deadline = launch(Dispatchers.Default) {
            delay(if (limit > 16L * 1024 * 1024) 300_000L else 30_000L)
            socket.abort()
        }
        try {
            bind(socket)
            socket.soTimeout = 15_000
            socket.connect(InetSocketAddress(address, port), 6_000)
            val request = buildString {
                append(if (body == null) "GET" else "POST").append(" $path HTTP/1.1\r\n")
                append("Host: $host:$port\r\nConnection: close\r\nAccept-Encoding: identity\r\n")
                if (body != null) {
                    append("SOAPAction: \"$soapAction\"\r\nContent-Type: text/xml; charset=\"utf-8\"\r\n")
                    append("Content-Length: ${body.toByteArray().size}\r\n")
                }
                append("\r\n")
                if (body != null) append(body)
            }
            socket.getOutputStream().apply { write(request.toByteArray()); flush() }
            val input = BufferedInputStream(socket.getInputStream(), 32 * 1024)
            val headers = input.headers()
            val chunked = headers["transfer-encoding"]?.let {
                if (!it.equals("chunked", true)) throw IOException("Unsupported transfer encoding")
                true
            } ?: false
            val length = headers.length("content-length")
            val fileSize = if (media) headers.length("x-file_size") else null
            // Some firmware reports stale DIDL sizes during mode changes. Never
            // publish a conflicting result; let the user refresh the directory.
            val sizes = listOfNotNull(length, fileSize, expected.takeIf { it > 0 })
            if ((chunked && length != null) || sizes.distinct().size > 1 || sizes.any { it !in 1..limit } ||
                (media && sizes.isEmpty() && !chunked)) {
                throw IOException("Invalid Camera response size")
            }
            val target = sizes.firstOrNull()
            val buffer = ByteArray(32 * 1024)
            var received = 0L
            fun copy(amount: Long?) {
                if (amount != null && amount > (target ?: limit) - received) throw IOException("Oversize Camera response")
                var remaining = amount ?: (limit + 1)
                while (remaining > 0) {
                    ensureActive()
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (n == -1 && amount == null) break
                    if (n <= 0) throw EOFException("Incomplete Camera transfer")
                    received += n
                    if (received > limit || closed) throw IOException("Camera transfer stopped")
                    consume(buffer, n, received)
                    remaining -= n
                }
            }
            if (chunked) {
                var chunks = 0
                while (true) {
                    val hex = input.line(128).substringBefore(';')
                    val n = hex.toLongOrNull(16) ?: throw IOException("Bad HTTP chunk")
                    if (n < 0 || ++chunks > 131072) throw IOException("Invalid HTTP chunks")
                    if (n > 0) copy(n)
                    if (input.line(2).isNotEmpty()) throw IOException("Invalid HTTP chunk delimiter")
                    if (n == 0L) break
                }
            } else copy(length)
            if (closed || received == 0L || (target != null && target != received)) {
                throw IOException("Incomplete Camera response")
            }
            received
        } finally {
            deadline.cancel()
            socket.abort()
            synchronized(this@CameraHttp) { active = null }
        }
    }
}

private fun BufferedInputStream.line(max: Int): String {
    val line = StringBuilder()
    while (line.length < max) {
        val c = read()
        if (c == 13 && read() == 10) return line.toString()
        if (c !in 32..255 && c != 9) throw IOException("Malformed HTTP line")
        line.append(c.toChar())
    }
    throw IOException("HTTP line too long")
}

private fun BufferedInputStream.headers(): Map<String, String> {
    val status = line(1024).split(' ', limit = 3)
    if (status.size < 2 || status[0] !in listOf("HTTP/1.1", "HTTP/1.0")) throw IOException("Invalid HTTP status")
    if (status[1] != "200") throw CameraHttpError(status[1].toIntOrNull() ?: -1)
    val result = mutableMapOf<String, String>()
    var remaining = 16 * 1024
    while (true) {
        val field = line(remaining)
        if (field.isEmpty()) break
        remaining -= field.length + 2
        val name = field.substringBefore(':').lowercase()
        if (':' !in field || name.isBlank() || name != name.trim()) throw IOException("Invalid HTTP field")
        val old = result.put(name, field.substringAfter(':').trim())
        if (old != null && name in listOf("content-length", "transfer-encoding", "content-encoding", "x-file_size")) {
            throw IOException("Ambiguous HTTP framing")
        }
    }
    if ("content-range" in result || !result.getOrDefault("content-encoding", "identity").equals("identity", true)) {
        throw IOException("Unexpected Camera response encoding")
    }
    return result
}

private fun Map<String, String>.length(key: String): Long? = get(key)?.let {
    it.toLongOrNull() ?: throw IOException("Invalid HTTP length")
}

internal class CameraHttpError(val status: Int) : IOException("Camera HTTP $status")
