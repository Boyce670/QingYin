package com.boyce.guangjian.grading

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class PreviewTransformTest {
    private val viewport = IntSize(400, 300)
    private val center = Offset(200f, 150f)
    private val drag = Offset(1000f, -1000f)

    @Test fun movingCentroidKeepsTheSameImagePointUnderTheFingers() {
        val before = PreviewTransform(2f, Offset(30f, -20f))
        val centroid = Offset(260f, 90f)
        val pan = Offset(12f, -7f)
        val after = before.applyGesture(viewport, viewport, centroid, pan, 1.5f)

        val imagePoint = (centroid - center - before.offset) / before.scale
        assertEquals(3f, after.scale)
        assertEquals(centroid + pan, center + after.offset + imagePoint * after.scale)
    }

    @Test fun zoomLimitUsesActualRatioAndStillAllowsPan() {
        val before = PreviewTransform(4f, Offset(20f, 0f))
        val focus = Offset(300f, 110f)
        val capped = before.applyGesture(viewport, viewport, focus, Offset.Zero, 2f)
        assertEquals(PreviewTransform(5f, Offset(0f, 10f)), capped)
        val panned = capped.applyGesture(viewport, viewport, focus, Offset(15f, -3f), 2f)
        assertEquals(PreviewTransform(5f, Offset(15f, 7f)), panned)
    }

    @Test fun returningToFitRecentersAndDisablesPan() {
        val before = PreviewTransform(3f, Offset(100f, -40f))
        val fit = before.applyGesture(viewport, viewport, Offset.Zero, drag, .1f)
        assertEquals(PreviewTransform(), fit)
        assertEquals(fit, fit.applyGesture(viewport, viewport, center, drag, 1f))
    }

    @Test fun wideImageOnlyPansVerticallyOnceItExceedsViewportHeight() {
        val wide = IntSize(4000, 1000) // Fits at 400 x 100.
        val start = PreviewTransform().applyGesture(viewport, wide, center, drag, 2f)
        assertEquals(Offset(200f, 0f), start.offset)
        val exact = start.applyGesture(viewport, wide, center, drag, 1.5f)
        assertEquals(Offset(400f, 0f), exact.offset)
        val enlarged = exact.applyGesture(viewport, wide, center, -drag * 2f, 2f)
        assertEquals(Offset(-800f, 100f), enlarged.offset)
    }

    @Test fun tallImageLocksHorizontalPanAndShrinksBoundsOnZoomOut() {
        val tall = IntSize(100, 200) // Fits at 150 x 300.
        val enlarged = PreviewTransform().applyGesture(viewport, tall, center, -drag, 4f)
        assertEquals(Offset(-100f, 450f), enlarged.offset)
        val smaller = enlarged.applyGesture(viewport, tall, center, Offset.Zero, .5f)
        assertEquals(Offset(0f, 150f), smaller.offset)
    }

    @Test fun oddViewportUsesFractionalCenterAndFittedBounds() {
        val size = IntSize(301, 201)
        val image = IntSize(600, 300)
        val result = PreviewTransform().applyGesture(size, image, Offset(100f, 100f), Offset(0f, 800f), 2f)
        assertEquals(Offset(50.5f, 50f), result.offset)
    }

    @Test fun emptyDimensionsIgnoreGesturesUntilLayoutIsReady() {
        val before = PreviewTransform(2f, Offset(20f, 10f))
        for (size in listOf(IntSize.Zero, IntSize(0, 100), IntSize(100, 0))) {
            assertEquals(before, before.applyGesture(size, viewport, center, drag, 2f))
            assertEquals(before, before.applyGesture(viewport, size, center, drag, 2f))
        }
    }
}
