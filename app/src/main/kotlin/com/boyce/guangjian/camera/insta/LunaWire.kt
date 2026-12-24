// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.UUID

internal fun lunaCheck(ok: Boolean, message: String = "Invalid Luna response") {
    if (!ok) throw IOException(message)
}

// UCD2 uses 32 polynomial steps per input byte, unlike java.util.zip.CRC32.
internal object LunaWire {
    val preface = byteArrayOf(17, 0, 0, 0, 6, 0, 0, -81, -6, -81, -6, -81, -6, -81, -6, -81, -6)
    private val table = IntArray(256) {
        var value = it shl 24
        repeat(8) { value = (value shl 1) xor if (value < 0) 0x04c11db7 else 0 }
        value
    }

    private fun checksum(header: ByteArray, payload: ByteArray): Int {
        var crc = -1
        for (data in arrayOf(header, payload)) for (b in data) {
            crc = crc xor (b.toInt() and 255)
            repeat(4) { crc = (crc shl 8) xor table[crc ushr 24] }
        }
        return crc
    }

    fun packet(sequence: Int, payload: ByteArray = byteArrayOf()): ByteArray {
        val type = if (payload.isEmpty()) 5 else 4
        val header = ByteBuffer.allocate(12).order(LITTLE_ENDIAN)
            .putInt(0x32444355).put(1).put(12).put(type.toByte()).put(sequence.toByte())
            .putInt(payload.size).array()
        return header + payload + ByteBuffer.allocate(4).order(LITTLE_ENDIAN)
            .putInt(checksum(header, payload)).array()
    }

    fun message(code: Int, id: Int, body: ByteArray, content: Int = 2): ByteArray =
        ByteBuffer.allocate(9).order(LITTLE_ENDIAN).putShort(code.toShort()).put(content.toByte())
            .putInt(id).putShort(0).array() + body

    // An empty frame is a type-5 greeting/heartbeat only.
    fun read(input: DataInputStream, limit: Int): ByteBuffer {
        val header = ByteArray(12).also { input.readFully(it) }
        val fields = ByteBuffer.wrap(header).order(LITTLE_ENDIAN)
        lunaCheck(fields.int == 0x32444355 && fields.short.toInt() == 0x0c01)
        val type = header[6].toInt()
        val length = fields.getInt(8)
        lunaCheck((type == 5 && length == 0) || (type == 4 && length in 9..limit))
        val payload = ByteArray(length).also { input.readFully(it) }
        lunaCheck(Integer.reverseBytes(input.readInt()) == checksum(header, payload), "Bad UCD2 checksum")
        return ByteBuffer.wrap(payload).order(LITTLE_ENDIAN)
    }
}

internal class LunaControl(private val input: DataInputStream, private val output: OutputStream) {
    private var sequence = 0
    private var identifier = 0

    @Synchronized
    fun send(payload: ByteArray = byteArrayOf()) {
        output.write(LunaWire.packet(++sequence, payload))
    }

    fun greet() {
        output.write(LunaWire.preface)
        lunaCheck(!LunaWire.read(input, 0).hasRemaining())
        send()
    }

    fun authorize(identity: UUID, expectedSerial: String?) {
        val info = LunaProto(request(8, byteArrayOf(8, 48, 8, 15, 8, 30))!!)
        val options = LunaProto(info.bytes(2))
        lunaCheck(options.bytes(48).decodeToString() == "Insta360 Luna Ultra", "Not an Insta360 Luna Ultra")
        if (!expectedSerial.isNullOrEmpty()) {
            val serial = options.all(15).singleOrNull()
            lunaCheck(serial != null && serial.contentEquals(expectedSerial.encodeToByteArray()),
                "Luna Wi-Fi camera does not match Bluetooth camera")
        }
        val uuid = identity.toString().uppercase()
        val auth = LunaProto.string(1, uuid) + byteArrayOf(16, 1) + LunaProto.string(3, uuid)
        val status = LunaProto(request(39, auth)!!).number(1)
        lunaCheck(status == 0L, "Luna requires Bluetooth approval for this client UUID")
        // Session-only album access, needed for HTTP on some firmware. Never enter shooting view.
        request(118, byteArrayOf(8, 1), optional = true)
    }

    // Only one request is outstanding. Heartbeats share the writer but never wait on a read.
    fun request(code: Int, body: ByteArray, optional: Boolean = false): ByteArray? {
        val id = ++identifier
        send(LunaWire.message(code, id or Int.MIN_VALUE, body))
        val limit = if (code == 11) 4 * 1024 * 1024 else 128 * 1024
        repeat(512) {
            val frame = LunaWire.read(input, limit)
            if (!frame.hasRemaining()) return@repeat
            val result = frame.short.toInt() and 0xffff
            val content = frame.get().toInt()
            val responseId = frame.int and 0x3fffffff
            lunaCheck(frame.short.toInt() == 0 && content in 1..2)
            if (result >= 8192) return@repeat // asynchronous camera notification
            lunaCheck(responseId == id, "Unmatched Luna reply")
            if (optional && result == 500) return null
            lunaCheck(result == 200, "Luna command $code failed ($result)")
            lunaCheck(code == 11 || content == 2)
            return ByteArray(frame.remaining()).also { frame.get(it) }
        }
        throw IOException("Too many unsolicited Luna frames")
    }
}

// Only varints and length-delimited fields are consumed. Skip fixed-width metadata.
internal class LunaProto(data: ByteArray) {
    private val numbers = mutableMapOf<Int, Long>()
    private val ambiguous = mutableSetOf<Int>()
    private val blobs = mutableMapOf<Int, MutableList<ByteArray>>()

    init {
        val input = ByteBuffer.wrap(data)
        fun readVarint(): Long {
            var value = 0L
            for (shift in 0..63 step 7) {
                lunaCheck(input.hasRemaining())
                val b = input.get().toInt() and 255
                lunaCheck(shift < 63 || b <= 1)
                value = value or ((b and 127).toLong() shl shift)
                if (b < 128) return value
            }
            throw IOException("Invalid Luna varint")
        }

        var count = 0
        while (input.hasRemaining()) {
            val key = readVarint()
            lunaCheck(++count <= 1024 && key in 8..0xffffffffL)
            val field = (key ushr 3).toInt()
            when (val wire = (key and 7).toInt()) {
                0 -> if (numbers.put(field, readVarint()) != null) ambiguous.add(field)
                2 -> {
                    val length = readVarint()
                    lunaCheck(length in 0..input.remaining().toLong())
                    blobs.getOrPut(field) { mutableListOf() }.add(ByteArray(length.toInt()).also { input.get(it) })
                }
                1, 5 -> {
                    ambiguous.add(field)
                    val size = if (wire == 1) 8 else 4
                    lunaCheck(input.remaining() >= size)
                    input.position(input.position() + size)
                }
                else -> throw IOException("Unsupported Luna field")
            }
        }
    }

    fun bytes(field: Int) = all(field).singleOrNull() ?: throw IOException("Missing Luna field")
    fun all(field: Int): List<ByteArray> {
        lunaCheck(field !in numbers && field !in ambiguous)
        return blobs[field].orEmpty()
    }
    fun number(field: Int): Long {
        lunaCheck(field !in blobs && field !in ambiguous)
        return numbers[field] ?: 0L
    }

    companion object {
        fun varint(value: Int): ByteArray = if (value < 128) byteArrayOf(value.toByte())
            else byteArrayOf((value or 128).toByte()) + varint(value ushr 7)

        fun string(field: Int, text: String): ByteArray {
            val bytes = text.encodeToByteArray()
            return varint(field * 8 + 2) + varint(bytes.size) + bytes
        }
    }
}
