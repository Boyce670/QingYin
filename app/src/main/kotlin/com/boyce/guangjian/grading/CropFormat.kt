package com.boyce.guangjian.grading

import kotlin.math.roundToInt

internal enum class CropFormat(val x: Int = 0, val y: Int = 0) {
    FREE, ORIGINAL, SQUARE(1, 1), PORTRAIT(3, 4), LANDSCAPE(4, 3),
    SOCIAL(4, 5), PRINT(5, 4), TALL(2, 3), PHOTO(3, 2),
    STORY(9, 16), WIDE(16, 9), CINEMA(21, 9);

    fun ratio(aspect: Float): Float? = when (this) {
        FREE -> null
        ORIGINAL -> aspect
        else -> x.toFloat() / y
    }

    // Choose whole pixel multiples of the ratio, centered on the user's selection.
    // The editor, detail viewer and ImageDecoder all consume this same normalized box.
    fun snap(box: CropBox, width: Int, height: Int): CropBox {
        if (x == 0) return box
        val unitX = if (this == CINEMA) 7 else x
        val unitY = if (this == CINEMA) 3 else y
        val max = minOf(width / unitX, height / unitY)
        if (max < 1) return box
        val units = minOf(box.width * width / unitX, box.height * height / unitY)
            .roundToInt().coerceIn(1, max)
        val w = units * unitX
        val h = units * unitY
        val l = (((box.left + box.right) * width - w) / 2).roundToInt().coerceIn(0, width - w)
        val t = (((box.top + box.bottom) * height - h) / 2).roundToInt().coerceIn(0, height - h)
        return CropBox(l.toFloat() / width, t.toFloat() / height,
            (l + w).toFloat() / width, (t + h).toFloat() / height)
    }
}
