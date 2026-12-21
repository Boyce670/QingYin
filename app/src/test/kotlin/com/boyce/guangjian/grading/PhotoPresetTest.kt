package com.boyce.guangjian.grading

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoPresetTest {
    private val preset = PhotoPreset("冬日晴空", Edits(
        grade = Grade(Stock.PORTRA, .75f, -2f, .25f, -.35f, .8f, -1f, 1f),
        frame = Frame(Mat.CALENDAR, 16, 0xff123456.toInt()),
        mark = Signature(
            caption = "雪山 / \"雪\" \\ 🌅", lettering = Lettering.KAI, textSize = 200,
            ink = 0, outlined = true, outlineInk = -1, outlinePercent = 12,
            logoSize = 50, tintLogo = true, placement = Placement.RIGHT,
            fields = StampField.entries.associateWith { it.ordinal % 2 == 0 },
        ),
    ))

    private fun json(value: PhotoPreset = preset) = PhotoPresetJson.encode(value).decodeToString()
    private fun parse(text: String) = PhotoPresetJson.decode(text.toByteArray())
    private fun readArchive(bytes: ByteArray) = PhotoPresetArchive.read(bytes.inputStream())

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun manifestWithLogo(file: String = "logo.png"): ByteArray {
        val root = JSONObject(json())
        root.getJSONObject("mark").put("logoFile", file)
        return root.toString().toByteArray()
    }

    @Test fun completeAndDefaultEditsRoundTrip() {
        val defaults = PhotoPreset("默认", Edits())
        val sparse = PhotoPreset("隐藏日期", Edits(mark = Signature(fields = mapOf(StampField.DATE to false))))
        for (value in listOf(defaults, sparse, preset)) {
            assertEquals(value, PhotoPresetJson.decode(PhotoPresetJson.encode(value)))
            assertEquals(value, readArchive(PhotoPresetArchive.encode(value)))
        }
        assertEquals(preset, parse(json(preset.copy(name = "  冬日晴空  "))))
        assertEquals(preset, parse(JSONObject(json()).put("name", "  冬日晴空  ").toString()))
    }

    @Test fun readsOriginalV2ArchiveWithoutWatermarkExtensions() {
        val legacy = """
            {"version":2,"name":"旧版",
             "grade":{"stock":null,"strength":0.65,"exposure":0,"warmth":0,"contrast":0,
                      "saturation":0,"highlights":0,"shadows":0},
             "frame":{"mat":"WHITE","border":8,"color":-1},
             "mark":{"caption":"旧水印","lettering":"SANS","textSize":100,"ink":null,
                     "outlined":false,"outlineInk":null,"outlinePercent":4,"logoSize":100,
                     "tintLogo":false,"placement":"AUTO","fields":{"DATE":true},"logoFile":null}}
        """.trimIndent()
        val expected = PhotoPreset("旧版", Edits(frame = Frame(Mat.WHITE, 8, -1),
            mark = Signature(caption = "旧水印", fields = mapOf(StampField.DATE to true))))
        assertEquals(expected, readArchive(zip("preset.json" to legacy.toByteArray())))
    }

    @Test fun extendedWatermarkOptionsRoundTripInV2() {
        for (style in MarkStyle.entries) {
            for (tone in MarkTone.entries) {
                val mark = preset.edits.mark.copy(style = style, tone = tone, autoBrand = true,
                    density = MarkDensity.entries[style.ordinal % MarkDensity.entries.size])
                val value = preset.copy(edits = preset.edits.copy(mark = mark))
                assertEquals(2, JSONObject(json(value)).getInt("version"))
                assertEquals(value, readArchive(PhotoPresetArchive.encode(value)))
            }
        }
    }

    @Test fun automaticBrandIsResolvedAgainForEachPhoto() {
        val mark = Signature(style = MarkStyle.MIST, autoBrand = true, brand = Brand("camera", "Camera"))
        val value = PhotoPreset("Auto", Edits(mark = mark))
        val bytes = PhotoPresetArchive.encode(value)
        ZipInputStream(bytes.inputStream()).use { zip ->
            assertEquals("preset.json", zip.nextEntry.name)
            val saved = JSONObject(zip.readBytes().decodeToString()).getJSONObject("mark")
            assertTrue(saved.getBoolean("autoBrand"))
            assertFalse(saved.has("brand"))
            assertTrue(saved.isNull("logoFile"))
            assertNull(zip.nextEntry)
        }
        assertEquals(mark.copy(brand = null, logo = null), readArchive(bytes).edits.mark)
        val invalid = JSONObject(json(value))
        invalid.getJSONObject("mark").put("logoFile", "logo.png")
        assertFailsWith<IllegalArgumentException> { PhotoPresetJson.decode(invalid.toString().toByteArray(), png()) }
    }

    @Test fun savedMarksExcludeGradesAndLocationValuesAndStaySeparateFromPresets() {
        val root = Files.createTempDirectory("marks").toFile()
        try {
            val presets = PhotoPresetFiles(root.resolve("photo-presets"))
            presets.save(preset)
            val files = savedMarkFiles(root)
            assertTrue(files.names().isEmpty())
            val mark = preset.edits.mark.copy(style = MarkStyle.RECORD, tone = MarkTone.DARK,
                density = MarkDensity.FULL, autoBrand = true, fields = mapOf(StampField.LOCATION to true))
            val edits = preset.edits.copy(mark = mark)
            files.save(PhotoPreset("  ${preset.name} ", edits))
            val bytes = root.resolve("saved-marks").listFiles()!!.single().readBytes()
            ZipInputStream(bytes.inputStream()).use { zip ->
                assertEquals("preset.json", zip.nextEntry.name)
                val manifest = JSONObject(zip.readBytes().decodeToString())
                assertEquals(setOf("version", "name", "frame", "mark"), manifest.keys().asSequence().toSet())
                val options = manifest.getJSONObject("mark").getJSONObject("fields")
                assertEquals(setOf("LOCATION"), options.keys().asSequence().toSet())
                assertEquals(true, options.get("LOCATION"))
                assertNull(zip.nextEntry)
            }
            assertFailsWith<Exception> { readArchive(bytes) }
            val saved = savedMarkFiles(root).load(preset.name).edits
            assertEquals(Edits(frame = edits.frame, mark = mark), saved)
            val current = Edits(grade = Grade(Stock.GOLD, exposure = 1f), frame = Frame(Mat.BLACK))
            assertEquals(current.copy(mark = mark), current.withSavedMark(saved, pairFrame = false))
            assertEquals(current.copy(mark = mark, frame = edits.frame), current.withSavedMark(saved, pairFrame = true))
            files.save(PhotoPreset(preset.name, current))
            assertEquals(listOf(preset.name), files.names())
            assertFailsWith<Exception> { files.save(PhotoPreset(preset.name, Edits(frame = Frame(border = 99)))) }
            assertEquals(current.copy(grade = Grade()), files.load(preset.name).edits)
            files.delete(preset.name)
            assertTrue(files.names().isEmpty())
            assertEquals(preset, presets.load(preset.name))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun corruptWatermarkCanBeDeletedWithoutLoadingItOrAffectingOtherMarks() {
        val root = Files.createTempDirectory("marks").toFile()
        try {
            val files = savedMarkFiles(root)
            files.save(preset)
            val damaged = root.resolve("saved-marks").listFiles()!!.single()
            damaged.writeBytes(byteArrayOf(1, 2, 3))
            files.save(preset.copy(name = "OK"))
            assertEquals(listOf("OK", preset.name), files.names())
            assertFailsWith<Exception> { files.load(preset.name) }
            files.delete(preset.name)
            assertEquals(listOf("OK"), files.names())
            assertEquals(preset.edits.mark, files.load("OK").edits.mark)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun onlyOptionsAreWrittenForPhotoInformation() {
        val root = JSONObject(json())
        assertEquals(2, root.getInt("version"))
        assertEquals(setOf("version", "name", "grade", "frame", "mark"), root.keys().asSequence().toSet())
        val mark = root.getJSONObject("mark")
        assertEquals(setOf("caption", "lettering", "textSize", "ink", "outlined", "outlineInk",
            "outlinePercent", "logoSize", "tintLogo", "placement", "fields", "logoFile"),
            mark.keys().asSequence().toSet())
        assertTrue(mark.isNull("logoFile"))
        val fields = mark.getJSONObject("fields")
        assertEquals(StampField.entries.size, fields.length())
        for (field in StampField.entries) assertEquals(preset.edits.mark.fields[field], fields.get(field.name))
    }

    @Test fun rejectsInvalidSchemaAndOutOfRangeValues() {
        fun reject(change: (JSONObject) -> Unit) {
            val root = JSONObject(json())
            change(root)
            assertFailsWith<Exception> { parse(root.toString()) }
        }
        reject { it.put("version", 1) }
        reject { it.put("version", 3) }
        reject { it.put("version", "2") }
        reject { it.put("name", "   ") }
        reject { it.put("name", "长".repeat(41)) }
        reject { it.put("uri", "content://photos/1") }
        reject { it.getJSONObject("grade").put("stock", "UNKNOWN") }
        reject { it.getJSONObject("grade").put("strength", 1.1) }
        reject { it.getJSONObject("grade").remove("shadows") }
        reject { it.getJSONObject("frame").put("color", 1L shl 40) }
        reject { it.getJSONObject("frame").put("border", 1) }
        reject { it.getJSONObject("mark").put("caption", "字".repeat(61)) }
        reject { it.getJSONObject("mark").put("outlinePercent", 13) }
        reject { it.getJSONObject("mark").put("logoSize", 201) }
        reject { it.getJSONObject("mark").remove("logoFile") }
        reject { it.getJSONObject("mark").put("logoFile", true) }
        reject { it.getJSONObject("mark").put("logoPng", "YWJj") }
        reject { it.getJSONObject("mark").put("style", "UNKNOWN") }
        reject { it.getJSONObject("mark").put("autoBrand", "true") }
        reject { it.getJSONObject("mark").put("tone", JSONObject.NULL) }
        reject { it.getJSONObject("mark").put("density", 1) }
        reject { it.getJSONObject("mark").getJSONObject("fields").put("LOCATION", "Shanghai") }
        reject { it.getJSONObject("mark").getJSONObject("fields").put("GPS", true) }
        assertFailsWith<Exception> { json(PhotoPreset("a", Edits(Grade(exposure = Float.NaN)))) }
    }

    @Test fun refusesMalformedOrUnboundedInput() {
        val text = json()
        for (bad in listOf(text + "{}", "/* comment */$text", text.dropLast(1), text.dropLast(1) + ",}",
            "{\"version\":2," + text.drop(1), text.replace("\"version\"", "'version'"),
            text.replace("冬日晴空", "\\q"), text.replace("冬日晴空", "\\ud800"),
            text.replace("0.75", "1e999"), "{\"a\":".repeat(10000))) {
            assertFailsWith<Exception> { parse(bad) }
        }
        assertFailsWith<Exception> { PhotoPresetJson.decode(byteArrayOf(0xc0.toByte(), 0x80.toByte())) }
    }

    @Test fun archiveWithoutLogoContainsOnlyTheVersionTwoManifest() {
        ZipInputStream(PhotoPresetArchive.encode(preset).inputStream()).use { zip ->
            assertEquals("preset.json", requireNotNull(zip.nextEntry).name)
            assertEquals(preset, PhotoPresetJson.decode(zip.readBytes()))
            assertNull(zip.nextEntry)
        }
        assertEquals(preset, readArchive(zip("preset.json" to PhotoPresetJson.encode(preset))))
    }

    @Test fun logoDeclarationMustMatchThePayloadBeforeBitmapDecoding() {
        val plain = PhotoPresetJson.encode(preset)
        val declared = manifestWithLogo()
        val logo = png()
        assertFailsWith<IllegalArgumentException> { PhotoPresetJson.decode(plain, logo) }
        assertFailsWith<IllegalArgumentException> { PhotoPresetJson.decode(declared) }
        for (file in listOf("", "other.png", "LOGO.PNG", "../logo.png", "/logo.png")) {
            assertFailsWith<IllegalArgumentException>(file) { PhotoPresetJson.decode(manifestWithLogo(file), logo) }
        }
        for (bytes in listOf(
            zip("preset.json" to plain, "logo.png" to logo),
            zip("logo.png" to logo, "preset.json" to plain),
            zip("preset.json" to declared),
            zip("preset.json" to declared, "logo.png" to byteArrayOf(1, 2, 3))
        )) {
            assertFailsWith<IllegalArgumentException> { readArchive(bytes) }
        }
    }

    @Test fun rejectsIncompleteArchivesAndUnexpectedEntryNames() {
        val entry = "preset.json" to PhotoPresetJson.encode(preset)
        val complete = zip(entry)
        for (bad in listOf(byteArrayOf(), entry.second, zip(), zip("logo.png" to png()),
            zip("preset.json" to byteArrayOf()), complete.copyOf(complete.size / 2),
            complete.copyOf(complete.size - 1))) {
            assertFailsWith<Exception> { readArchive(bad) }
        }
        for (name in listOf("extra.txt", "dir/", "dir/preset.json", "../preset.json",
            "/preset.json", "..\\logo.png", "./logo.png", "PRESET.JSON")) {
            val bytes = zip(entry, name to entry.second)
            assertFailsWith<Exception>(name) { readArchive(bytes) }
        }
    }

    @Test fun duplicateManifestsAreRejectedEvenWhenIdentical() {
        val manifest = PhotoPresetJson.encode(preset)
        // ZipOutputStream rejects duplicates. Rename the second entry in both ZIP headers.
        val bytes = zip("preset.json" to manifest, "preset.jsoX" to manifest)
        val alias = "preset.jsoX".toByteArray()
        val offsets = (0..bytes.size - alias.size).filter { start ->
            alias.indices.all { bytes[start + it] == alias[it] }
        }
        assertEquals(2, offsets.size)
        for (start in offsets) bytes[start + alias.lastIndex] = 'n'.code.toByte()
        assertFailsWith<Exception> { readArchive(bytes) }
    }

    @Test fun enforcesByteLimitsForManifestLogoAndWholeArchive() {
        val manifest = PhotoPresetJson.encode(preset)
        val atLimit = manifest + ByteArray(16 * 1024 - manifest.size) { 32 }
        assertEquals(preset, PhotoPresetJson.decode(atLimit))
        val tooLarge = atLimit + 32.toByte()
        assertFailsWith<Exception> { PhotoPresetJson.decode(tooLarge) }
        assertFailsWith<Exception> { readArchive(zip("preset.json" to tooLarge)) }

        // Use a valid, highly compressible PNG so the expanded size is the only violation.
        val logo = png(metadataSize = 6 * 1024 * 1024 - png().size - 12)
        assertEquals(6 * 1024 * 1024, logo.size)
        assertContentEquals(png(), PhotoPresetJson.cleanPng(logo))
        val oversized = png(metadataSize = 6 * 1024 * 1024 + 1 - png().size - 12)
        assertFailsWith<IllegalArgumentException> { PhotoPresetJson.cleanPng(oversized) }
        val compressed = zip("preset.json" to manifestWithLogo(), "logo.png" to oversized)
        assertFailsWith<IllegalArgumentException> { readArchive(compressed) }

        // A malformed end record alone must not make an unbounded reader pass this test.
        val oversizedInput = object : java.io.ByteArrayInputStream(ByteArray(7 * 1024 * 1024 + 1)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                assertTrue(available() > 0, "Reader continued past the archive limit")
                return super.read(buffer, offset, length)
            }
        }
        assertFailsWith<IllegalArgumentException> { PhotoPresetArchive.read(oversizedInput) }
    }

    @Test fun builtInPresetsRoundTripWithEditableCaptionsAndSelectedExifFields() {
        assertTrue(builtInPresets.isNotEmpty())
        for ((index, builtIn) in builtInPresets.withIndex()) {
            val value = PhotoPreset("内置方案 $index", builtIn.edits)
            val (_, frame, mark) = value.edits
            assertTrue(mark.caption.isNotBlank(), value.name)
            assertTrue(frame.mat != Mat.NONE, value.name)
            assertTrue(mark.fields.any { (field, on) -> on && field != StampField.LOCATION }, value.name)
            assertFalse(mark.requested(StampField.LOCATION, frame.mat), value.name)
            assertNull(mark.logo)
            assertEquals(value, PhotoPresetJson.decode(PhotoPresetJson.encode(value)))
            assertEquals(value, readArchive(PhotoPresetArchive.encode(value)))
            val edited = value.copy(edits = value.edits.copy(mark = mark.copy(caption = "我的照片 $index")))
            assertEquals(edited, readArchive(PhotoPresetArchive.encode(edited)))
            assertEquals(mark.caption, builtIn.edits.mark.caption)
        }
    }

    @Test fun persistenceIsIndependentOfParsingAndPreservesPreviousSaveOnFailure() {
        val dir = Files.createTempDirectory("presets").toFile()
        try {
            val files = PhotoPresetFiles(dir)
            val imported = readArchive(PhotoPresetArchive.encode(preset))
            assertTrue(files.names().isEmpty())
            files.save(imported)
            assertEquals("zip", dir.listFiles()!!.single().extension)
            assertEquals(preset, PhotoPresetFiles(dir).load(" 冬日晴空 "))
            val replacement = preset.copy(edits = Edits())
            files.save(replacement.copy(name = " 冬日晴空 "))
            assertEquals(listOf(preset.name), files.names())
            assertFailsWith<Exception> { files.save(preset.copy(edits = Edits(frame = Frame(border = 99)))) }
            assertEquals(replacement, readArchive(files.export(preset.name)))
            files.save(PhotoPreset("../测试", Edits()))
            assertEquals(2, dir.listFiles()!!.size)
            assertEquals("../测试", files.load("../测试").name)
            files.delete(preset.name)
            assertFailsWith<Exception> { files.load(preset.name) }
            assertEquals(listOf("../测试"), files.names())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun ignoresLegacyJsonAndLeavesItIntactEvenWhenNamesMatch() {
        val dir = Files.createTempDirectory("legacy-presets").toFile()
        try {
            val key = Base64.getUrlEncoder().withoutPadding().encodeToString(preset.name.toByteArray())
            val legacy = dir.resolve("$key.json")
            val root = JSONObject(json()).put("version", 1)
            root.getJSONObject("mark").apply {
                remove("logoFile")
                put("logoPng", JSONObject.NULL)
            }
            val contents = root.toString().toByteArray()
            legacy.writeBytes(contents)
            val files = PhotoPresetFiles(dir)
            assertTrue(files.names().isEmpty())
            assertFailsWith<Exception> { files.load(preset.name) }
            files.save(preset)
            assertEquals(listOf(preset.name), files.names())
            assertEquals(preset, files.load(preset.name))
            files.delete(preset.name)
            assertTrue(files.names().isEmpty())
            assertContentEquals(contents, legacy.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun checksPngBeforeBitmapAllocationAndStripsMetadata() {
        val clean = png()
        assertContentEquals(clean, PhotoPresetJson.cleanPng(png(metadataSize = 7)))
        for (bad in listOf(png(1201), png(Int.MAX_VALUE), png(0), clean.copyOf(clean.size - 1),
            clean + byteArrayOf(0), clean.clone().also { it[20] = 5 })) {
            assertFailsWith<IllegalArgumentException> { PhotoPresetJson.cleanPng(bad) }
        }
    }

    private fun png(width: Int = 1, metadataSize: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        fun chunk(type: String, bytes: ByteArray) {
            val payload = type.toByteArray() + bytes
            data.writeInt(bytes.size)
            data.write(payload)
            data.writeInt(CRC32().apply { update(payload) }.value.toInt())
        }
        data.writeLong(0x89504E470D0A1A0AuL.toLong())
        val header = java.nio.ByteBuffer.allocate(13).putInt(width).putInt(1)
            .put(byteArrayOf(8, 6, 0, 0, 0)).array()
        chunk("IHDR", header)
        if (metadataSize > 0) chunk("eXIf", ByteArray(metadataSize))
        val pixels = ByteArrayOutputStream()
        DeflaterOutputStream(pixels).use { it.write(ByteArray(5)) }
        chunk("IDAT", pixels.toByteArray())
        chunk("IEND", byteArrayOf())
        return out.toByteArray()
    }
}
