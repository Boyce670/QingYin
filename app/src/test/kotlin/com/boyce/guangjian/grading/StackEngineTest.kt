package com.boyce.guangjian.grading

import kotlin.test.*

class StackEngineTest {
    @Test fun frameLimitsAndDispatchKeys() {
        assertEquals((0..8).toList(), StackMode.entries.map { it.id }.sorted())
        assertEquals(2..2, StackMode.DOUBLE.count)
        assertEquals(3..3, StackMode.RGB.count)
        assertEquals(3, StackMode.CLEAN.count.first)
        assertEquals(4, StackMode.DETAIL.count.first)
        assertTrue(StackMode.entries.all { it.count.first >= 2 && it.count.last <= 9 })
    }

    @Test fun inputCapsRespectAspectRatioAndNeverUpscale() {
        val small = StackSize(900, 1200)
        val large = StackSize(8000, 6000)
        for (mode in StackMode.entries) {
            assertEquals(small, small.workingSize(mode, 256L shl 20))
            val capped = large.workingSize(mode, 256L shl 20)
            assertTrue(capped.pixels <= 12_500_000)
            assertTrue(capped.edge <= 5120)
            assertEquals(4.0 / 3.0, capped.w.toDouble()/capped.h, .001)
        }
        assertTrue(large.workingSize(StackMode.DETAIL, 128L shl 20).pixels <= (128L shl 20)/48)
        assertEquals(StackSize(4000, 3000), large.workingSize(StackMode.NIGHT, 256L shl 20, raw = true))
        assertEquals(StackSize(1, 5120), StackSize(1, 65535).workingSize(StackMode.NIGHT, 256L shl 20))
    }
}
