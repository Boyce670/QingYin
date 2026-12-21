package com.boyce.guangjian.grading

import com.boyce.guangjian.R

internal data class BuiltInPreset(val title: Int, val edits: Edits)

// Override the frame defaults so only the chosen EXIF fields can appear.
private fun presetFields(vararg visible: StampField) =
    StampField.entries.associateWith { it in visible }

internal val builtInPresets: List<BuiltInPreset> = listOf(
    BuiltInPreset(
        R.string.preset_style_portrait,
        Edits(
            grade = Grade(
                stock = Stock.PORTRA, strength = 0.58f, exposure = 0.18f, warmth = 0.12f,
                contrast = -0.06f, saturation = -0.05f, highlights = -0.24f, shadows = 0.22f
            ),
            frame = Frame(Mat.SOLID, border = 8, color = 0xfff5ede4.toInt()),
            mark = Signature(
                caption = "Soft Light", lettering = Lettering.LORA, textSize = 94, placement = Placement.CENTER,
                ink = 0xff62483e.toInt(),
                fields = presetFields(StampField.CAMERA, StampField.FOCAL, StampField.APERTURE)
            )
        )
    ),
    BuiltInPreset(
        R.string.preset_style_landscape,
        Edits(
            grade = Grade(
                stock = Stock.EKTAR, strength = 0.62f, exposure = 0.06f, warmth = -0.04f,
                contrast = 0.07f, saturation = 0.12f, highlights = -0.32f, shadows = 0.28f
            ),
            frame = Frame(Mat.PALETTE, border = 4),
            mark = Signature(
                caption = "WANDER", lettering = Lettering.MONTSERRAT, textSize = 88, placement = Placement.LEFT,
                fields = presetFields(StampField.CAMERA, StampField.FOCAL, StampField.APERTURE,
                    StampField.SHUTTER)
            )
        )
    ),
    BuiltInPreset(
        R.string.preset_style_monochrome,
        Edits(
            grade = Grade(
                stock = Stock.TRIX, strength = 0.78f, exposure = 0.04f,
                contrast = 0.14f, saturation = -1f, highlights = -0.18f, shadows = 0.12f
            ),
            frame = Frame(Mat.GALLERY, border = 9),
            mark = Signature(
                caption = "Silver & Grain", lettering = Lettering.PLAYFAIR_DISPLAY, textSize = 110, placement = Placement.AUTO,
                fields = presetFields(StampField.CAMERA, StampField.FOCAL, StampField.ISO,
                    StampField.DATE)
            )
        )
    ),
    BuiltInPreset(
        R.string.preset_style_night,
        Edits(
            grade = Grade(
                stock = Stock.VISION, strength = 0.55f, exposure = 0.12f, warmth = -0.24f,
                contrast = 0.04f, saturation = 0.15f, highlights = -0.42f, shadows = 0.38f
            ),
            frame = Frame(Mat.CINEMA, border = 5),
            mark = Signature(
                caption = "AFTER HOURS", lettering = Lettering.SPACE_MONO, textSize = 90, placement = Placement.CENTER,
                ink = 0xffead4a8.toInt(),
                fields = presetFields(StampField.CAMERA, StampField.SHUTTER, StampField.ISO,
                    StampField.TIME)
            )
        )
    ),
    BuiltInPreset(
        R.string.preset_style_vintage,
        Edits(
            grade = Grade(
                stock = Stock.GOLD, strength = 0.74f, exposure = 0.10f, warmth = 0.32f,
                contrast = -0.14f, saturation = -0.12f, highlights = -0.14f, shadows = 0.16f
            ),
            frame = Frame(Mat.INSTANT, border = 6),
            mark = Signature(
                caption = "Dear Yesterday", lettering = Lettering.CAVEAT, textSize = 122, placement = Placement.RIGHT,
                ink = 0xff78462c.toInt(),
                fields = presetFields(StampField.CAMERA, StampField.DATE)
            )
        )
    ),
    BuiltInPreset(
        R.string.preset_style_film,
        Edits(
            grade = Grade(
                stock = Stock.FUJI, strength = 0.68f, exposure = 0.26f, warmth = -0.12f,
                contrast = -0.04f, saturation = -0.16f, highlights = -0.12f, shadows = 0.32f
            ),
            frame = Frame(Mat.FILM, border = 7),
            mark = Signature(
                caption = "SUMMER ROLL", lettering = Lettering.BEBAS_NEUE, textSize = 108, placement = Placement.LEFT,
                ink = 0xffece1c9.toInt(),
                fields = presetFields(StampField.CAMERA, StampField.FOCAL, StampField.APERTURE,
                    StampField.SHUTTER, StampField.ISO)
            )
        )
    )
)
