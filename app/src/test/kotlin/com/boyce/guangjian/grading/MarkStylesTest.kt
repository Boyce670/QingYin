package com.boyce.guangjian.grading

import kotlin.test.*

class MarkStylesTest {
    private val original = Edits(
        grade = Grade(stock = Stock.PORTRA, exposure = .35f, shadows = .22f),
        frame = Frame(Mat.SOLID, 9, 0xffccddff.toInt())
    )

    @Test fun templatesRespectGradingAndFrameChoice() {
        assertEquals(12, MarkStyle.entries.size)
        for (style in MarkStyle.entries) {
            val paired = original.useStyle(style, true)
            assertEquals(original.grade, paired.grade)
            assertEquals(style.frame, paired.frame)
            assertEquals(style, paired.mark.style)
            val single = original.useStyle(style, false)
            assertEquals(paired.copy(frame = original.frame), single)
            assertEquals(single, original.withSavedMark(paired.copy(grade = Grade()), false))
            assertEquals(paired, original.withSavedMark(single.copy(frame = paired.frame, grade = Grade()), true))
        }
    }

    @Test fun densityNeverEnablesGpsOrTimeAndManualChangeExitsPreset() {
        val info = PhotoInfo(iso = "ISO 160", location = "31, 120", time = "12:20:30")
        for (style in MarkStyle.entries) for (level in MarkDensity.entries) {
            val mat = style.frame.mat
            val mark = style.signature().withDensity(level)
            assertFalse(mark.requested(StampField.LOCATION, mat))
            assertFalse(mark.requested(StampField.TIME, mat))
            assertEquals(level == MarkDensity.FULL, mark.requested(StampField.ISO, mat))
            val manual = assertNotNull(mark.toggle(StampField.ISO, mat, info))
            assertNull(manual.density)
            assertNotEquals(mark.requested(StampField.ISO, mat), manual.requested(StampField.ISO, mat))
            assertNull(mark.toggle(StampField.FOCAL, mat, info))
        }
    }

    @Test fun detectEmptyMarksWithoutInventingMetadata() {
        val diary = original.useStyle(MarkStyle.DIARY, true)
        assertFalse(diary.hasMarkContent(PhotoInfo(camera = "Xiaomi 15 Ultra")))
        assertTrue(diary.hasMarkContent(PhotoInfo(date = "2026.12.21")))
        assertTrue(original.useStyle(MarkStyle.PAPER, true).hasMarkContent(PhotoInfo()))
        val record = original.useStyle(MarkStyle.RECORD, true)
        assertFalse(record.hasMarkContent(PhotoInfo()))
        assertTrue(record.hasMarkContent(PhotoInfo(make = "Xiaomi")))
    }
}
