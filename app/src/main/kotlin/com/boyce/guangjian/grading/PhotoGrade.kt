package com.boyce.guangjian.grading

import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class Stock(val label: String, val asset: String, val paper: String) {
    PORTRA("Portra 400", "kodak_portra_400", "kodak_portra_endura"),
    GOLD("Gold 200", "kodak_gold_200", "kodak_ektacolor_edge"),
    FUJI("Pro 400H", "fujifilm_pro_400h", "fujifilm_crystal_archive_typeii"),
    EKTAR("Ektar 100", "kodak_ektar_100", "kodak_ultra_endura"),
    VISION("Vision3 250D", "kodak_vision3_250d", "kodak_2383"),
    C200("Fuji C200", "fujifilm_c200", "fujifilm_crystal_archive_typeii"),
    PORTRA800("Portra 800", "kodak_portra_800", "kodak_portra_endura"),
    TUNGSTEN("Vision3 500T", "kodak_vision3_500t", "kodak_2383"),
    TRIX("Tri-X 400", "kodak_tri_x_400", "ilford_multigrade_iv_rc"),
    HP5("HP5 Plus", "ilford_hp5_plus_400", "ilford_multigrade_iv_rc"),
}

internal data class Grade(
    val stock: Stock? = null,
    val strength: Float = 0.65f,
    val exposure: Float = 0f,
    val warmth: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
)

internal fun interface FilmPass {
    fun process(pixels: IntArray, width: Int, height: Int)
}

internal class PhotoGrade(val grade: Grade, val films: SpectralLooks? = null) {
    val stock = grade.stock?.takeIf { grade.strength > 0f }

    private val gain = 2.0.pow(grade.exposure.toDouble())
    private val red = curve(gain * 2.0.pow(grade.warmth * 0.45))
    private val green = curve(gain)
    private val blue = curve(gain * 2.0.pow(-grade.warmth * 0.45))

    // Decode sRGB before applying exposure or temperature.
    private fun curve(multiplier: Double) = IntArray(256) {
        val x = it / 255.0
        val linear = (if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)) * multiplier
        val encoded = if (linear <= 0.0031308) 12.92 * linear else 1.055 * linear.pow(1 / 2.4) - 0.055
        (encoded * 255).roundToInt().coerceIn(0, 255)
    }

    // Broad, overlapping luminance masks with fixed black and white points.
    // Each extreme setting is still monotone on a grey ramp.
    private val tone = FloatArray(256) {
        val x = it / 255f
        val dark = (1f - x) * (1f - x)
        val light = x * x
        255f * x * (1f - x) * (grade.shadows * dark + grade.highlights * light)
    }

    fun apply(pixels: IntArray, width: Int = pixels.size, height: Int = 1,
              pass: FilmPass? = null, mappedPixels: IntArray? = null) {
        val count = width * height
        require((stock == null) == (pass == null))
        if (pass != null) {
            val buffer = requireNotNull(mappedPixels)
            for (i in 0 until count) {
                val p = pixels[i]
                buffer[i] = (red[p ushr 16 and 255] shl 16) or
                    (green[p ushr 8 and 255] shl 8) or blue[p and 255]
            }
            pass.process(buffer, width, height)
        }
        for (i in 0 until count) {
            val p = pixels[i]
            val r = red[p ushr 16 and 255]
            val g = green[p ushr 8 and 255]
            val b = blue[p and 255]
            val mapped = if (pass != null) mappedPixels!![i]
                         else (r shl 16) or (g shl 8) or b
            val rr = r + ((mapped ushr 16) - r) * grade.strength
            val gg = g + ((mapped ushr 8 and 255) - g) * grade.strength
            val bb = b + ((mapped and 255) - b) * grade.strength
            val luma = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
            val delta = tone[luma.roundToInt().coerceIn(0, 255)]
            pixels[i] = (p and -0x1000000) or (finish(rr, luma, delta) shl 16) or
                (finish(gg, luma, delta) shl 8) or finish(bb, luma, delta)
        }
    }

    private fun finish(v: Float, luma: Float, delta: Float): Int {
        val saturated = v + (v - luma) * grade.saturation + delta
        return (saturated + (saturated - 127.5f) * grade.contrast).roundToInt().coerceIn(0, 255)
    }
}

// A preset contributes a look, not permanent slider settings. Retain only values
// subsequently adjusted by the user. Film strength belongs to the selected film.
internal fun Grade.selectFilm(film: Stock?, preset: Grade?): Grade {
    if (preset == null && stock == film) return this
    fun manual(value: Float, base: Float?) = if (value == base) 0f else value
    return Grade(
        stock = film,
        strength = if (film == Stock.TRIX || film == Stock.HP5) 1f else Grade().strength,
        exposure = manual(exposure, preset?.exposure),
        warmth = manual(warmth, preset?.warmth),
        contrast = manual(contrast, preset?.contrast),
        saturation = manual(saturation, preset?.saturation),
        highlights = manual(highlights, preset?.highlights),
        shadows = manual(shadows, preset?.shadows)
    )
}
