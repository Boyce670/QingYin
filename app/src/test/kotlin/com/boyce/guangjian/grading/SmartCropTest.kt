package com.boyce.guangjian.grading

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmartCropTest {
    private val full = CropBox(0f, 0f, 1f, 1f)
    private val face = CropBox(.43f, .15f, .57f, .31f)
    private val person = CropBox(.34f, .08f, .66f, .94f)
    private val row = listOf(
        CropBox(.08f, .36f, .22f, .52f), CropBox(.43f, .33f, .57f, .49f),
        CropBox(.78f, .36f, .92f, .52f)
    )

    private fun checkBounds(crop: CropBox) {
        assertTrue(crop.left >= 0 && crop.right <= 1 && crop.width > 0, crop.toString())
        assertTrue(crop.top >= 0 && crop.bottom <= 1 && crop.height > 0, crop.toString())
    }

    private fun coverage(crop: CropBox, box: CropBox): Float {
        val w = (minOf(crop.right, box.right) - maxOf(crop.left, box.left)).coerceAtLeast(0f)
        val h = (minOf(crop.bottom, box.bottom) - maxOf(crop.top, box.top)).coerceAtLeast(0f)
        return (w / box.width) * (h / box.height)
    }

    @Test fun sameSizePhotosChooseDifferentAspectsForPortraitAndGroup() {
        val portrait = autoCrop(1f, listOf(face), listOf(person), null)
        val group = autoCrop(1f, row, emptyList(), null)
        assertTrue(portrait.width / portrait.height < .95f, portrait.toString())
        assertTrue(group.width / group.height > 1.05f, group.toString())
        for (crop in listOf(portrait, group)) {
            checkBounds(crop)
            assertTrue(crop.width * crop.height in .6799f..0.98f)
        }
        for (box in listOf(face, person)) assertEquals(1f, coverage(portrait, box))
        for (box in row) assertEquals(1f, coverage(group, box))
        assertEquals(group, autoCrop(1f, row.reversed(), emptyList(), null))
    }

    @Test fun autoPreservesFullFrameWhenTargetsReachEveryEdge() {
        val edge = CropBox(.01f, .01f, .99f, .99f)
        assertEquals(full, autoCrop(1.5f, listOf(face), listOf(edge), null))
        assertEquals(full, autoCrop(.75f, emptyList(), emptyList(), full))
        assertEquals(full, suggestCrop(1f, 1f, emptyList(), listOf(full), null))
    }

    @Test fun autoCoversAllDetectionsAcrossAspectRatios() {
        val random = Random(27)
        fun detection(): CropBox {
            val x = random.nextFloat() * .85f
            val y = random.nextFloat() * .8f
            return CropBox(x, y, x + .15f, y + .2f)
        }
        for (aspect in listOf(.01f, .75f, 1f, 1.5f, 100f)) repeat(12) {
            val faces = List(3) { detection() }
            val objects = List(2) { detection() }
            val crop = autoCrop(aspect, faces, objects, null)
            checkBounds(crop)
            assertTrue(crop.width * crop.height >= .6799f)
            for (box in faces + objects) assertEquals(1f, coverage(crop, box), "$crop / $box")
        }
    }

    @Test fun fixedAspectUsesPixelGeometryEvenForPanoramas() {
        for ((image, target) in listOf(40f to .25f, .025f to 4f, 1.5f to .8f, .75f to 1.77f)) {
            val crop = suggestCrop(image, target, listOf(face), listOf(person), null)
            checkBounds(crop)
            assertTrue(abs(image * crop.width / crop.height / target - 1f) < .0001f)
        }
    }

    @Test fun fixedCropProtectsAnOffCenterFaceBeforeCompetingSubjects() {
        val head = CropBox(.76f, .18f, .94f, .41f)
        val other = CropBox(0f, .1f, .48f, .9f)
        val crop = suggestCrop(2f, 1f, listOf(head), listOf(other), other)
        assertEquals(1f, coverage(crop, head))
        assertEquals(.5f, crop.width, .00001f)
    }

    @Test fun fixedCropKeepsTheLargestPossibleGroupWhenAllCannotFit() {
        val pair = listOf(CropBox(.04f, .2f, .16f, .4f), CropBox(.34f, .25f, .48f, .45f))
        val distant = CropBox(.68f, .1f, .99f, .55f)
        val crop = suggestCrop(2f, 1f, pair + distant, emptyList(), null)
        for (head in pair) assertEquals(1f, coverage(crop, head))
        assertEquals(0f, coverage(crop, distant))
    }

    @Test fun impossibleSubjectFitStillMaximizesVisibleArea() {
        val wide = CropBox(.1f, .2f, .9f, .8f)
        val crop = suggestCrop(2f, 1f, emptyList(), listOf(wide), null)
        assertEquals(.5f / wide.width, coverage(crop, wide), .00001f)
    }

    @Test fun saliencyOnlyGuidesPhotosWithoutRecognizedTargets() {
        val left = CropBox(.01f, .25f, .18f, .55f)
        val right = CropBox(.82f, .25f, .99f, .55f)
        val crop = suggestCrop(2f, 1f, emptyList(), emptyList(), right)
        assertEquals(1f, coverage(crop, right))
        assertEquals(1f, coverage(autoCrop(1f, emptyList(), emptyList(), right), right))
        assertEquals(1f, coverage(suggestCrop(2f, 1f, emptyList(), listOf(left), right), left))
        assertEquals(autoCrop(1f, listOf(face), emptyList(), null),
            autoCrop(1f, listOf(face), emptyList(), right))
    }

    @Test fun emptySceneTrimsSymmetricallyAndKeepsOriginalAspect() {
        val crop = autoCrop(1.5f, emptyList(), emptyList(), null)
        assertEquals(crop, suggestCrop(1.5f, 1.5f, emptyList(), emptyList(), null))
        assertTrue(crop.width in 0.90f..0.98f)
        assertEquals(crop.width, crop.height)
        assertEquals(1f, crop.left + crop.right, .00001f)
        assertEquals(1f, crop.top + crop.bottom, .00001f)
        assertEquals(CropBox(.25f, 0f, .75f, 1f), suggestCrop(2f, 1f, emptyList(), emptyList(), null))
    }

    @Test fun invalidInputsCannotProduceInvertedOrNonFiniteCrops() {
        val bad = listOf(CropBox(Float.NaN, 0f, .5f, 1f), CropBox(.8f, 0f, .2f, 1f),
            CropBox(.1f, .1f, .1f, .9f), CropBox(2f, 0f, 3f, 1f))
        assertEquals(autoCrop(1f, emptyList(), emptyList(), null), autoCrop(1f, bad, bad, bad.first()))
        for (aspect in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(full, autoCrop(aspect, row, emptyList(), null))
            assertEquals(full, suggestCrop(1f, aspect, row, emptyList(), null))
        }
        checkBounds(suggestCrop(Float.MAX_VALUE, Float.MIN_VALUE, row, bad, null))
        checkBounds(suggestCrop(Float.MIN_VALUE, Float.MAX_VALUE, bad, emptyList(), null))
    }
}
