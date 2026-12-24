package com.boyce.guangjian.grading

import kotlin.test.*

class BatchEditorTest {
    private val crop = BatchCrop(CropBox(.1f, .15f, .8f, .85f), CropFormat.SQUARE)
    private val grade = Grade(Stock.GOLD, highlights = .24f)
    private val look = BatchRecipe(Edits(grade, Frame(Mat.WHITE), Signature(caption = "QingYin")), emptyMap())

    @Test fun styleSharesParametersButNeverFaceCoordinates() {
        val points = FloatArray(956) { if (it % 4 < 2) .4f else .6f }
        val mesh = checkNotNull(FaceMesh.fromPoints(points))
        val original = look.style.copy(portrait = Portrait(listOf(mesh), Beauty.Natural))
        val shared = original.sharedStyle()
        assertEquals(look.style, shared.copy(portrait = null))
        assertEquals(Beauty.Natural, shared.portrait?.settings)
        assertTrue(shared.portrait!!.faces.isEmpty())
        assertEquals(mesh, original.portrait!!.faces.single())
    }

    @Test fun editsApplyToCurrentExportOnly() {
        assertEquals(listOf(0, 1, 2), look.pending(3, null, emptySet()))
        assertTrue(BatchRecipe(Edits(), emptyMap()).pending(3, null, emptySet()).isEmpty())
    }

    @Test fun cropsApplyOnlyToIndividualPhotos() {
        val single = BatchRecipe(Edits(), mapOf(1 to crop))
        assertEquals(listOf(1), single.pending(3, null, emptySet()))
        val cropped = look.copy(crops = single.crops)
        assertEquals(listOf(1), cropped.pending(3, look, setOf(0, 1, 2)))
        assertEquals(listOf(1), look.pending(3, cropped, setOf(0, 1, 2)))
    }

    @Test fun retriesDoNotRepeatSuccessfulSaves() {
        assertEquals(listOf(1, 3), look.pending(4, look, setOf(0, 2)))
        assertTrue(look.pending(2, look, setOf(0, 1)).isEmpty())
        val changed = look.copy(style = look.style.copy(grade = grade.copy(exposure = 1f)))
        assertEquals(listOf(0, 1, 2), changed.pending(3, look, setOf(0, 1)))
    }

    @Test fun eachAutomaticMarkUsesItsOwnCameraAndDate() {
        val mark = Signature(autoBrand = true, fields = mapOf(StampField.DATE to true))
        val style = look.style.copy(mark = mark).sharedStyle()
        val nikon = PhotoInfo(make = "NIKON", date = "2026.12.20")
        val insta = PhotoInfo(make = "Insta360", date = "2026.12.23")
        assertTrue(style.mark.autoBrand)
        assertEquals("nikon", nikon.detectBrand()?.id)
        assertEquals("insta360", insta.detectBrand()?.id)
        for (info in listOf(nikon, insta, PhotoInfo())) {
            assertEquals(info.date, style.mark.value(StampField.DATE, style.frame.mat, info))
        }
    }

    @Test fun uneditedRawCanConvertToJpegWithoutDuplicatingUnchangedJpegs() {
        val unedited = BatchRecipe(Edits(), emptyMap())
        val raw = setOf(0, 2, 3)
        assertEquals(listOf(0, 2, 3), unedited.pending(4, null, emptySet(), raw))
        assertEquals(listOf(3), unedited.pending(4, unedited, setOf(0, 2), raw))
        assertTrue(unedited.pending(4, unedited, raw, raw).isEmpty())
        assertEquals(listOf(0, 1, 2, 3), look.pending(4, unedited, raw, raw))
    }
}
