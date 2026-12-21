package com.boyce.guangjian.grading

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BeautyPixelsTest {
    private val side = 181
    private fun at(x: Int, y: Int) = y * side + x
    private fun ramp() = IntArray(side * side) { (255 shl 24) or ((it % side) shl 16) or (it / side) }
    private fun IntArray.red(x: Int, y: Int) = this[at(x, y)] ushr 16 and 255
    private fun IntArray.blue(x: Int, y: Int) = this[at(x, y)] and 255

    private fun face(rotate: Boolean = false): FloatArray {
        val p = FloatArray(956) { 90f }
        fun put(i: Int, x: Float, y: Float) {
            p[2 * i] = if (rotate) 180f - y else x
            p[2 * i + 1] = if (rotate) x else y
        }
        fun ellipse(cx: Int, cy: Int, rx: Int, ry: Int, start: Double, vararg ids: Int) {
            ids.forEachIndexed { i, id ->
                val angle = start + 2 * PI * i / ids.size
                put(id, cx + rx * cos(angle).toFloat(), cy + ry * sin(angle).toFloat())
            }
        }
        ellipse(90, 90, 50, 64, -PI / 2,
            10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378,
            400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109)
        put(234, 40f, 80f)
        put(454, 140f, 80f)
        ellipse(70, 72, 10, 4, PI, 33, 160, 159, 158, 133, 153, 145, 144)
        ellipse(110, 72, 10, 4, PI, 362, 385, 386, 387, 263, 373, 374, 380)
        ellipse(70, 60, 12, 3, PI, 70, 63, 105, 66, 107, 55, 65, 52, 53, 46)
        ellipse(110, 60, 12, 3, PI, 336, 296, 334, 293, 300, 276, 283, 282, 295, 285)
        ellipse(90, 119, 16, 6, PI, 61, 185, 40, 39, 37, 0, 267, 269, 270, 409,
            291, 375, 321, 405, 314, 17, 84, 181, 91, 146)
        put(1, 90f, 96f)
        return p
    }

    private fun render(s: Beauty, p: FloatArray = face(), pixels: IntArray = ramp()): IntArray {
        beautifyPixels(pixels, side, side, p, s) {}
        return pixels
    }

    @Test fun neutralAndInvalidLandmarksLeavePixelsIntact() {
        assertContentEquals(ramp(), render(Beauty()))
        assertContentEquals(ramp(), render(Beauty(slim = 1f), FloatArray(956)))
        assertContentEquals(ramp(), render(Beauty(smooth = 1f), FloatArray(10)))
        assertContentEquals(ramp(), render(Beauty(eyeY = 1f), face().also { it[66] = Float.NaN }))
    }

    @Test fun toneProtectsFeaturesBackgroundAndAlpha() {
        val skin = 0x7fc89678
        val image = IntArray(side * side) { skin }
        image[at(62, 90)] = 0xff2060ff.toInt()
        val result = render(Beauty(brighten = .25f, warmth = 1f), pixels = image)
        assertTrue(result.red(65, 95) > 200 && result.blue(65, 95) < 120)
        assertEquals(127, result[at(65, 95)] ushr 24)
        for (i in listOf(at(70, 72), at(110, 72), at(70, 60), at(110, 60), at(90, 119), at(25, 95))) {
            assertEquals(skin, result[i])
        }
        assertEquals(0xff2060ff.toInt(), result[at(62, 90)])
    }

    @Test fun smoothingReducesFineNoiseWithoutCrossingStrongEdges() {
        val image = IntArray(side * side) { if (it % side < 70) 0xffc89678.toInt() else 0xff704030.toInt() }
        image[at(62, 95)] = 0xffd2a082.toInt()
        val result = render(Beauty(smooth = 1f), pixels = image)
        assertTrue(result.red(62, 95) in 200..209)
        assertEquals(200, result.red(69, 95))
        assertEquals(112, result.red(70, 95))
    }

    @Test fun inverseMappingFollowsFaceAxesAndLeavesDistantPixelsAlone() {
        val eyes = render(Beauty(eyeSpacing = 1f, eyeY = 1f))
        assertTrue(eyes.red(70, 72) > 70 && eyes.red(110, 72) < 110)
        assertTrue(eyes.blue(70, 72) > 72)
        assertEquals(ramp()[at(90, 119)], eyes[at(90, 119)])
        val rotated = render(Beauty(eyeSpacing = 1f, eyeY = 1f), face(rotate = true))
        assertTrue(rotated.red(108, 70) < 108 && rotated.blue(108, 70) > 70)
        assertTrue(render(Beauty(noseY = -1f)).blue(90, 96) < 96)
        assertTrue(render(Beauty(mouthY = 1f)).blue(90, 119) > 119)
        val slim = render(Beauty(slim = 1f))
        assertTrue(slim.red(47, 117) < 47 && slim.red(133, 117) > 133)
    }

    @Test fun positiveScaleSamplesCloserToFeatureCenter() {
        assertTrue(render(Beauty(eyeSize = 1f)).red(76, 72) < 76)
        assertTrue(render(Beauty(noseSize = 1f)).red(96, 96) < 96)
        assertTrue(render(Beauty(mouthSize = 1f)).red(99, 119) < 99)
        assertTrue(render(Beauty(mouthSize = -1f)).red(99, 119) > 99)
    }

    @Test fun halfPixelTranslationBlendsAndClampsAtCroppedEdge() {
        val image = IntArray(side * side)
        image[at(90, 96)] = 0xffff0000.toInt()
        image[at(90, 97)] = 0xff0000ff.toInt()
        val result = render(Beauty(noseY = .5f / 2.6f), pixels = image)
        assertEquals(0xff800080.toInt(), result[at(90, 96)])
        val cropped = face()
        for (i in 1 until cropped.size step 2) cropped[i] += 84f
        assertEquals(180, render(Beauty(noseY = 1f), cropped).blue(90, 180))
    }

    @Test fun combinedPassUsesRetouchedSourceEvenOutsideWarpRegions() {
        val image = IntArray(side * side) { 0xffc89678.toInt() }
        image[at(90, 96)] = 0xffd4a284.toInt()
        val skin = Beauty(smooth = .6f, brighten = .5f, warmth = -.3f)
        val expected = render(Beauty(noseY = 1f), pixels = render(skin, pixels = image.copyOf()))
        val combined = render(skin.copy(noseY = 1f), pixels = image)
        assertContentEquals(expected, combined)
        assertTrue(combined.red(90, 48) > 200)
    }

    @Test fun cancellationPropagatesDuringProcessing() {
        for (s in listOf(Beauty(smooth = 1f), Beauty(slim = 1f))) {
            var checks = 0
            assertFailsWith<IllegalStateException> {
                beautifyPixels(ramp(), side, side, face(), s) { check(++checks < 15) }
            }
            assertEquals(15, checks)
        }
    }
}
