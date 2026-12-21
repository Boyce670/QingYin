package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals

class PhotoMetadataTest {
    @Test fun missingFieldsStayEmpty() {
        assertEquals(PhotoInfo(), formatPhotoInfo())
        assertEquals(PhotoInfo(camera = "X100"), formatPhotoInfo(model = " X100 "))
        assertEquals(PhotoInfo(date = "2024.02.29"), formatPhotoInfo(original = "2024:02:29"))
    }

    @Test fun originalCaptureFieldsKeepCameraTimeAndExposureFormats() {
        assertEquals(
            PhotoInfo("Camera", "35 mm", "f/2.8", "1/125 s", "ISO 400",
                "2024.02.29", "03:04:05", "-33.87500, 151.25000"),
            formatPhotoInfo(" Camera ", 35.0, 2.8, 1.0 / 125, 400.0,
                "2024:02:29 03:04:05", floatArrayOf(-33.875f, 151.25f))
        )
    }

    @Test fun longExposuresUseSecondsAndKeepMidnight() {
        assertEquals("0.5 s", formatPhotoInfo(exposure = 0.5).shutter)
        assertEquals(
            PhotoInfo(focal = "24.6 mm", aperture = "f/4", shutter = "2 s",
                date = "2025.12.01", time = "00:00:00"),
            formatPhotoInfo(focalLength = 24.56, fNumber = 4.0, exposure = 2.0,
                original = "2025:12:01 00:00:00")
        )
    }

    @Test fun invalidValuesDoNotInventCaptureDetails() {
        for (bad in listOf("0000:00:00 00:00:00", "2023:02:29 12:30:00", "unknown", "")) {
            assertEquals(PhotoInfo(), formatPhotoInfo(" ", Double.NaN, -1.0, 0.0,
                Double.POSITIVE_INFINITY, bad))
        }
        assertEquals(PhotoInfo(date = "2024.01.01"), formatPhotoInfo(original = "2024:01:01 24:00:00"))
        assertEquals(PhotoInfo(), formatPhotoInfo(exposure = Double.MIN_VALUE, sensitivity = 0.1))
    }

    @Test fun invalidOrMissingCoordinatesLeaveOtherFieldsIntact() {
        for (gps in listOf(floatArrayOf(), floatArrayOf(1f), floatArrayOf(0f, 0f),
            floatArrayOf(91f, 1f), floatArrayOf(1f, -181f), floatArrayOf(Float.NaN, 1f),
            floatArrayOf(1f, Float.POSITIVE_INFINITY))) {
            assertEquals(PhotoInfo(iso = "ISO 100"), formatPhotoInfo(sensitivity = 100.0, gps = gps))
        }
    }

    @Test fun aSingleZeroCoordinateAndRangeEndpointsAreValid() {
        assertEquals("0.00000, -180.00000", formatPhotoInfo(gps = floatArrayOf(0f, -180f)).location)
        assertEquals("90.00000, 0.00000", formatPhotoInfo(gps = floatArrayOf(90f, 0f)).location)
    }
}
