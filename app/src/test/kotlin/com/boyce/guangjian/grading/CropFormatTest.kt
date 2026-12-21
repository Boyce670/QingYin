package com.boyce.guangjian.grading

import kotlin.math.roundToInt
import kotlin.test.*

class CropFormatTest {
    @Test fun pixelRatiosStayExactAfterDragAndReopen() {
        for ((w, h) in listOf(4033 to 3023, 2048 to 2168, 1080 to 2340, 8400 to 720)) {
            val aspect = w.toFloat() / h
            for (format in CropFormat.entries.filter { it.x > 0 }) {
                val ratio = format.ratio(aspect)!!
                val box = fullCrop.fitRatio(aspect, ratio)
                    .dragCrop(CropHandle.TOP_LEFT, .16f, .08f, aspect, ratio)
                    .dragCrop(CropHandle.MOVE, 2f, -.8f, aspect, ratio)
                val crop = format.snap(box, w, h)
                val width = (crop.right * w).roundToInt() - (crop.left * w).roundToInt()
                val height = (crop.bottom * h).roundToInt() - (crop.top * h).roundToInt()
                assertEquals(width * format.y, height * format.x, format.name)
                assertTrue(width in 1..w && height in 1..h)
                assertEquals(crop, format.snap(crop, w, h))
            }
        }
    }

    @Test fun freeAndOriginalDoNotSnapOrReplaceManualBounds() {
        val box = CropBox(.1f, .3f, .6f, .8f)
        assertEquals(box, CropFormat.FREE.snap(box, 812, 500))
        assertEquals(box, CropFormat.ORIGINAL.snap(box, 812, 500))
        assertNull(CropFormat.FREE.ratio(1.25f))
        assertEquals(1.25f, CropFormat.ORIGINAL.ratio(1.25f))
    }
}
