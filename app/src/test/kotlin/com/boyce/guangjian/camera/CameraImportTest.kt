package com.boyce.guangjian.camera

import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.*

class CameraImportTest {
    private fun file(id: String, name: String, folder: String = "CARD/DCIM") =
        CameraFile(id, name, folder = folder)

    @Test fun rawAndJpgOnDifferentPagesKeepOneSelectedItem() {
        val raw = file("r", "DSC_5555.NEF")
        val jpg = file("j", "dsc_5555.JPEG")
        val index = PhotoIndex()
        index.add(listOf(raw))
        val chosen = index.photos.single()
        index.add(listOf(jpg, raw, jpg))
        assertSame(chosen, index.photos.single())
        assertEquals(jpg, chosen.preview)
        assertEquals(raw, chosen.file(OriginalFormat.RAW))
        assertEquals(jpg, chosen.file(OriginalFormat.JPG))
    }

    @Test fun sameNameDifferentStorageAndSameFormatDoNotCollapse() {
        val index = PhotoIndex()
        index.add(listOf(file("1", "a.jpg"), file("2", "a.jpg"), file("3", "a.nef", "CARD2"),
            file("4", "a.NEF", "other"), file("5", "a.mov")))
        assertEquals(4, index.photos.size)
        assertTrue(index.photos.all { it.jpeg == null || it.raw == null })
    }

    @Test fun lunaKeepsDistinctFoldersAndPairsDng() {
        val index = PhotoIndex()
        index.add(listOf("/storage_internal/DCIM/a.jpg", "/storage_sd/DCIM/a.jpg", "/storage_sd/DCIM/a.dng")
            .map { CameraFile(it, it.substringAfterLast('/')) })
        assertEquals(2, index.photos.size)
        assertNull(index.photos.first().raw)
        assertEquals("dng", index.photos.last().raw?.extension)
    }

    @Test fun preferredFormatAlwaysHasAnExplicitFallback() {
        val index = PhotoIndex()
        index.add(listOf(file("1", "a.jpg"), file("2", "a.NEF"), file("3", "b.jpg"), file("4", "c.dng")))
        val raw = ImportPlan(index.photos, OriginalFormat.RAW)
        assertEquals(listOf("2", "3", "4"), raw.all.map { it.second.id })
        assertEquals(listOf("2", "4"), raw.exact.map { it.second.id })
        assertEquals("3", raw.alternate.single().second.id)
        val jpg = ImportPlan(index.photos, OriginalFormat.JPG)
        assertEquals(listOf("1", "3", "4"), jpg.all.map { it.second.id })
        assertEquals("4", jpg.alternate.single().second.id)
        assertEquals(OriginalFormat.RAW, jpg.fallback)
    }

    @Test fun changingInventoryDoesNotChangeConfirmedFiles() {
        val index = PhotoIndex()
        index.add(listOf(file("1", "a.jpg")))
        val plan = ImportPlan(index.photos, OriginalFormat.RAW)
        index.add(listOf(file("2", "a.dng")))
        assertEquals("1", plan.alternate.single().second.id)
        assertTrue(plan.exact.isEmpty())
    }

    @Test fun originalNamesAndBytesArePreserved() {
        val raw = file("1", "IMG_1234.NEF")
        assertEquals("IMG_1234.NEF", raw.safeName())
        val sink = ByteArrayOutputStream()
        val stream = OriginalStream(sink)
        val data = byteArrayOf(73,73,42,0,8,0,0,0)
        stream.write(data, 0, 2)
        stream.write(data, 2, 6)
        stream.verify(raw.copy(bytes = data.size.toLong()))
        assertContentEquals(data, sink.toByteArray())
        assertFailsWith<IOException> { stream.verify(raw.copy(bytes = 10)) }
        assertFailsWith<IOException> { stream.verify(file("2", "a.jpg")) }
    }

    @Test fun disallowUnsafeNamesAndMislabeledRaw() {
        for (bad in listOf("../foo.jpg", "foo/bar.dng", ".foo.NEF", "bad\n.jpg", "a.mov", "a.jpg.exe")) {
            assertFailsWith<IllegalArgumentException> { file("a", bad).safeName() }
        }
        val output = OriginalStream(ByteArrayOutputStream())
        output.write(byteArrayOf(-1,-40,-1,0,-1,-39))
        output.verify(file("a", "a.JPG"))
        assertFailsWith<IOException> { output.verify(file("a", "a.dng")) }
    }

    @Test fun locationPermissionNotRequestedForModernLunaDiscovery() {
        val modern = searchPermissions(CameraBrand.INSTA360, 35)
        assertFalse(modern.any { it.contains("LOCATION") })
        assertTrue(modern.any { it.endsWith("BLUETOOTH_SCAN") })
        assertTrue(searchPermissions(CameraBrand.INSTA360, 29).any { it.endsWith("FINE_LOCATION") })
        assertFalse(searchPermissions(CameraBrand.NIKON, 35).any { it.contains("BLUETOOTH") })
        assertTrue(CameraBrand.NIKON.matches("NIKON_Z6_1"))
        assertFalse(CameraBrand.NIKON.matches("other_NIKON"))
    }
}
