package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF

// Use the pixels under the mark. A dark app theme says nothing about the output image.
internal fun Bitmap.darkUnder(bounds: RectF): Boolean {
    var sum = 0f
    for (row in 0..2) for (column in 0..4) {
        val x = (bounds.left + bounds.width() * (column + .5f) / 5).toInt().coerceIn(0, width - 1)
        val y = (bounds.top + bounds.height() * (row + .5f) / 3).toInt().coerceIn(0, height - 1)
        sum += Color.luminance(getPixel(x, y))
    }
    return sum < 15 * .18f
}

// Re-map both inks in a two-color PNG, including their antialiased mixtures.
// One source channel separates the inks. The alpha row is always the identity.
private fun twoInks(channel: Int, low: Int, high: Int, base: Int, detail: Int): ColorFilter {
    val matrix = FloatArray(20)
    for (row in 0..2) {
        val shift = 16 - row * 8
        val start = (base ushr shift) and 255
        val end = (detail ushr shift) and 255
        val slope = (end - start).toFloat() / (high - low)
        matrix[row * 5 + channel] = slope
        matrix[row * 5 + 4] = start - low * slope
    }
    matrix[18] = 1f
    return ColorMatrixColorFilter(matrix)
}

internal fun Brand?.logoFilter(dark: Boolean, tint: Int? = null): ColorFilter? {
    if (tint != null) {
        // A flat SRC_IN fill would erase the solid white lettering in these badges.
        if (this?.id == "leica" || this?.id == "xiaomi") {
            val text = if (Color.luminance(tint) > .18f) Color.BLACK else Color.WHITE
            return twoInks(2, if (id == "leica") 36 else 0, 255, tint, text)
        }
        return PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
    }
    if (this == null || !dark) return null
    val rgb = when (id) {
        "fujifilm" -> return twoInks(0, 0, 237, 0xf3f4f4, 0xed1a3a)
        "olympus" -> return twoInks(0, 8, 233, 0xf3f4f4, 0xe9b226)
        "canon", "ricoh", "oneplus", "huawei" -> 0xff5159
        "samsung" -> 0x8daaff
        "oppo" -> 0x53d79a
        "vivo" -> 0x859aff
        else -> return null
    }
    return PorterDuffColorFilter(rgb or Color.BLACK, PorterDuff.Mode.SRC_IN)
}
