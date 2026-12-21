package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GradingAdditionTest {
    private fun gray(level: Int) = 0x5a000000 or (level * 0x010101)

    private fun ramp(grade: Grade): IntArray {
        val pixels = IntArray(256) { gray(it) }
        PhotoGrade(grade, null).apply(pixels)
        return pixels
    }

    @Test fun highlightsPreferBrightTonesAndShadowsPreferDarkTones() {
        for (direction in listOf(-1, 1)) {
            val highlights = ramp(Grade(highlights = direction.toFloat()))
            val shadows = ramp(Grade(shadows = direction.toFloat()))
            fun change(pixels: IntArray, level: Int) = direction * ((pixels[level] and 255) - level)

            assertTrue(change(highlights, 191) > change(highlights, 64))
            assertTrue(change(highlights, 64) >= 0)
            assertTrue(change(shadows, 64) > change(shadows, 191))
            assertTrue(change(shadows, 191) >= 0)
        }
    }

    @Test fun extremeToneSettingsPreserveEndpointsAlphaAndGrayOrder() {
        val settings = listOf(-1f, 0f, 1f)
        for (highlights in settings) for (shadows in settings) {
            val grade = Grade(highlights = highlights, shadows = shadows)
            val pixels = ramp(grade)
            assertEquals(gray(0), pixels.first(), grade.toString())
            assertEquals(gray(255), pixels.last(), grade.toString())
            var previous = 0
            for ((input, pixel) in pixels.withIndex()) {
                val level = pixel and 255
                assertEquals(gray(level), pixel, "$grade at $input")
                assertTrue(level >= previous, "$grade at $input")
                previous = level
            }
        }
    }

    @Test fun frameSizesUseTheShortEdgeInBothOrientations() {
        for ((w, h) in listOf(200 to 125, 125 to 200)) {
            assertEquals(FrameBounds(w, h, 0), Frame(Mat.NONE).bounds(w, h))
            // A 6% border on 125 pixels rounds up to 8 pixels per side.
            for (mat in listOf(Mat.WHITE, Mat.BLACK, Mat.FILM)) {
                assertEquals(FrameBounds(w + 16, h + 16, 8), Frame(mat).bounds(w, h), mat.name)
            }
            assertEquals(FrameBounds(w + 16, h + 36, 8), Frame(Mat.INSTANT).bounds(w, h))
            assertEquals(FrameBounds(w + 16, h + 29, 8), Frame(Mat.INFO).bounds(w, h))
        }
    }

    @Test fun captionKeepsRoomForLogosAndFilmPerforations() {
        assertEquals(FrameBounds(1280, 1230, 140, 70), Frame(Mat.SOLID, 14).bounds(1000, 1000, 160))
        assertEquals(FrameBounds(1120, 1280, 60), Frame(Mat.FILM).bounds(1000, 1000, 160))
        assertEquals(FrameBounds(1000, 1000, 0), Frame(Mat.NONE).bounds(1000, 1000, 160))
        assertTrue(Signature().requested(StampField.FOCAL, Mat.BLUR))
        assertTrue(!Signature(fields = mapOf(StampField.ISO to false)).requested(StampField.ISO, Mat.SOLID))
    }

    @Test fun bordersClampToTwoThroughSixteenPercentAndKeepAtLeastOnePixel() {
        for (mat in Mat.entries.filter { it != Mat.NONE }) {
            assertEquals(2, Frame(mat, Int.MIN_VALUE).bounds(100, 150).margin, mat.name)
            assertEquals(16, Frame(mat, Int.MAX_VALUE).bounds(150, 100).margin, mat.name)
            assertEquals(FrameBounds(3, 3, 1), Frame(mat, 2).bounds(1, 1), mat.name)
        }
    }

    @Test fun metadataNeedsActualValuesAndLocationRequiresOptIn() {
        val mark = Signature()
        val info = PhotoInfo(time = "12:34:56", location = "12.50000, 3.10000")
        for (field in StampField.entries) {
            assertEquals(null, mark.toggle(field, Mat.NONE, PhotoInfo()))
            for (style in Mat.entries) assertEquals("", mark.value(field, style, PhotoInfo()))
        }
        for (style in Mat.entries) assertEquals("", mark.value(StampField.LOCATION, style, info))
        val withTime = requireNotNull(mark.toggle(StampField.TIME, Mat.NONE, info))
        assertEquals(info.time, withTime.value(StampField.TIME, Mat.BLUR, info))
        assertEquals("", withTime.value(StampField.TIME, Mat.BLUR, PhotoInfo()))
        assertEquals("", withTime.value(StampField.LOCATION, Mat.BLUR, info))
    }

    @Test fun strokeScalesWithFittedTypeSize() {
        assertEquals(0f, Signature().strokeRadius(100f))
        val outlined = Signature(outlined = true, outlinePercent = 5)
        assertEquals(2f, outlined.strokeRadius(40f))
        assertEquals(20f, outlined.strokeRadius(400f))
    }
}
