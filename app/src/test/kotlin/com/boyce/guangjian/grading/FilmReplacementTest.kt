package com.boyce.guangjian.grading

import kotlin.test.*

class FilmReplacementTest {
    @Test fun everyPresetCanBeReplacedEvenWithItsOwnStockOrNone() {
        for (preset in builtInPresets) {
            val old = preset.edits.grade
            for (film in Stock.entries + listOf(null)) {
                assertEquals(Grade().selectFilm(film, null), old.selectFilm(film, old))
            }
        }
    }

    @Test fun switchingBackToColorMatchesDirectRendering() {
        val gray = builtInPresets.single { it.edits.grade.stock == Stock.TRIX }.edits.grade
        val pass = FilmPass { rgb, w, h -> for (i in 0 until w * h) rgb[i] = rgb[i] xor 0x110022 }
        val pixels = intArrayOf(0xffff0000.toInt(), 0xff00ccff.toInt(), 0xffaa2200.toInt())
        val direct = pixels.copyOf()
        PhotoGrade(Grade(Stock.GOLD)).apply(direct, pass = pass, mappedPixels = IntArray(pixels.size))
        PhotoGrade(gray.selectFilm(Stock.GOLD, gray)).apply(pixels, pass = pass, mappedPixels = IntArray(pixels.size))
        assertContentEquals(direct, pixels)
        assertNotEquals(pixels[0] shr 16 and 255, pixels[0] and 255)
    }

    @Test fun customPresetKeepsOnlyManualOverridesWhenSwitching() {
        val custom = Grade(Stock.GOLD, .12f, .3f, -.1f, .2f, -.8f, -.3f, .1f)
        val edited = custom.copy(exposure = .6f, shadows = -.2f)
        val next = edited.selectFilm(Stock.FUJI, custom)
        assertEquals(Grade(Stock.FUJI, exposure = .6f, shadows = -.2f), next)
        assertEquals(next.copy(stock = null), next.selectFilm(null, null))
    }
}
