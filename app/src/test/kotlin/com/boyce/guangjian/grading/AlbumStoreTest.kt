package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AlbumStoreTest {
    @Test fun albumPermissionsAreLimitedToImagesAndEmbeddedLocation() {
        val location = "android.permission.ACCESS_MEDIA_LOCATION"
        val storage = "android.permission.READ_EXTERNAL_STORAGE"
        val images = "android.permission.READ_MEDIA_IMAGES"
        val selected = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        for (sdk in 29..32) assertEquals(setOf(storage, location), albumPermissions(sdk).toSet())
        assertEquals(setOf(images, location), albumPermissions(33).toSet())
        for (sdk in 34..37) assertEquals(setOf(images, selected, location), albumPermissions(sdk).toSet())
    }

    @Test fun identicalFoldersOnDifferentVolumesStaySeparate() {
        val primary = albumFolder("external_primary", "DCIM/Camera/", "42", "Camera")
        val card = albumFolder("1234-abcd", "DCIM/Camera/", "42", "Camera")
        assertNotEquals(primary.first, card.first)
        assertEquals("Camera", primary.second)
        assertEquals(primary.second, card.second)
    }

    @Test fun sameNameAndBucketDoNotMergeDifferentPaths() {
        val camera = albumFolder("external_primary", "DCIM/Camera/", "42", "Camera")
        val other = albumFolder("external_primary", "Pictures/Camera/", "42", "Camera")
        assertNotEquals(camera.first, other.first)
        assertEquals(camera, albumFolder("external_primary", "DCIM/Camera", null, "Camera"))
    }

    @Test fun missingPathUsesBucketWithinItsVolume() {
        val folder = albumFolder("external_primary", null, "-17", "照片")
        assertEquals("照片", folder.second)
        assertEquals(folder, albumFolder("external_primary", "", "-17", "照片"))
        assertNotEquals(folder.first, albumFolder("external_primary", null, "18", "照片").first)
        assertNotEquals(folder.first, albumFolder("1234-abcd", null, "-17", "照片").first)
    }

    @Test fun missingDirectoryNameStaysEmptyWithoutLosingIdentity() {
        val unnamed = albumFolder("external_primary", "DCIM/Camera/", null, null)
        assertEquals("", unnamed.second)
        assertEquals(unnamed.first, albumFolder("external_primary", "DCIM/Camera/", "42", "Camera").first)
        val unknown = albumFolder("external_primary", null, null, "  ")
        assertEquals("", unknown.second)
        assertTrue(unknown.first.isNotBlank())
        assertNotEquals(unknown.first, albumFolder("1234-abcd", null, null, null).first)
    }

    @Test fun displayNameFallbackCannotCollideWithBucketId() {
        val named = albumFolder("external_primary", null, null, "42")
        assertNotEquals(named.first, albumFolder("external_primary", null, null, "43").first)
        assertNotEquals(named.first, albumFolder("external_primary", null, "42", null).first)
    }
}
