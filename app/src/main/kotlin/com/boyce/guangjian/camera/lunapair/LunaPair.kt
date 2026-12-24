// Adapted for in-memory BLE pairing from OpenCine's LunaBackend and LunaBluetoothAuthorization.
// Copyright 2026 Erik Sutton and OpenCine contributors. SPDX-License-Identifier: Apache-2.0
@file:Suppress("MissingPermission")

package com.boyce.guangjian.camera.lunapair

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class LunaDevice(val name: String, val address: String)

// Deliberately not a data class: credentials must never appear in toString().
internal class LunaJoin(val ssid: String, val password: String, val serial: String)

private fun Context.bluetooth() = checkNotNull(getSystemService(BluetoothManager::class.java)?.adapter) {
    "此设备不支持蓝牙。"
}.also { check(it.isEnabled) { "请先打开蓝牙。" } }

internal suspend fun findLunas(context: Context): List<LunaDevice> = withContext(Dispatchers.IO) {
    val scanner = checkNotNull(context.bluetooth().bluetoothLeScanner) { "无法使用低功耗蓝牙扫描。" }
    val service = ParcelUuid(LunaGatt.SERVICE)
    val devices = ConcurrentHashMap<String, LunaDevice>()
    val failure = CompletableDeferred<Exception>()
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            if (record.serviceUuids?.contains(service) != true) return
            try {
                val address = result.device.address
                val name = record.deviceName ?: result.device.name ?: "Luna Ultra"
                devices[address] = LunaDevice(name, address)
            } catch (error: SecurityException) {
                failure.complete(error)
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            failure.complete(IllegalStateException("蓝牙扫描失败（$errorCode）。"))
        }
    }
    val filter = ScanFilter.Builder().setServiceUuid(service).build()
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    try {
        scanner.startScan(listOf(filter), settings, callback)
        withTimeoutOrNull(5_000) { failure.await() }?.let { throw it }
    } finally {
        runCatching { scanner.stopScan(callback) }
    }
    devices.values.sortedWith(compareBy({ it.name }, { it.address }))
}

internal suspend fun pairLuna(context: Context, device: LunaDevice, identity: String): LunaJoin =
    withContext(Dispatchers.IO) {
        require(identity.length == 36 && UUID.fromString(identity).toString().equals(identity, true))
        val selected = context.bluetooth().getRemoteDevice(device.address)
        val link = LunaGatt()
        try {
            link.connect(context.applicationContext, selected)
            link.authorize(identity.toByteArray())
        } finally {
            link.close()
        }
    }

private const val MODEL = "Insta360 Luna Ultra"

private suspend fun LunaGatt.authorize(identity: ByteArray): LunaJoin = with(LunaWire) {
    val initial = bytes(request(8, options(48, 15, 30)), 2)
    check(text(initial, 48) == MODEL) { "仅支持 Insta360 Luna Ultra。" }
    val serial = text(initial, 15)
    check(serial.isNotBlank() && serial.length <= 128 && serial.none { it.isISOControl() }) { "相机序列号无效。" }

    check(3L in schemes(request(240))) { "相机不支持 AES-GCM。" }
    val pair = keyPair()
    val exchangeBody = integer(1, 3) + blob(2, publicBytes(pair))
    key = exchange(pair, request(241, exchangeBody))
    val verified = bytes(request(8, options(48, 30), encrypted = true), 2)
    check(text(verified, 48) == MODEL) { "加密连接中的相机型号不匹配。" }

    val client = blob(1, identity) + integer(2, 1) + blob(3, identity)
    when (number(request(39, client), 1)) {
        0L -> Unit // This identity is already approved by the camera.
        1L -> requestApproval()
        else -> error("相机未授权此设备。")
    }

    // The normal BLE bootstrap wakes the idle AP. Do not change the camera's network role.
    val reply = request(8, options(36, 37, 43), encrypted = true)
    val options = try { bytes(reply, 2) } finally { reply.fill(0) }
    val wifi = try { bytes(options, 36) } finally { options.fill(0) }
    try {
        val ssid = text(wifi, 1)
        val password = text(wifi, 2)
        check(ssid.isNotBlank() && ssid.toByteArray().size <= 32 && '\u0000' !in ssid &&
            password.length in 8..63 && '\u0000' !in password) { "相机返回的热点信息无效。" }
        LunaJoin(ssid, password, serial)
    } finally {
        wifi.fill(0)
    }
}
