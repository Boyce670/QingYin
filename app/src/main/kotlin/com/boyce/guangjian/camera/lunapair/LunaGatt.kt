// Adapted from OpenCine LunaGatt and LunaChannel for one serial BLE authorization.
// Copyright 2026 Erik Sutton and OpenCine contributors. SPDX-License-Identifier: Apache-2.0
@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.boyce.guangjian.camera.lunapair

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("MissingPermission")
internal class LunaGatt : BluetoothGattCallback() {
    companion object {
        val SERVICE: UUID = UUID.fromString("0000be80-0000-1000-8000-00805f9b34fb")
        private val WRITE = UUID.fromString("0000be81-0000-1000-8000-00805f9b34fb")
        private val NOTIFY = UUID.fromString("0000be82-0000-1000-8000-00805f9b34fb")
        private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private var gatt: BluetoothGatt? = null
    private lateinit var writer: BluetoothGattCharacteristic
    private val connected = CompletableDeferred<Unit>()
    private val discovered = CompletableDeferred<Unit>()
    private val configuredMtu = CompletableDeferred<Int>()
    private val subscribed = CompletableDeferred<Unit>()
    private var chunkSize = 20
    @Volatile private var writeDone: CompletableDeferred<Unit>? = null

    private val parser = LunaWire.Parser()
    private var id = 0
    private class Pending(val id: Int, val encrypted: Boolean) {
        val reply = CompletableDeferred<LunaWire.Message>()
    }
    @Volatile private var pending: Pending? = null
    @Volatile private var approvals: Channel<ByteArray>? = null
    @Volatile private var failure: Exception? = null
    @Volatile var key: ByteArray? = null

    private fun fail(error: Exception) {
        failure = error
        listOf(connected, discovered, configuredMtu, subscribed, writeDone, pending?.reply).forEach {
            it?.completeExceptionally(error)
        }
        approvals?.close(error)
    }

    private fun complete(step: CompletableDeferred<Unit>, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) step.complete(Unit)
        else fail(IllegalStateException("蓝牙操作失败（$status）。"))
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
            fail(IllegalStateException("相机蓝牙已断开（$status）。"))
        } else if (state == BluetoothProfile.STATE_CONNECTED) connected.complete(Unit)
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = complete(discovered, status)

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
        configuredMtu.complete(if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23)
    }

    override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (descriptor.uuid == CCCD && descriptor.characteristic?.uuid == NOTIFY) complete(subscribed, status)
    }

    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
        if (c.uuid == WRITE) writeDone?.let { complete(it, status) }
    }

    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid == NOTIFY) receive(value)
    }

    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        if (Build.VERSION.SDK_INT < 33 && c.uuid == NOTIFY) c.value?.let(::receive)
    }

    @Synchronized private fun receive(value: ByteArray) {
        if (failure != null) return
        try {
            for (frame in parser.feed(value)) {
                val message = frame.message(key) ?: continue
                when (message.code) {
                    200, 500, 505 -> {
                        val current = pending ?: continue
                        if (current.id != message.id) continue
                        check(current.encrypted == message.encrypted) { "相机响应的加密状态不符。" }
                        current.reply.complete(message)
                    }
                    8209, 8228 -> approvals?.let { check(it.trySend(message.body).isSuccess) }
                }
            }
        } catch (error: Exception) {
            fail(error)
        }
    }

    private suspend fun <T : Any> CompletableDeferred<T>.waitFor(ms: Long = 10_000): T {
        failure?.let { throw it }
        return withTimeoutOrNull(ms) { await() } ?: error("相机蓝牙响应超时。")
    }

    suspend fun connect(context: Context, device: BluetoothDevice) {
        val link = checkNotNull(device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE))
        gatt = link
        connected.waitFor(20_000)
        check(link.discoverServices())
        discovered.waitFor(15_000)
        val service = checkNotNull(link.getService(SERVICE)) { "未找到 Luna 蓝牙服务。" }
        writer = checkNotNull(service.getCharacteristic(WRITE))
        val notify = checkNotNull(service.getCharacteristic(NOTIFY))
        check(writer.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
        check(notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
        if (link.requestMtu(515)) chunkSize = (configuredMtu.waitFor() - 3).coerceIn(20, 206)
        check(link.setCharacteristicNotification(notify, true))
        val descriptor = checkNotNull(notify.getDescriptor(CCCD))
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) {
            check(link.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS)
        } else {
            descriptor.value = enable
            check(link.writeDescriptor(descriptor))
        }
        subscribed.waitFor()
    }

    private suspend fun write(packet: ByteArray) {
        val link = checkNotNull(gatt)
        for (offset in packet.indices step chunkSize) {
            currentCoroutineContext().ensureActive()
            val chunk = packet.copyOfRange(offset, minOf(offset + chunkSize, packet.size))
            val done = CompletableDeferred<Unit>()
            writeDone = done
            try {
                failure?.let { throw it }
                val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                if (Build.VERSION.SDK_INT >= 33) {
                    check(link.writeCharacteristic(writer, chunk, type) == BluetoothStatusCodes.SUCCESS)
                } else {
                    writer.writeType = type
                    writer.value = chunk
                    check(link.writeCharacteristic(writer))
                }
                done.waitFor()
            } finally {
                writeDone = null
            }
        }
    }

    suspend fun request(code: Int, body: ByteArray = byteArrayOf(), encrypted: Boolean = false): ByteArray {
        val current = Pending(++id, encrypted)
        val payload = LunaWire.command(code, id, body)
        val packet = LunaWire.encode(id, payload, if (encrypted) checkNotNull(key) else null)
        pending = current
        try {
            write(packet)
            val reply = current.reply.waitFor()
            check(reply.code != 505) { "相机正在切换网络，请稍后重试。" }
            check(reply.code == 200) { "相机拒绝了配对请求。" }
            return reply.body
        } finally {
            pending = null
        }
    }

    suspend fun requestApproval() {
        // Arm only for this request. The notification may arrive beside its acknowledgment.
        val queue = Channel<ByteArray>(16)
        approvals = queue
        try {
            request(86, LunaWire.integer(1, 1))
            val approved = withTimeoutOrNull(120_000) {
                for (body in queue) {
                    if (LunaWire.number(body, 2) in 0L..1L) return@withTimeoutOrNull LunaWire.number(body, 1) == 0L
                }
                false
            }
            check(approved == true) { "未获得机身批准，请在相机上确认配对。" }
        } finally {
            approvals = null
            queue.cancel()
        }
    }

    fun close() {
        synchronized(this) {
            failure = IllegalStateException("蓝牙连接已关闭。")
            key?.fill(0)
            key = null
        }
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }
}
