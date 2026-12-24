package com.boyce.guangjian.grading

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import com.boyce.guangjian.R

internal enum class MarkTone(val label: Int) {
    AUTO(R.string.mark_auto), LIGHT(R.string.wm_light), DARK(R.string.wm_dark)
}
internal enum class MarkDensity(val label: Int) {
    MINIMAL(R.string.wm_minimal), STANDARD(R.string.wm_standard), FULL(R.string.wm_full)
}
internal enum class MarkGroup(val label: Int) {
    PICKS(R.string.wm_picks), SIMPLE(R.string.wm_simple), PRO(R.string.wm_pro),
    ART(R.string.wm_art), FILM(R.string.wm_film)
}

internal enum class MarkStyle(
    val label: Int, val group: MarkGroup, val frame: Frame, val font: Lettering,
    val scale: Int, val amount: MarkDensity, val captionRes: Int? = null,
    val align: Placement = Placement.AUTO, val branded: Boolean = false
) {
    MIST(R.string.wm_mist, MarkGroup.SIMPLE, Frame(Mat.BLUR, 12), Lettering.MONTSERRAT, 72, MarkDensity.STANDARD),
    PAPER(R.string.wm_paper, MarkGroup.ART, Frame(Mat.GALLERY, 5), Lettering.SERIF, 95, MarkDensity.MINIMAL, R.string.wm_caption_paper),
    RECORD(R.string.wm_record, MarkGroup.PRO, Frame(Mat.BLACK, 3), Lettering.SANS, 75, MarkDensity.FULL, branded = true),
    EDGE(R.string.wm_edge, MarkGroup.SIMPLE, Frame(), Lettering.MONTSERRAT, 68, MarkDensity.MINIMAL, align = Placement.RIGHT),
    WHITE(R.string.wm_white, MarkGroup.SIMPLE, Frame(Mat.WHITE, 4), Lettering.LORA, 73, MarkDensity.MINIMAL),
    GOLD(R.string.wm_gold, MarkGroup.PRO, Frame(Mat.BLACK, 6), Lettering.CINZEL, 80, MarkDensity.STANDARD, branded = true),
    ARCHIVE(R.string.wm_archive, MarkGroup.PRO, Frame(Mat.INFO, 4), Lettering.SPACE_MONO, 72, MarkDensity.FULL),
    SCRIPT(R.string.wm_script, MarkGroup.ART, Frame(Mat.WHITE, 7), Lettering.ALLURA, 133, MarkDensity.MINIMAL, R.string.wm_caption_script, Placement.RIGHT),
    JOURNEY(R.string.wm_journey, MarkGroup.ART, Frame(Mat.TONAL, 6), Lettering.KAI, 96, MarkDensity.MINIMAL, R.string.wm_caption_journey),
    DIARY(R.string.wm_diary, MarkGroup.FILM, Frame(Mat.FILM, 5), Lettering.SPACE_MONO, 76, MarkDensity.MINIMAL, align = Placement.RIGHT),
    INSTANT(R.string.wm_instant, MarkGroup.FILM, Frame(Mat.INSTANT, 6), Lettering.CAVEAT, 124, MarkDensity.MINIMAL, R.string.wm_caption_instant),
    MOVIE(R.string.wm_movie, MarkGroup.FILM, Frame(Mat.CINEMA, 5), Lettering.PLAYFAIR_DISPLAY, 95, MarkDensity.MINIMAL, R.string.wm_caption_movie);

    val columns get() = this in listOf(PAPER, RECORD, GOLD, ARCHIVE, JOURNEY)
    val dated get() = this == JOURNEY || this == DIARY || this == INSTANT

    // Resolve once when applying the template. Saved captions are user content, not resource IDs.
    fun signature(text: (Int) -> String): Signature = Signature(
        style = this, caption = captionRes?.let(text).orEmpty(), lettering = font, textSize = scale, placement = align,
        autoBrand = branded, tintLogo = branded
    ).withDensity(amount)
}

internal fun Signature.withDensity(level: MarkDensity): Signature {
    val fields = StampField.entries.associateWith {
        when (it) {
            StampField.CAMERA -> style?.dated != true || level != MarkDensity.MINIMAL
            StampField.FOCAL, StampField.APERTURE -> level != MarkDensity.MINIMAL
            StampField.SHUTTER, StampField.ISO -> level == MarkDensity.FULL
            StampField.DATE -> style?.dated == true
            StampField.TIME, StampField.LOCATION -> false
        }
    }
    return copy(density = level, fields = fields)
}

internal fun Edits.hasMarkContent(info: PhotoInfo) =
    mark.caption.isNotBlank() || mark.logo != null || (mark.autoBrand && info.detectBrand() != null) ||
        StampField.entries.any { mark.value(it, frame.mat, info).isNotBlank() }

internal fun Edits.useStyle(template: MarkStyle, pair: Boolean, text: (Int) -> String) = copy(
    frame = if (pair) template.frame else frame, mark = template.signature(text)
)

// Keep the template independent of the current camera. Decode only for the lifetime of this draw.
internal fun Bitmap.renderMark(edits: Edits, info: PhotoInfo, resources: Resources): Bitmap {
    val mark = edits.mark
    val brand = if (mark.autoBrand) info.detectBrand() else null
    val logo = brand?.decode(resources.assets, thumbnail = false)
    try {
        val resolved = if (logo == null) mark else mark.copy(logo = logo, brand = brand)
        return withFrame(edits.frame, info, resolved, resources.getFont(mark.lettering.font))
    } finally {
        logo?.recycle()
    }
}

internal data class MarkPalette(val paper: Int, val accent: Int)

// The muted paper follows the average photograph. The accent follows its most vivid hue group.
internal fun Bitmap.markPalette(): MarkPalette {
    val hsv = FloatArray(3)
    val votes = FloatArray(12)
    var red = 0
    var green = 0
    var blue = 0
    for (y in 0..15) for (x in 0..15) {
        val c = getPixel((2*x+1)*width/32, (2*y+1)*height/32)
        red += Color.red(c)
        green += Color.green(c)
        blue += Color.blue(c)
        Color.colorToHSV(c, hsv)
        votes[(hsv[0] / 30).toInt().coerceIn(0, 11)] += hsv[1] * hsv[1] * hsv[2]
    }
    val hue = votes.indices.maxBy { votes[it] }
    val accent = if (votes[hue] < 1f) 0xff9f8764.toInt()
        else Color.HSVToColor(floatArrayOf(hue * 30f + 15f, .58f, .75f))
    return MarkPalette(Color.rgb(219 + red/2048, 219 + green/2048, 219 + blue/2048), accent)
}
