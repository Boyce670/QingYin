package com.boyce.guangjian.grading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class PhotoPreset(val name: String, val edits: Edits)

internal fun PhotoPreset.identifyLogo(matcher: BrandMatcher): PhotoPreset {
    val logo = edits.mark.logo ?: return this
    val brand = matcher.match(logo) ?: return this
    return copy(edits = edits.copy(mark = edits.mark.copy(brand = brand)))
}

internal class PresetStore(context: Context) {
    private val resolver = context.contentResolver
    private val matcher = BrandMatcher(context.assets)

    private val files = PhotoPresetFiles(File(context.filesDir, "photo-presets"))

    fun names(): List<String> = files.names()
    fun load(name: String): PhotoPreset = files.load(name).identifyLogo(matcher)
    fun save(preset: PhotoPreset) = files.save(preset)
    fun delete(name: String) = files.delete(name)

    fun importPackage(uri: Uri): PhotoPreset =
        checkNotNull(resolver.openInputStream(uri)).use { PhotoPresetArchive.read(it) }.identifyLogo(matcher)

    fun exportPackage(name: String, uri: Uri) {
        val bytes = files.export(name)
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }
}

private fun presetName(value: String): String = value.trim().also {
    require(it.length in 1..40 && it.none(Char::isISOControl) && Charsets.UTF_8.newEncoder().canEncode(it))
}

// Reversible file names keep listing independent of the number and size of embedded logos.
internal class PhotoPresetFiles(private val directory: File, private val markOnly: Boolean = false) {
    private fun file(name: String): File {
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(presetName(name).toByteArray())
        return File(directory, "$key.zip")
    }

    fun names(): List<String> {
        if (!directory.exists()) return emptyList()
        return checkNotNull(directory.listFiles()).filter { it.isFile && it.extension == "zip" }.map {
            val name = Base64.getUrlDecoder().decode(it.nameWithoutExtension).decodeToString(throwOnInvalidSequence = true)
            require(file(name) == it)
            name
        }.sorted()
    }

    fun load(name: String): PhotoPreset = file(name).inputStream().use { PhotoPresetArchive.read(it, markOnly) }.also {
        require(it.name == presetName(name))
    }

    fun save(preset: PhotoPreset) {
        val target = file(preset.name)
        val bytes = PhotoPresetArchive.encode(preset, markOnly)
        check(directory.mkdirs() || directory.isDirectory)
        val pending = File.createTempFile("preset-", ".tmp", directory)
        try {
            pending.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }

    fun delete(name: String) = Files.delete(file(name).toPath())

    // Re-encode only the supported fields, even if the stored file has been modified.
    fun export(name: String): ByteArray {
        val preset = load(name)
        return try {
            PhotoPresetArchive.encode(preset, markOnly)
        } finally {
            preset.edits.mark.logo?.recycle()
        }
    }
}

private const val MAX_JSON = 16 * 1024
private const val MAX_PNG = 6 * 1024 * 1024
private const val MAX_EDGE = 1200 // Same limit as the editor's logo picker.

private const val MAX_ARCHIVE = 7 * 1024 * 1024
private const val MANIFEST = "preset.json"
private const val LOGO = "logo.png"

// An automatic logo belongs to the photo being rendered, never to a saved watermark.
private val Signature.savedLogo: Bitmap? get() = if (autoBrand) null else logo

internal object PhotoPresetArchive {
    fun encode(preset: PhotoPreset, markOnly: Boolean = false): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun add(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            add(MANIFEST, PhotoPresetJson.encode(preset, markOnly))
            preset.edits.mark.savedLogo?.let { add(LOGO, PhotoPresetJson.encodeLogo(it)) }
        }
        check(output.size() <= MAX_ARCHIVE)
        return output.toByteArray()
    }

    // Never extract a path or trust an entry's declared size.
    private fun InputStream.readLimited(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count == -1) return output.toByteArray()
            require(count > 0 && output.size() + count <= limit)
            output.write(buffer, 0, count)
        }
    }

    fun read(input: InputStream, markOnly: Boolean = false): PhotoPreset {
        val bytes = input.readLimited(MAX_ARCHIVE)
        // ZipInputStream accepts truncated archives. Require a complete, single-disk
        // end record without a comment, as written by encode().
        val end = bytes.size - 22
        require(end >= 0)
        val records = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(records.getInt(end) == 0x06054b50 && records.getInt(end + 4) == 0)
        val count = records.getShort(end + 10).toInt()
        require(count in 1..2 && records.getShort(end + 8).toInt() == count)
        val offset = records.getInt(end + 16)
        require(offset in 1..(end - 46 * count) && records.getInt(offset) == 0x02014b50)
        require(records.getInt(end + 12) == end - offset && records.getShort(end + 20).toInt() == 0)
        var manifest: ByteArray? = null
        var logo: ByteArray? = null
        ZipInputStream(bytes.inputStream()).use { zip ->
            repeat(count) {
                when (requireNotNull(zip.nextEntry).name) {
                    MANIFEST -> {
                        require(manifest == null)
                        manifest = zip.readLimited(MAX_JSON)
                    }
                    LOGO -> {
                        require(logo == null)
                        logo = zip.readLimited(MAX_PNG)
                    }
                    else -> throw IllegalArgumentException("Unexpected preset entry")
                }
            }
            require(zip.nextEntry == null)
        }
        return PhotoPresetJson.decode(requireNotNull(manifest), logo, markOnly)
    }
}

internal object PhotoPresetJson {
    private fun validate(edits: Edits, markOnly: Boolean) {
        if (!markOnly) with(edits.grade) {
            require(strength in 0f..1f && exposure in -2f..2f)
            require(listOf(warmth, contrast, saturation, highlights, shadows).all { it in -1f..1f })
        }
        require(edits.frame.border in 2..16)
        with(edits.mark) {
            require(caption.length <= 60 && Charsets.UTF_8.newEncoder().canEncode(caption))
            require(textSize in 50..200 && logoSize in 50..200 && outlinePercent in 1..12)
        }
    }

    fun encode(preset: PhotoPreset, markOnly: Boolean = false): ByteArray {
        val name = presetName(preset.name)
        validate(preset.edits, markOnly)
        val (grade, frame, mark) = preset.edits
        val fields = JSONObject()
        mark.fields.forEach { (field, enabled) -> fields.put(field.name, enabled) }
        val root = JSONObject().put("version", 2).put("name", name)
        if (!markOnly) {
            root.put("grade", JSONObject()
                .put("stock", grade.stock?.name ?: JSONObject.NULL)
                .put("strength", grade.strength).put("exposure", grade.exposure)
                .put("warmth", grade.warmth).put("contrast", grade.contrast)
                .put("saturation", grade.saturation).put("highlights", grade.highlights)
                .put("shadows", grade.shadows))
        }
        root.put("frame", JSONObject().put("mat", frame.mat.name)
            .put("border", frame.border).put("color", frame.color))
            .put("mark", JSONObject()
                .put("caption", mark.caption).put("lettering", mark.lettering.name)
                .put("textSize", mark.textSize).put("ink", mark.ink ?: JSONObject.NULL)
                .put("outlined", mark.outlined).put("outlineInk", mark.outlineInk ?: JSONObject.NULL)
                .put("outlinePercent", mark.outlinePercent).put("logoSize", mark.logoSize)
                .put("tintLogo", mark.tintLogo).put("placement", mark.placement.name)
                .put("fields", fields).put("logoFile", if (mark.savedLogo != null) LOGO else JSONObject.NULL)
                .apply {
                    // Keep the original v2 schema when all extensions are at their defaults.
                    mark.style?.let { put("style", it.name) }
                    if (mark.autoBrand) put("autoBrand", true)
                    if (mark.tone != MarkTone.AUTO) put("tone", mark.tone.name)
                    mark.density?.let { put("density", it.name) }
                })
        return root.toString().toByteArray().also { require(it.size <= MAX_JSON) }
    }

    fun decode(bytes: ByteArray, logo: ByteArray? = null, markOnly: Boolean = false): PhotoPreset {
        require(bytes.size <= MAX_JSON)
        val root = PresetReader(bytes.decodeToString(throwOnInvalidSequence = true)).read()
        require(root.int("version") == 2)
        val name = presetName(root.string("name"))
        val grade = if (markOnly) Grade() else decodeGrade(root.obj("grade"))
        val f = root.obj("frame")
        val m = root.obj("mark")
        root.finish()
        val frame = Frame(Mat.valueOf(f.string("mat")), f.int("border"), f.int("color"))
        f.finish()
        val fields = m.obj("fields")
        val mark = Signature(
            caption = m.string("caption"), lettering = Lettering.valueOf(m.string("lettering")),
            textSize = m.int("textSize"), ink = m.optionalInt("ink"), outlined = m.bool("outlined"),
            outlineInk = m.optionalInt("outlineInk"), outlinePercent = m.int("outlinePercent"),
            logoSize = m.int("logoSize"), tintLogo = m.bool("tintLogo"),
            placement = Placement.valueOf(m.string("placement")),
            fields = fields.values.keys.toList().associate { StampField.valueOf(it) to fields.bool(it) },
            style = if ("style" in m.values) m.optionalString("style")?.let { MarkStyle.valueOf(it) } else null,
            autoBrand = "autoBrand" in m.values && m.bool("autoBrand"),
            tone = if ("tone" in m.values) MarkTone.valueOf(m.string("tone")) else MarkTone.AUTO,
            density = if ("density" in m.values) m.optionalString("density")?.let { MarkDensity.valueOf(it) } else null,
        )
        require(!mark.autoBrand || logo == null)
        require(m.optionalString("logoFile") == if (logo == null) null else LOGO)
        m.finish()
        val edits = Edits(grade, frame, mark)
        validate(edits, markOnly)
        return PhotoPreset(name, if (logo == null) edits else edits.copy(mark = mark.copy(logo = decodeLogo(logo))))
    }

    private fun decodeGrade(g: PresetObject) = Grade(
        stock = g.optionalString("stock")?.let { Stock.valueOf(it) },
        strength = g.float("strength"), exposure = g.float("exposure"), warmth = g.float("warmth"),
        contrast = g.float("contrast"), saturation = g.float("saturation"),
        highlights = g.float("highlights"), shadows = g.float("shadows"),
    ).also { g.finish() }

    fun encodeLogo(bitmap: Bitmap): ByteArray {
        require(!bitmap.isRecycled && bitmap.width in 1..MAX_EDGE && bitmap.height in 1..MAX_EDGE)
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        return cleanPng(output.toByteArray())
    }

    private fun decodeLogo(bytes: ByteArray): Bitmap {
        val png = cleanPng(bytes)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(png))) { decoder, info, _ ->
            require(info.size.width in 1..MAX_EDGE && info.size.height in 1..MAX_EDGE)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.also { it.density = Bitmap.DENSITY_NONE }
    }

    // Check IHDR before Android allocates pixels. Keep only pixel data, palette and transparency.
    // This also strips EXIF, text, embedded color profiles and other compressed metadata.
    internal fun cleanPng(bytes: ByteArray): ByteArray {
        require(bytes.size in 45..MAX_PNG)
        val input = ByteBuffer.wrap(bytes)
        require(input.long == 0x89504E470D0A1A0AuL.toLong())
        val output = ByteArrayOutputStream(bytes.size)
        output.write(bytes, 0, 8)
        val crc = CRC32()
        var hasData = false
        var chunks = 0
        while (input.remaining() >= 12) {
            val start = input.position()
            val size = input.int
            require(size in 0..(input.remaining() - 8) && ++chunks <= 4096)
            val type = input.int
            crc.reset()
            crc.update(bytes, start + 4, size + 4)
            require(input.getInt(start + 8 + size) == crc.value.toInt())
            require(chunks != 1 || type == 0x49484452)
            input.position(start + size + 12)
            when (type) {
                0x49484452 -> { // IHDR
                    require(chunks == 1 && size == 13)
                    require(input.getInt(start + 8) in 1..MAX_EDGE && input.getInt(start + 12) in 1..MAX_EDGE)
                }
                0x504C5445, 0x74524E53 -> require(!hasData && size <= 768) // PLTE, tRNS
                0x49444154 -> hasData = true // IDAT
                0x49454E44 -> { // IEND
                    require(hasData && size == 0 && !input.hasRemaining())
                    output.write(bytes, start, 12)
                    return output.toByteArray()
                }
                else -> {
                    require((type and 0x20000000) != 0) // Unknown critical chunk.
                    continue
                }
            }
            output.write(bytes, start, size + 12)
        }
        throw IllegalArgumentException("Incomplete PNG")
    }
}

// Android's JSONObject parser accepts comments, duplicate keys and non-JSON literals.
// The preset schema only needs objects and scalars. Bound nesting and tokens before allocation.
private class PresetObject {
    val values = mutableMapOf<String, Any?>()

    private fun take(key: String): Any? {
        require(values.containsKey(key))
        return values.remove(key)
    }

    fun obj(key: String) = take(key) as PresetObject
    fun bool(key: String) = take(key) as Boolean
    fun optionalString(key: String) = take(key) as String?
    fun string(key: String) = requireNotNull(optionalString(key))
    fun optionalInt(key: String) = (take(key) as JsonNumber?)?.token?.toInt()
    fun int(key: String) = requireNotNull(optionalInt(key))
    fun float(key: String) = (take(key) as JsonNumber).token.toFloat()
    fun finish() = require(values.isEmpty())
}

private class JsonNumber(val token: String)

private class PresetReader(private val text: String) {
    private var index = 0
    private var members = 0
    private val number = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    fun read(): PresetObject = obj(1).also {
        whitespace()
        require(index == text.length)
    }

    private fun whitespace() {
        while (index < text.length && text[index] in " \t\r\n") index++
    }

    private fun accept(c: Char): Boolean {
        whitespace()
        if (text.getOrNull(index) != c) return false
        index++
        return true
    }

    private fun obj(depth: Int): PresetObject {
        require(depth <= 3 && accept('{'))
        val result = PresetObject()
        if (accept('}')) return result
        do {
            require(++members <= 48)
            val key = string(32)
            require(key !in result.values && accept(':'))
            whitespace()
            result.values[key] = when (text.getOrNull(index)) {
                '{' -> obj(depth + 1)
                '"' -> string(128)
                else -> scalar()
            }
        } while (accept(','))
        require(accept('}'))
        return result
    }

    private fun scalar(): Any? {
        val start = index
        while (index < text.length && text[index] !in " \t\r\n,}") {
            require(index - start < 48)
            index++
        }
        return when (val token = text.substring(start, index)) {
            "null" -> null
            "true" -> true
            "false" -> false
            else -> {
                require(number.matches(token))
                JsonNumber(token)
            }
        }
    }

    private fun string(limit: Int): String {
        require(accept('"'))
        val out = StringBuilder()
        while (index < text.length) {
            val c = text[index++]
            if (c == '"') return out.toString()
            require(c >= ' ' && out.length < limit)
            if (c != '\\') {
                out.append(c)
                continue
            }
            when (val escaped = text[index++]) {
                '"', '\\', '/' -> out.append(escaped)
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    var code = 0
                    repeat(4) {
                        val digit = text[index++]
                        require(digit in "0123456789abcdefABCDEF")
                        code = code * 16 + digit.digitToInt(16)
                    }
                    out.append(code.toChar())
                }
                else -> throw IllegalArgumentException("Invalid JSON escape")
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }
}
