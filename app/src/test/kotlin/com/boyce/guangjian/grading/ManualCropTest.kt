package com.boyce.guangjian.grading

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManualCropTest {
    private val box = CropBox(.25f, .25f, .75f, .75f)

    private fun near(expected: Float, actual: Float) =
        assertTrue(abs(expected - actual) < .00001f, "expected $expected, got $actual")

    private fun valid(c: CropBox) {
        assertTrue(c.left >= 0f && c.right <= 1f && c.width > 0f, c.toString())
        assertTrue(c.top >= 0f && c.bottom <= 1f && c.height > 0f, c.toString())
    }

    @Test fun fitPreservesAreaAndMovesCenterOnlyWhenNecessary() {
        val target = box.fitRatio(2f, 1f)
        near(.25f, target.width * target.height)
        near(1f, target.width * 2 / target.height)
        near(1f, target.left + target.right)
        near(1f, target.top + target.bottom)
        val edge = CropBox(0f, .25f, .2f, .75f).fitRatio(1f, 2f)
        near(0f, edge.left)
        near(1f, edge.top + edge.bottom)
        near(.1f, edge.width * edge.height)
        assertEquals(CropBox(.25f, 0f, .75f, 1f), fullCrop.fitRatio(2f, 1f))
    }

    @Test fun moveStopsAtBordersWithoutResizing() {
        for (ratio in listOf(null, 2f)) {
            val moved = box.dragCrop(CropHandle.MOVE, -3f, 4f, 2f, ratio)
            assertEquals(CropBox(0f, .5f, .5f, 1f), moved)
            assertEquals(moved, moved.dragCrop(CropHandle.MOVE, -1f, 1f, 2f, ratio))
        }
    }

    @Test fun freeHandlesMoveOnlyTheirOwnSides() {
        val expected = mapOf(
            CropHandle.LEFT to box.copy(left = .375f),
            CropHandle.RIGHT to box.copy(right = .875f),
            CropHandle.TOP to box.copy(top = .125f),
            CropHandle.BOTTOM to box.copy(bottom = .625f),
            CropHandle.TOP_LEFT to box.copy(left = .375f, top = .125f),
            CropHandle.TOP_RIGHT to box.copy(right = .875f, top = .125f),
            CropHandle.BOTTOM_LEFT to box.copy(left = .375f, bottom = .625f),
            CropHandle.BOTTOM_RIGHT to box.copy(right = .875f, bottom = .625f)
        )
        for ((handle, result) in expected) {
            assertEquals(result, box.dragCrop(handle, .125f, -.125f, 2f, null))
        }
    }

    @Test fun lockedCornersProjectInPixelsAndKeepOppositeCorner() {
        val square = CropBox(.375f, .25f, .625f, .75f)
        for (handle in listOf(CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT,
            CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT)) {
            val left = handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT
            val top = handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT
            val c = square.dragCrop(handle, if (left) -.1f else .1f, 0f, 2f, 1f)
            near(.3f, c.width)
            near(.6f, c.height)
            if (left) assertEquals(square.right, c.right) else assertEquals(square.left, c.left)
            if (top) assertEquals(square.bottom, c.bottom) else assertEquals(square.top, c.top)
        }
    }

    @Test fun lockedEdgesKeepOppositeMidpointAndIgnoreTangentialMotion() {
        val expected = mapOf(
            CropHandle.LEFT to CropBox(.125f, .1875f, .75f, .8125f),
            CropHandle.RIGHT to CropBox(.25f, .3125f, .625f, .6875f),
            CropHandle.TOP to CropBox(.1875f, .125f, .8125f, .75f),
            CropHandle.BOTTOM to CropBox(.3125f, .25f, .6875f, .625f)
        )
        for ((handle, result) in expected) {
            assertEquals(result, box.dragCrop(handle, -.125f, -.125f, 2f, 2f))
        }
        val topEdge = CropBox(.25f, 0f, .75f, .5f)
        assertEquals(topEdge, topEdge.dragCrop(CropHandle.RIGHT, 2f, 0f, 1f, 1f))
    }

    @Test fun handlesCannotInvertOrCollapse() {
        for (ratio in listOf(null, 1f)) {
            for (handle in CropHandle.entries) {
                val c = box.dragCrop(handle, -10f * handle.sx, -10f * handle.sy, 1f, ratio)
                valid(c)
                assertTrue(c.width >= .07999f && c.height >= .07999f)
                if (handle != CropHandle.MOVE) near(.08f, minOf(c.width, c.height))
            }
        }
    }

    @Test fun extremePanoramasStayUsableUnderRepeatedDrags() {
        for (aspect in listOf(.001f, 1000f, Float.MIN_VALUE, Float.MAX_VALUE)) {
            var c = fullCrop.fitRatio(aspect, 1f)
            valid(c)
            for (handle in CropHandle.entries) {
                for (delta in listOf(2f, -2f, .01f, -.01f)) {
                    c = c.dragCrop(handle, delta, -delta, aspect, 1f)
                    valid(c)
                    if (aspect == .001f || aspect == 1000f) {
                        assertTrue(abs(c.width * aspect / c.height - 1f) < .002f, c.toString())
                    }
                }
            }
        }
    }

    @Test fun invalidInputsAndZeroMotionAreSafe() {
        assertEquals(box, box.fitRatio(0f, 1f))
        assertEquals(box, box.fitRatio(1f, Float.NaN))
        assertEquals(box, box.dragCrop(CropHandle.RIGHT, .1f, 0f, 1f, -1f))
        assertEquals(box, box.dragCrop(CropHandle.MOVE, Float.POSITIVE_INFINITY, 0f, 1f, null))
        assertEquals(box, box.dragCrop(CropHandle.BOTTOM_LEFT, 0f, 0f, 1f, 2f))
        assertEquals(fullCrop, CropBox(1f, 1f, 0f, 0f).fitRatio(1f, 1f))
    }
}
