package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BeautyDetectionTest {
    private val person = CropBox(.1f, .2f, .6f, .95f)
    private fun points() = FloatArray(956) { if (it % 4 < 2) .25f else .75f }
    private fun mesh(box: CropBox) = checkNotNull(FaceMesh.fromPoints(points(), box))

    @Test fun windowsStayInFrameAndRetryAddsAScale() {
        val first = person.headWindows(800, 1200, false)
        val retry = person.headWindows(800, 1200, true)
        assertEquals(HeadWindow(33, 173, 495), first.first())
        assertEquals(first, retry.take(first.size))
        assertTrue(retry.last().size < first.last().size)
        for (p in listOf(person, CropBox(-.1f, -.1f, .4f, 1.2f), CropBox(.95f, .7f, 1.1f, 1.1f))) {
            val windows = p.headWindows(800, 1200, true)
            assertEquals(windows.distinct(), windows)
            for ((x, y, side) in windows) {
                assertTrue(x >= 0 && y >= 0 && x + side <= 800 && y + side <= 1200)
            }
        }
    }

    @Test fun panoramaAndDistantPeopleAreSkipped() {
        assertTrue(person.headWindows(1, 1200, true).isEmpty())
        assertTrue(person.headWindows(1200, 1, false).isEmpty())
        assertTrue(person.copy(bottom = .3f).headWindows(800, 1200, true).isEmpty())
    }

    @Test fun localLandmarksSurviveCropAndExportScaling() {
        val region = HeadWindow(200, 300, 400).region(800, 1200)
        val local = mesh(region)
        val crop = CropBox(.5f, .25f, 1f, .75f)
        val original = local.inOriginal(crop)
        val onCrop = original.inCrop(crop, 1600, 2400)
        val onOriginal = original.inCrop(null, 3200, 4800)
        for (i in onCrop.indices) {
            val offset = if (i % 2 == 0) 1600 else 1200
            assertEquals(onCrop[i] + offset, onOriginal[i], .001f)
        }
        assertEquals(600f, onCrop[0], .001f)
        assertEquals(800f, onCrop[1], .001f)
        assertTrue(original.visibleIn(crop))
        assertFalse(original.visibleIn(CropBox(0f, 0f, .4f, .8f)))
    }

    @Test fun rejectMalformedLandmarks() {
        assertNull(FaceMesh.fromPoints(FloatArray(954)))
        assertNull(FaceMesh.fromPoints(FloatArray(956)))
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, -12f)) {
            assertNull(FaceMesh.fromPoints(points().also { it[200] = v }))
        }
    }

    @Test fun overlappingWindowsDoNotCountOnePersonTwice() {
        val original = mesh(CropBox(.2f, .2f, .5f, .4f))
        val shifted = mesh(CropBox(.21f, .18f, .52f, .4f))
        val neighbor = mesh(CropBox(.4f, .2f, .7f, .4f))
        assertTrue(original.overlaps(shifted))
        assertTrue(shifted.overlaps(original))
        assertFalse(original.overlaps(neighbor))
    }

    @Test fun headBelongsToSubject() {
        assertTrue(person.matchesHead(CropBox(.2f, .25f, .3f, .35f)))
        assertFalse(person.matchesHead(CropBox(.2f, .75f, .3f, .85f)))
        assertFalse(person.matchesHead(CropBox(.7f, .25f, .8f, .35f)))
        assertFalse(person.matchesHead(CropBox(.2f, .25f, .22f, .27f)))
    }

    @Test fun existingFaceClaimsOnlyOneOfTwoOverlappingPeople() {
        val neighbor = CropBox(.3f, .2f, .8f, .95f)
        val face = mesh(CropBox(.25f, .2f, .45f, .4f))
        assertEquals(listOf(neighbor), listOf(neighbor, person).unmatchedPeople(listOf(face)))
    }

    @Test fun cropDoesNotDropAppliedFacesWhenAdjustingBeauty() {
        val original = mesh(CropBox(.1f, .2f, .3f, .4f))
        val shifted = mesh(CropBox(.11f, .2f, .31f, .4f))
        val hidden = mesh(CropBox(.7f, .2f, .9f, .4f))
        val added = mesh(CropBox(.4f, .2f, .6f, .4f))
        val crop = CropBox(0f, 0f, .65f, 1f)
        val merged = mergeFaces(listOf(original, hidden), listOf(shifted, added), crop)
        assertEquals(listOf(original, added), merged.filter { it.visibleIn(crop) })
        assertEquals(listOf(original, added, hidden), mergeFaces(merged, listOf(shifted), null))
    }
}
