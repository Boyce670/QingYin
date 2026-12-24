package com.boyce.guangjian.camera

import com.boyce.guangjian.grading.isCameraRaw
import com.boyce.guangjian.grading.rawMimeTypes
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.*

class BrandFormatTest {
    @Test fun wifiModelsDoNotRequestBluetooth() {
        for (brand in CameraBrand.entries.filterNot { it.bluetooth }) {
            val names = searchPermissions(brand, 36)
            assertFalse(names.any { it.contains("BLUETOOTH") })
            assertTrue(names.any { it.endsWith("NEARBY_WIFI_DEVICES") })
        }
        assertTrue(CameraBrand.PANASONIC.matches("G9-32151E"))
        assertTrue(CameraBrand.PANASONIC.matches("LUMIX-GH6"))
        assertTrue(CameraBrand.SONY.matches("DIRECT-xY:ILCE-7M3"))
        assertTrue(CameraBrand.SONY.matches("DIRECT-123:DSC-RX100M5"))
        assertFalse(CameraBrand.SONY.matches("DIRECT-xY-Printer"))
        assertTrue(CameraBrand.FUJIFILM.matches("FUJIFILM-X-T2-1234"))
        assertFalse(CameraBrand.entries.any { it.matches("Coffee Shop WiFi") })
    }

    @Test fun realRawHeadersAndSplitWrites() {
        val headers = mapOf(
            "RW2" to byteArrayOf(73, 73, 85, 0, 24, 0, 0, 0),
            "ARW" to byteArrayOf(73, 73, 42, 0, 8, 0, 0, 0),
            "RAF" to "FUJIFILMCCD-RAW ".toByteArray() + ByteArray(92),
            "NEF" to byteArrayOf(77, 77, 0, 42, 0, 0, 0, 8)
        )
        for ((ext, header) in headers) {
            val file = CameraFile(ext, "SAMPLE.$ext", header.size.toLong())
            assertTrue(file.isPhoto && file.isRaw)
            val output = OriginalStream(ByteArrayOutputStream())
            header.forEach { output.write(it.toInt()) }
            output.verify(file)
            assertFailsWith<IOException> { output.verify(file.copy(name = "SAMPLE.JPG")) }
            val substituted = OriginalStream(ByteArrayOutputStream())
            substituted.write(byteArrayOf(-1, -40, -1) + ByteArray(header.size - 3))
            assertFailsWith<IOException> { substituted.verify(file) }
        }
    }

    @Test fun rawDocumentAndMediaStoreMimeRouting() {
        for (ext in listOf("nef", "nrw", "arw", "rw2", "raf", "dng")) {
            assertTrue(isCameraRaw("IMG." + ext.uppercase(), "application/octet-stream"))
            assertTrue(isCameraRaw("content", rawMimeTypes.getValue(ext)))
        }
        assertFalse(isCameraRaw("notes.bin", "application/octet-stream"))
        assertFalse(isCameraRaw("photo.ARW.jpg", "image/jpeg"))
        assertTrue(isCameraRaw("file", "image/x-fujifilm-raf"))
    }
}
