package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeArrivalTest {
    @Test fun controlsFadeInWhileTheLogoIsStillShrinking() {
        assertEquals(0f, homeReveal(.40f))
        assertEquals(.5f, homeReveal(.61f), .001f)
        assertEquals(1f, homeReveal(.82f))
        assertTrue(homeLogoScale(.82f) > 1f)
        assertEquals(1f, homeReveal(1f))
    }

    @Test fun frontZoomEndsAtRestWithoutBouncingOrUndershooting() {
        assertEquals(16f, homeLogoScale(0f))
        var last = homeLogoScale(0f)
        for (i in 1..100) {
            val size = homeLogoScale(i / 100f)
            assertTrue(size in 1f..last)
            last = size
        }
        assertTrue(homeLogoScale(.99f) - 1f < .001f)
        assertEquals(1f, last)
        assertEquals(1f, homeLogoScale(1.1f))
    }
}
