// Adapted from OpenCine LunaWire for the BLE pairing commands only.
// Copyright 2026 Erik Sutton and OpenCine contributors. SPDX-License-Identifier: Apache-2.0
package com.boyce.guangjian.camera.lunapair

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object LunaWire {
    private val magic = "UCD2".toByteArray()
    private val random = SecureRandom()
    private fun checksum(data: ByteArray): Int {
        var crc = -1
        for (byte in data) {
            crc = crc xor (byte.toInt() and 255)
            repeat(32) { crc = (crc shl 1) xor (if (crc < 0) 0x04c11db7 else 0) }
        }
        return crc
    }
    private fun le(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun intAt(bytes: ByteArray, offset: Int): Int = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
    fun encode(sequence: Int, payload: ByteArray, key: ByteArray?): ByteArray {
        val header = magic + byteArrayOf(1, if (key == null) 12 else 43, 4, sequence.toByte()) +
            le(4).putInt(payload.size).array()
        val packet = if (key == null) header + payload else {
            require(key.size == 16)
            val nonce = ByteArray(12).also(random::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            val encrypted = cipher.doFinal(payload)
            header + byteArrayOf(0x40, 0x1d, 3) + nonce +
                encrypted.copyOfRange(payload.size, encrypted.size) + encrypted.copyOf(payload.size)
        }
        return packet + le(4).putInt(checksum(packet)).array()
    }

    fun command(code: Int, id: Int, body: ByteArray): ByteArray =
        le(9).putShort(code.toShort()).put(2).putInt(id or Int.MIN_VALUE).putShort(0).array() + body

    class Frame(private val raw: ByteArray) {
        val type get() = raw[6].toInt() and 255
        val encrypted get() = raw[5].toInt() == 43
        val payload get() = raw.copyOfRange(raw[5].toInt() and 255, raw.size - 4)
        fun message(key: ByteArray?): Message? {
            if (type != 4) return null
            val bytes = if (!encrypted) {
                require(raw[5].toInt() == 12)
                payload
            } else {
                require(key?.size == 16 && raw.sliceArray(12..14).contentEquals(byteArrayOf(0x40, 0x1d, 3)))
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw.copyOfRange(15, 27)))
                cipher.updateAAD(raw.copyOfRange(0, 12))
                cipher.doFinal(payload + raw.copyOfRange(27, 43))
            }
            // Only protobuf command replies/notifications belong on this link.
            require(bytes.size >= 9 && bytes[2].toInt() == 2 && bytes[7].toInt() == 0 && bytes[8].toInt() == 0)
            val code = (bytes[0].toInt() and 255) or ((bytes[1].toInt() and 255) shl 8)
            val message = Message(code, intAt(bytes, 3) and 0x3fffffff, bytes.copyOfRange(9, bytes.size), encrypted)
            bytes.fill(0)
            return message
        }
    }
    class Message(val code: Int, val id: Int, val body: ByteArray, val encrypted: Boolean)

    class Parser {
        private var pending = ByteArray(0)
        fun feed(data: ByteArray): List<Frame> {
            require(data.size <= 32 * 1024 - pending.size) { "Receive buffer exceeded limit" }
            pending += data
            val result = ArrayList<Frame>()
            while (pending.size >= 12) {
                require(pending.copyOfRange(0, 4).contentEquals(magic))
                val headerSize = pending[5].toInt() and 255
                val size = intAt(pending, 8).toLong() and 0xffffffffL
                require(pending[4].toInt() == 1 && headerSize >= 12 && size <= 16 * 1024) { "Invalid UCD2 frame header" }
                val total = headerSize + size.toInt() + 4
                if (pending.size < total) break
                val packet = pending.copyOfRange(0, total)
                require(checksum(packet.copyOfRange(0, total - 4)) == intAt(packet, total - 4)) { "UCD2 checksum mismatch" }
                result += Frame(packet)
                pending = pending.copyOfRange(total, pending.size)
            }
            return result
        }
    }

    private fun varint(number: Long): ByteArray {
        var value = number
        val out = ByteArrayOutputStream()
        while (value !in 0..127) {
            out.write((value.toInt() and 127) or 128)
            value = value ushr 7
        }
        out.write(value.toInt())
        return out.toByteArray()
    }
    fun integer(field: Int, number: Long): ByteArray = varint((field.toLong() shl 3)) + varint(number)
    fun blob(field: Int, bytes: ByteArray): ByteArray = varint((field.toLong() shl 3) or 2) + varint(bytes.size.toLong()) + bytes
    fun options(vararg fields: Int): ByteArray = fields.fold(ByteArray(0)) { result, number -> result + integer(1, number.toLong()) }

    private fun ByteBuffer.varint(): Long {
        var value = 0L
        for (shift in 0..63 step 7) {
            require(hasRemaining()) { "Truncated protobuf varint" }
            val next = get().toInt() and 255
            require(shift != 63 || next <= 1) { "Protobuf varint overflow" }
            value = value or ((next and 127).toLong() shl shift)
            if (next and 128 == 0) return value
        }
        error("Protobuf varint overflow")
    }

    // Skip unrelated fields without copying their contents (including credentials).
    private class Field(val wire: Int, val value: Long = 0, val bytes: ByteArray = byteArrayOf())

    private fun fields(data: ByteArray, wanted: Int): List<Field> {
        val input = ByteBuffer.wrap(data)
        val result = mutableListOf<Field>()
        while (input.hasRemaining()) {
            val tag = input.varint()
            require(tag in 8L..0xffffffffL && result.size < 256)
            val match = (tag ushr 3).toInt() == wanted
            val wire = (tag and 7).toInt()
            if (wire == 0) {
                val value = input.varint()
                if (match) result += Field(wire, value)
                continue
            }
            val length = when (wire) {
                1 -> 8L
                2 -> input.varint()
                5 -> 4L
                else -> error("Unsupported protobuf field")
            }
            require(length in 0L..input.remaining().toLong())
            val end = input.position() + length.toInt()
            if (match) result += Field(wire, bytes = data.copyOfRange(input.position(), end))
            input.position(end)
        }
        return result
    }

    // A missing proto3 enum means zero. A malformed field must never become approval.
    private fun single(data: ByteArray, field: Int, wire: Int): Field? {
        val matches = fields(data, field)
        require(matches.size <= 1 && matches.all { it.wire == wire })
        return matches.firstOrNull()
    }

    fun number(data: ByteArray, field: Int): Long = single(data, field, 0)?.value ?: 0L
    fun bytes(data: ByteArray, field: Int): ByteArray = single(data, field, 2)?.bytes ?: byteArrayOf()

    fun text(data: ByteArray, field: Int): String {
        val raw = bytes(data, field)
        return try { raw.decodeToString(throwOnInvalidSequence = true) } finally { raw.fill(0) }
    }

    fun schemes(data: ByteArray): List<Long> = buildList {
        for (field in fields(data, 1)) {
            when (field.wire) {
                0 -> add(field.value)
                2 -> {
                    val packed = ByteBuffer.wrap(field.bytes)
                    while (packed.hasRemaining()) {
                        require(size < 256)
                        add(packed.varint())
                    }
                }
                else -> error("Invalid encryption capability field")
            }
        }
    }

    fun keyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    fun publicBytes(pair: KeyPair): ByteArray {
        val point = (pair.public as ECPublicKey).w
        fun fixed(value: BigInteger): ByteArray {
            val source = value.toByteArray()
            val size = minOf(32, source.size)
            return source.copyInto(ByteArray(32), 32 - size, source.size - size)
        }
        return byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY)
    }

    private fun derive(secret: ByteArray): ByteArray {
        fun hmac(key: ByteArray, body: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(body)
        }
        val prk = hmac("UCD2-ENCRYPT".toByteArray(), secret)
        return try {
            hmac(prk, "AES-SESSION-KEY".toByteArray() + byteArrayOf(1)).copyOf(16)
        } finally {
            prk.fill(0)
        }
    }
    fun exchange(pair: KeyPair, reply: ByteArray): ByteArray {
        require(number(reply, 1) == 1L) { "Camera rejected encryption key exchange" }
        val encoded = bytes(reply, 2)
        require(encoded.size == 65 && encoded[0].toInt() == 4 && encoded.drop(1).any { it.toInt() != 0 })
        val point = ECPoint(BigInteger(1, encoded.copyOfRange(1, 33)), BigInteger(1, encoded.copyOfRange(33, 65)))
        val public = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, (pair.public as ECPublicKey).params))
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(public, true)
            generateSecret()
        }
        return try { derive(secret) } finally { secret.fill(0) }
    }
}
