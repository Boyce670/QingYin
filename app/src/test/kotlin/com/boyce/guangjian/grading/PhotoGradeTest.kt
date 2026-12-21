package com.boyce.guangjian.grading

import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*

class PhotoGradeTest {
    private val samples = Random(88).let { rng -> IntArray(50000) { rng.nextInt() } }
    private val identity = FilmPass { _, _, _ -> }

    @Test fun resetAndZeroMixPreserveEveryBit() {
        for (filter in listOf(PhotoGrade(Grade(), null),
            PhotoGrade(Grade(Stock.GOLD, strength = 0f), null))) {
            val actual = samples.copyOf()
            filter.apply(actual)
            assertContentEquals(samples, actual)
        }
    }

    @Test fun identityPassPreservesColorsAndAlpha() {
        val source = samples + intArrayOf(-1, 0, 0xff0000, 0xff00, 0xff, 0xffff, 0xff00ff, 0xffff00)
        val actual = source.copyOf()
        PhotoGrade(Grade(Stock.PORTRA, strength = 1f)).apply(actual, pass = identity, mappedPixels = IntArray(actual.size))
        for (i in source.indices) {
            assertEquals(source[i] ushr 24, actual[i] ushr 24)
            for (shift in 0..16 step 8) {
                assertTrue(abs((source[i] ushr shift and 255) - (actual[i] ushr shift and 255)) <= 1)
            }
        }
    }

    @Test fun desaturationIsNeutralAndExposureUsesLinearLight() {
        val pixel = intArrayOf(0x31808080)
        PhotoGrade(Grade(exposure = 1f), null).apply(pixel)
        assertEquals(0x31b0b0b0, pixel.single())
        val colors = samples.copyOf()
        PhotoGrade(Grade(saturation = -1f), null).apply(colors)
        for (p in colors) assertEquals((p and 255) * 0x010101, p and 0xffffff)
    }

    @Test fun stripsAndWholeFrameAgreeIncludingPartialLastStrip() {
        val settings = Grade(Stock.EKTAR, 0.75f, 1.25f, 0.5f, 0.2f, -0.3f)
        val filter = PhotoGrade(settings)
        val full = samples.copyOf()
        filter.apply(full, pass = identity, mappedPixels = IntArray(full.size))
        val buffer = IntArray(139)
        for (i in samples.indices step buffer.size) {
            val count = minOf(buffer.size, samples.size - i)
            samples.copyInto(buffer, 0, i, i + count)
            filter.apply(buffer, count, pass = identity, mappedPixels = IntArray(buffer.size))
            assertContentEquals(full.copyOfRange(i, i + count), buffer.copyOf(count))
        }
    }

    @Test fun allFilmsResolveBothNativeProfiles() {
        val profiles = File("../spektra/src/main/assets/spektra/profiles")
        assertEquals(10, Stock.entries.map { it.asset }.distinct().size)
        for (stock in Stock.entries) {
            for (profile in listOf(stock.asset, stock.paper)) {
                assertTrue(File(profiles, "$profile.json").length() > 0, profile)
            }
            assertEquals(stock, PhotoGrade(Grade(stock)).stock)
            assertNull(PhotoGrade(Grade(stock, 0f)).stock)
        }
    }

    @Test fun rendererReceivesActualPhotoPixelsWithExposureAndCorrectDimensions() {
        val input = intArrayOf(0x31808080, 0x40000000, 12)
        val pass = FilmPass { pixels, width, height ->
            assertEquals(2, width)
            assertEquals(1, height)
            assertContentEquals(intArrayOf(0xb0b0b0, 0), pixels)
            pixels[0] = 0xff0000
            pixels[1] = 0x00ff00
        }
        PhotoGrade(Grade(Stock.GOLD, 1f, exposure = 1f)).apply(input, 2, 1, pass, IntArray(2))
        assertContentEquals(intArrayOf(0x31ff0000, 0x4000ff00, 12), input)
        assertFailsWith<IllegalArgumentException> { PhotoGrade(Grade(Stock.GOLD)).apply(input) }
    }

    @Test fun filmIntensityMixesOnlyOnce() {
        val input = intArrayOf(0x5a000000)
        PhotoGrade(Grade(Stock.GOLD, 0.5f)).apply(input,
            pass = FilmPass { pixels, _, _ -> pixels[0] = 0xffffff }, mappedPixels = IntArray(1))
        assertEquals(0x5a808080, input.single())
    }
}
