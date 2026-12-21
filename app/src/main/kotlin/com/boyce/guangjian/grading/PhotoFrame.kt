package com.boyce.guangjian.grading

import android.graphics.*
import com.boyce.guangjian.R
import kotlin.math.roundToInt

internal enum class Mat(val title: Int) {
    NONE(R.string.grade_plain), BLUR(R.string.grade_blur), SOLID(R.string.grade_solid),
    PALETTE(R.string.grade_palette), CINEMA(R.string.grade_cinema), CALENDAR(R.string.grade_calendar),
    GALLERY(R.string.grade_gallery), WHITE(R.string.grade_white), BLACK(R.string.grade_black),
    INSTANT(R.string.grade_instant), FILM(R.string.grade_strip), INFO(R.string.grade_details), TONAL(R.string.wm_tonal);

    val hasExif get() = when (this) {
        INFO, BLUR, SOLID, PALETTE, CINEMA, CALENDAR, GALLERY -> true
        else -> false
    }
}

internal data class Frame(val mat: Mat = Mat.NONE, val border: Int = 6, val color: Int = 0xff34383b.toInt()) {
    fun bounds(w: Int, h: Int, caption: Int = 0): FrameBounds {
        if (mat == Mat.NONE) return FrameBounds(w, h, 0)
        val edge = minOf(w, h)
        val margin = (edge * border.coerceIn(2, 16) / 100f).roundToInt().coerceAtLeast(1)
        val extra = when (mat) {
            Mat.INSTANT -> 0.16f
            Mat.INFO, Mat.PALETTE, Mat.GALLERY -> 0.10f
            Mat.CALENDAR -> .13f
            Mat.CINEMA -> .08f
            else -> 0f
        }
        val top = if (mat == Mat.BLUR || mat == Mat.SOLID) (margin * .5f).roundToInt().coerceAtLeast(1) else margin
        val bottom = maxOf(top + (edge * extra).roundToInt(), caption + if (mat == Mat.FILM) margin else 0)
        return FrameBounds(w + 2 * margin, h + top + bottom, margin, top)
    }
}
internal data class FrameBounds(val width: Int, val height: Int, val margin: Int, val top: Int = margin)

internal enum class StampField(val title: Int, val read: (PhotoInfo) -> String) {
    CAMERA(R.string.stamp_camera, PhotoInfo::camera),
    FOCAL(R.string.stamp_focal, PhotoInfo::focal),
    APERTURE(R.string.stamp_aperture, PhotoInfo::aperture),
    SHUTTER(R.string.stamp_shutter, PhotoInfo::shutter),
    ISO(R.string.stamp_iso, PhotoInfo::iso),
    DATE(R.string.stamp_date, PhotoInfo::date),
    TIME(R.string.stamp_time, PhotoInfo::time),
    LOCATION(R.string.stamp_location, PhotoInfo::location);

    fun defaultFor(style: Mat): Boolean = when (this) {
        DATE -> style == Mat.CALENDAR
        TIME, LOCATION -> false
        else -> style.hasExif
    }
}

internal enum class Lettering(val title: Int, val font: Int, val latin: Boolean = false) {
    SANS(R.string.grade_sans, R.font.ibm_plex_sans_semibold),
    SERIF(R.string.grade_serif, R.font.noto_serif_sc),
    KAI(R.string.grade_kai, R.font.pw_wenkai),
    BRUSH(R.string.grade_brush, R.font.ma_shan_zheng),
    PLAY(R.string.grade_play, R.font.zcool_kuaile),
    LONGCANG(R.string.font_longcang, R.font.longcang),
    SMILEYSANS(R.string.font_smileysans, R.font.smileysans),
    LIU_JIAN_MAO_CAO(R.string.font_liu_jian_mao_cao, R.font.liu_jian_mao_cao),
    ZHI_MANG_XING(R.string.font_zhi_mang_xing, R.font.zhi_mang_xing),
    GREAT_VIBES(R.string.font_great_vibes, R.font.great_vibes, latin = true),
    PACIFICO(R.string.font_pacifico, R.font.pacifico, latin = true),
    PLAYFAIR_DISPLAY(R.string.font_playfair_display, R.font.playfair_display, latin = true),
    SPACE_MONO(R.string.font_space_mono, R.font.space_mono, latin = true),
    CAVEAT(R.string.font_caveat, R.font.caveat, latin = true),
    MONTSERRAT(R.string.font_montserrat, R.font.montserrat, latin = true),
    LORA(R.string.font_lora, R.font.lora, latin = true),
    BEBAS_NEUE(R.string.font_bebas_neue, R.font.bebas_neue, latin = true),
    ALLURA(R.string.font_allura, R.font.allura, latin = true),
    CINZEL(R.string.font_cinzel, R.font.cinzel, latin = true),
    JOSEFIN_SANS(R.string.font_josefin_sans, R.font.josefin_sans, latin = true),
    SACRAMENTO(R.string.font_sacramento, R.font.sacramento, latin = true),
    ANTON(R.string.font_anton, R.font.anton, latin = true)
}

internal enum class Placement(val title: Int, val fraction: Float) {
    AUTO(R.string.mark_auto, .5f), LEFT(R.string.grade_left, 0f), CENTER(R.string.grade_center, .5f), RIGHT(R.string.grade_right, 1f)
}

internal data class Signature(
    val logo: Bitmap? = null,
    val caption: String = "",
    val lettering: Lettering = Lettering.SANS,
    val textSize: Int = 100,
    val ink: Int? = null,
    val outlined: Boolean = false,
    val outlineInk: Int? = null,
    val outlinePercent: Int = 4,
    val logoSize: Int = 100,
    val tintLogo: Boolean = false,
    val placement: Placement = Placement.AUTO,
    val fields: Map<StampField, Boolean> = emptyMap(),
    val brand: Brand? = null,
    val style: MarkStyle? = null,
    val autoBrand: Boolean = false,
    val tone: MarkTone = MarkTone.AUTO,
    val density: MarkDensity? = null
) {
    // The visible outer stroke is expressed in percent of the actual fitted type size.
    fun strokeRadius(size: Float) = if (outlined) size * outlinePercent.coerceIn(1, 12) / 100f else 0f

    fun requested(field: StampField, style: Mat) = fields[field] ?: field.defaultFor(style)

    fun value(field: StampField, style: Mat, info: PhotoInfo): String =
        if (requested(field, style)) field.read(info) else ""

    fun toggle(field: StampField, style: Mat, info: PhotoInfo): Signature? {
        if (field.read(info).isBlank()) return null
        return copy(density = null, fields = fields + (field to !requested(field, style)))
    }
}

internal fun Signature.textColor(frame: Frame): Int = ink ?: when (tone) {
    MarkTone.LIGHT -> 0xfffaf9f6.toInt()
    MarkTone.DARK -> 0xff202321.toInt()
    MarkTone.AUTO -> when (frame.mat) {
    Mat.NONE, Mat.BLUR, Mat.BLACK, Mat.CINEMA, Mat.FILM -> Color.WHITE
    Mat.SOLID -> if (Color.luminance(frame.color) < .18f) Color.WHITE else 0xff191919.toInt()
    else -> 0xff191919.toInt()
    }
}

internal fun Signature.strokeColor(frame: Frame): Int = outlineInk ?:
    if (Color.luminance(textColor(frame)) > .18f) Color.BLACK else Color.WHITE

// Single-pass filtering skips thin strokes when a 1200px logo is drawn at caption size.
// Step down with bilinear filtering and keep the original untouched for ZIP and export.
private fun drawLogo(canvas: Canvas, source: Bitmap, bounds: RectF, filter: ColorFilter?) {
    var image = source
    try {
        while (image.width > maxOf(2f, bounds.width() * 2) && image.height > maxOf(2f, bounds.height() * 2)) {
            val half = Bitmap.createScaledBitmap(image, image.width / 2, image.height / 2, true)
            if (image !== source) image.recycle()
            image = half
        }
        canvas.drawBitmap(image, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = filter
        })
    } finally {
        if (image !== source) image.recycle()
    }
}

// Compute the required height before allocating the full-size output bitmap.
private class CaptionLayout(
    private val mark: Signature, private val info: PhotoInfo, frame: Frame,
    private val edge: Float, private val width: Float, face: Typeface
) {
    private val style = frame.mat
    private val design = mark.style
    private val overlay = style == Mat.NONE
    private val shadow = overlay || style == Mat.BLUR
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = mark.textColor(frame)
        typeface = face
        textSize = edge * .034f * mark.textSize / 100
        if (design == null && shadow && !mark.outlined) setShadowLayer(edge * .006f, 0f, edge * .002f, 0xb0000000.toInt())
    }
    private val detailPaint = Paint(paint).apply {
        typeface = if (design == MarkStyle.ARCHIVE) Typeface.MONOSPACE else Typeface.DEFAULT
        textSize = if (design == null) textSize * .72f else edge * .021f * (mark.textSize / design.scale.toFloat())
    }
    private fun selected(vararg fields: StampField) = fields.map { mark.value(it, style, info) }
        .filter(String::isNotBlank).joinToString("   ")
    private val camera = selected(StampField.CAMERA)
    private val optics = selected(StampField.FOCAL, StampField.APERTURE, StampField.SHUTTER, StampField.ISO)
    private val stamp = if (style == Mat.CALENDAR) selected(StampField.TIME)
        else selected(StampField.DATE, StampField.TIME)
    private val location = selected(StampField.LOCATION)
    private val separate = design?.columns == true && mark.caption.isNotBlank()
    private val caption = mark.caption.trim().ifBlank { camera }
    private val inline = design == MarkStyle.MIST && mark.caption.isBlank() &&
        paint.measureText("$caption   ·   $optics") < width * .82f
    private val title = when {
        inline -> listOf(caption, optics).filter(String::isNotBlank).joinToString("   ·   ")
        design == MarkStyle.DIARY && caption.isEmpty() -> stamp
        else -> caption
    }
    private val detail = if (inline) "" else optics
    private val dateTime = if (design == MarkStyle.DIARY && caption.isEmpty()) "" else stamp
    private val metadata = listOf(if (separate) camera else "", detail, dateTime, location).filter(String::isNotBlank)
    private val logo = mark.logo
    private val ratio = if (logo == null) 0f else logo.width.toFloat() / logo.height
    private val padding = if (overlay) edge * .04f else 0f
    private val available = width - 2 * padding
    // The PNG includes its optical padding. Every logo uses the same rule.
    // Measure at a fixed em so resizing the preview doesn't change proportions.
    private fun fittedHeight(text: String, brush: Paint): Float {
        val bounds = Rect()
        Paint(brush).apply { textSize = 256f }.getTextBounds(text, 0, text.length, bounds)
        val inkHeight = if (bounds.isEmpty) brush.textSize else bounds.height() * brush.textSize / 256f
        return minOf(inkHeight * mark.logoSize / 100f, available * .46f / ratio)
    }

    private val preferredH = when {
        logo == null -> 0f
        title.isNotBlank() -> fittedHeight(title, paint)
        else -> {
            val metadata = metadata.firstOrNull()
            if (metadata != null) fittedHeight(metadata, detailPaint)
            else minOf(edge * .05f * mark.logoSize / 100, available * .46f / ratio)
        }
    }
    private val gap = if (logo == null || title.isEmpty()) 0f else paint.textSize * .44f
    private val strokeColor = if (mark.outlined) mark.strokeColor(frame) else null

    // Allow for script flourishes and the stroke on both sides, including with long captions.
    private inner class Line(val text: String, val fill: Paint, space: Float) {
        private val bounds = Rect()
        private val empty = text.isEmpty()

        init {
            if (!empty) {
                fill.getTextBounds(text, 0, text.length, bounds)
                val span = maxOf(fill.measureText(text), bounds.right.toFloat()) - minOf(0, bounds.left) +
                    mark.strokeRadius(fill.textSize) * 2
                if (span > space) {
                    fill.textSize *= space / span
                    fill.getTextBounds(text, 0, text.length, bounds)
                }
            }
        }

        private val radius = mark.strokeRadius(fill.textSize)
        private val inset = radius - minOf(0, bounds.left)
        private val ascent = minOf(fill.ascent(), bounds.top.toFloat()) - radius
        val width = if (empty) 0f else maxOf(fill.measureText(text), bounds.right.toFloat()) + inset + radius
        val height = if (empty) 0f else maxOf(fill.descent(), bounds.bottom.toFloat()) + radius - ascent

        val inkOffset get() = bounds.exactCenterY() - ascent - height / 2

        fun draw(canvas: Canvas, left: Float, top: Float) {
            if (empty) return
            val x = left + inset
            val baseline = top - ascent
            strokeColor?.let { ink ->
                val outline = Paint(fill).apply {
                    this.style = Paint.Style.STROKE
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = radius * 2
                    color = ink
                }
                canvas.drawText(text, x, baseline, outline)
            }
            canvas.drawText(text, x, baseline, fill)
        }
    }

    // Use two columns only when there is real room for an identity and at least two metadata rows.
    private val lineGap = edge * .007f
    private val cameraLine = if (!separate && mark.caption.isNotBlank()) camera else ""
    private val stackedLogo = logo != null &&
        paint.measureText(title) > (available - preferredH * ratio - gap) * 1.12f
    private val headingWidth = if (stackedLogo) available else available - preferredH * ratio - gap
    private val titles = wrapTitle()
    private val titlePaint = Paint(paint).apply {
        val widest = titles.maxOfOrNull { measureText(it) } ?: 0f
        if (widest > headingWidth) textSize *= headingWidth / widest
    }
    private val headings = titles.map { Line(it, Paint(titlePaint), headingWidth) }
    private val logoH = when {
        logo == null -> 0f
        stackedLogo && cameraLine.isNotEmpty() -> fittedHeight(cameraLine, detailPaint)
        headings.size == 1 -> minOf(preferredH, fittedHeight(title, headings.first().fill))
        else -> preferredH
    }
    private val logoW = logoH * ratio
    private val split = mark.placement == Placement.AUTO && !stackedLogo &&
        (if (design == null) available >= edge * 1.26f && metadata.size > 1
        else design.columns && metadata.isNotEmpty()) &&
        (title.isNotEmpty() || logo != null) &&
        logoW + gap + paint.measureText(title) <= available * .46f &&
        detailPaint.measureText(cameraLine) <= available * .46f &&
        metadata.all { detailPaint.measureText(it) <= available * .50f }
    private val metadataWidth = if (split) available * .5f else available

    // Prefer word and CJK boundaries. For an unbroken string only split at character boundaries.
    private fun wrapTitle(): List<String> {
        if (title.isBlank()) return emptyList()
        val measured = paint.measureText(title)
        if (measured <= headingWidth * 1.12f) return listOf(title)
        val locale = java.util.Locale.CHINA
        val words = java.text.BreakIterator.getLineInstance(locale).apply { setText(title) }
        val chars = java.text.BreakIterator.getCharacterInstance(locale).apply { setText(title) }
        val rows = kotlin.math.ceil(measured / headingWidth).toInt().coerceIn(2, 3)
        val parts = mutableListOf<String>()
        var start = 0
        for (n in rows downTo 2) {
            val target = paint.measureText(title, start, title.length) / n
            var best = -1
            var score = Float.MAX_VALUE
            var end = chars.following(start)
            while (end in 1 until title.length) {
                val width = paint.measureText(title, start, end)
                val penalty = if (words.isBoundary(end)) 0f else target * .26f
                val diff = kotlin.math.abs(width - target) + penalty
                if (diff < score) {
                    score = diff
                    best = end
                }
                if (width > target * 1.5f) break
                end = chars.next()
            }
            if (best <= start) break
            parts.add(title.substring(start, best).trim())
            start = best
        }
        parts.add(title.substring(start).trim())
        return parts.filter(String::isNotBlank)
    }

    private val modelRow = if (cameraLine.isNotBlank()) Line(cameraLine, Paint(detailPaint),
        if (stackedLogo) available - logoW - gap else available) else null
    private val rows = metadata
        .map { Line(it, Paint(detailPaint), metadataWidth) }
    private fun blockHeight(lines: List<Line>) = lines.fold(0f) { h, row -> appendHeight(h, row.height) }
    private fun appendHeight(a: Float, b: Float) = a + b + if (a > 0 && b > 0) lineGap else 0f
    private val headingH = blockHeight(headings)
    private val brandHeight = maxOf(logoH, modelRow?.height ?: 0f)
    private val identityH = if (stackedLogo) appendHeight(headingH, brandHeight)
        else appendHeight(maxOf(logoH, headingH), modelRow?.height ?: 0f)
    private val dataH = blockHeight(rows)
    private val content = if (split) maxOf(identityH, dataH) else appendHeight(identityH, dataH)
    val height = if (content == 0f) 0 else (content + edge * .053f).roundToInt().coerceAtLeast(1)

    fun draw(canvas: Canvas, backdrop: Bitmap, left: Float, center: Float, palette: MarkPalette?) {
        if (height == 0) return
        val origin = left + padding
        val alignment = if (split) 0f else mark.placement.fraction
        val widest = headings.maxOfOrNull { it.width } ?: 0f
        val nextToLogo = if (stackedLogo) modelRow?.width ?: 0f else widest
        val groupGap = if (nextToLogo > 0f) gap else 0f
        val x = origin + (available - logoW - groupGap - nextToLogo) * alignment
        val identityTop = center - (if (split) identityH else content) / 2
        val y = if (stackedLogo) identityTop + identityH - brandHeight / 2
            else identityTop + maxOf(logoH, headingH) / 2
        val peer = if (stackedLogo) modelRow else headings.singleOrNull()
        val room = ((peer?.height ?: 0f) - logoH).coerceAtLeast(0f) / 2
        val logoY = y + if (peer != null) peer.inkOffset.coerceIn(-room, room) else 0f
        val blockRight = x + logoW + groupGap + nextToLogo
        if (mark.ink == null && (design != null || mark.tone != MarkTone.AUTO)) {
            val region = RectF(if (split || rows.isNotEmpty()) origin else x, center - content/2,
                if (split || rows.isNotEmpty()) origin + available else blockRight, center + content/2)
            val dark = backdrop.darkUnder(region)
            val forced = mark.tone != MarkTone.AUTO
            val primary = when {
                forced -> paint.color
                design == MarkStyle.DIARY -> if (dark) 0xffffaa60.toInt() else 0xff9c4410.toInt()
                design == MarkStyle.GOLD -> if (dark) 0xffedd6a7.toInt() else 0xff72551f.toInt()
                dark -> 0xfffafaf8.toInt()
                else -> 0xff202326.toInt()
            }
            paint.color = primary
            val secondary = if (forced) primary else if (dark) 0xffd9dcde.toInt() else 0xff505455.toInt()
            fun Line.recolor(ink: Int) {
                fill.color = ink
                val lowContrast = forced && (dark == (mark.tone == MarkTone.DARK))
                if (lowContrast && !mark.outlined) fill.setShadowLayer(edge*.0035f, 0f, 0f,
                    if (dark) 0xccffffff.toInt() else 0xb0000000.toInt())
                else if (shadow && !mark.outlined) fill.setShadowLayer(edge*.0028f, 0f, edge*.0007f,
                    if (dark) 0x77000000 else 0x99ffffff.toInt())
            }
            headings.forEach { it.recolor(primary) }
            modelRow?.recolor(secondary)
            rows.forEach { it.recolor(if (shadow || headings.isEmpty()) primary else secondary) }
        }
        if (split && design != null && (design == MarkStyle.PAPER || design == MarkStyle.GOLD ||
                    design == MarkStyle.JOURNEY)) {
            val accent = if (design == MarkStyle.GOLD) 0xffc4a36c.toInt() else palette?.accent ?: paint.color
            val start = blockRight + edge * .02f
            val finish = minOf(start + edge * .036f, origin + available - (rows.maxOfOrNull { it.width } ?: 0f) - edge*.018f)
            if (finish > start) canvas.drawLine(start, y, finish, y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                strokeWidth = maxOf(1f, edge*.0018f)
            })
        }
        if (logo != null) {
            val bounds = RectF(x, logoY - logoH/2, x + logoW, logoY + logoH/2)
            val tint = if (mark.tintLogo) paint.color else null
            val dark = tint == null && mark.brand != null && !mark.brand.monochrome && backdrop.darkUnder(bounds)
            drawLogo(canvas, logo, bounds, mark.brand.logoFilter(dark, tint))
        }
        var top = if (stackedLogo) identityTop else y - headingH / 2
        val headingLeft = if (stackedLogo) origin + (available - widest) * alignment else x + logoW + gap
        for (row in headings) {
            row.draw(canvas, headingLeft + (widest - row.width) * alignment, top)
            top += row.height + lineGap
        }
        modelRow?.let {
            if (stackedLogo) it.draw(canvas, x + logoW + gap, y - it.height / 2)
            else it.draw(canvas, origin + (available - it.width) * alignment, identityTop + identityH - it.height)
        }
        top = if (split) center - dataH / 2 else center + content / 2 - dataH
        for (row in rows) {
            row.draw(canvas, origin + (available - row.width) * (if (split) 1f else alignment), top)
            top += row.height + lineGap
        }
    }
}

/** Preview and export use the same renderer. Only the blurred background is center-cropped. */
internal fun Bitmap.withFrame(frame: Frame, info: PhotoInfo,
                              mark: Signature = Signature(), face: Typeface = Typeface.DEFAULT_BOLD): Bitmap {
    val style = frame.mat
    val edge = minOf(width, height).toFloat()
    val date = mark.value(StampField.DATE, style, info)
    val start = when (style) {
        Mat.CALENDAR -> if (date.isEmpty()) edge * .05f else edge * .26f
        Mat.CINEMA -> width * .16f
        else -> 0f
    }
    val end = when (style) {
        Mat.PALETTE -> edge * .37f
        Mat.CINEMA -> width * .16f
        else -> 0f
    }
    val palette = if (style == Mat.TONAL || mark.style == MarkStyle.PAPER || mark.style == MarkStyle.JOURNEY)
        markPalette() else null
    val caption = CaptionLayout(mark, info, frame, edge, width - start - end, face)
    if (style == Mat.NONE && caption.height == 0) return this
    val bounds = frame.bounds(width, height, caption.height)
    val m = bounds.margin.toFloat()
    val top = bounds.top.toFloat()
    val out = Bitmap.createBitmap(bounds.width, bounds.height, Bitmap.Config.ARGB_8888)
    out.density = Bitmap.DENSITY_NONE
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val box = RectF(m, top, m + width, top + height)
    if (style == Mat.BLUR || style == Mat.SOLID) {
        val radius = edge * .032f
        BlurBackdrop.drawBlurredBackground(canvas, this, paint, box, radius, edge.toInt(), frame.color.takeIf { style == Mat.SOLID })
        paint.shader = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setTranslate(m, top) })
        }
        canvas.drawRoundRect(box, radius, radius, paint)
    } else {
        canvas.drawColor(when (style) {
            Mat.NONE -> Color.TRANSPARENT
            Mat.BLACK -> Color.BLACK
            Mat.TONAL -> checkNotNull(palette).paper
            Mat.CINEMA -> 0xff121212.toInt()
            Mat.GALLERY, Mat.CALENDAR -> 0xfff9f7f2.toInt()
            Mat.FILM -> 0xff191815.toInt()
            Mat.INSTANT -> 0xfffaf5e8.toInt()
            else -> Color.WHITE
        })
        canvas.drawBitmap(this, null, box, paint)
    }
    if (style == Mat.FILM) {
        paint.color = 0xffece1c9.toInt()
        val n = (width / maxOf(1f, m * .95f)).roundToInt().coerceIn(6, 80)
        val step = width.toFloat() / n
        val hw = minOf(step * .24f, m * .32f)
        for (i in 0 until n) {
            val x = m + (i + .5f) * step
            for (y in floatArrayOf(m * .5f, out.height - m * .5f)) {
                canvas.drawRoundRect(x - hw, y - m*.21f, x + hw, y + m*.21f, hw*.27f, hw*.27f, paint)
            }
        }
    }
    val center = if (style == Mat.NONE) height - caption.height / 2f - edge * .012f
        else (box.bottom + out.height - (if (style == Mat.FILM) m else 0f)) / 2
    val bottom = bounds.height - bounds.top - height
    // Card layouts adapted from photo_watermark/WatermarkRenderer (MIT).
    when (style) {
        Mat.PALETTE -> PhotoPalette.drawPalette(canvas, out, bounds.margin, width, height, bottom)
        Mat.GALLERY -> PhotoPalette.drawMatLine(canvas, box, bounds.margin, bottom, edge.toInt(), false)
        Mat.CINEMA -> {
            paint.color = 0xffc5a160.toInt()
            paint.strokeWidth = maxOf(1f, edge * .002f)
            canvas.drawLine(m + width * .045f, center, m + width * .14f, center, paint)
            canvas.drawLine(m + width * .86f, center, m + width * .955f, center, paint)
        }
        Mat.CALENDAR -> {
            paint.color = 0xffb43e2e.toInt()
            if (date.isNotEmpty()) {
                paint.textAlign = Paint.Align.CENTER
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = edge * .085f
                canvas.drawText(date.takeLast(2), m + edge * .11f, center + edge * .008f, paint)
                paint.color = 0xff403931.toInt()
                paint.typeface = Typeface.MONOSPACE
                paint.textSize = edge * .032f
                canvas.drawText(date.take(7), m + edge * .11f, center + edge * .058f, paint)
                paint.color = 0x55403831
            }
            paint.strokeWidth = maxOf(1f, edge * if (date.isEmpty()) .007f else .002f)
            val x = m + start - edge * .025f
            canvas.drawLine(x, center - bottom * .31f, x, center + bottom * .31f, paint)
        }
        else -> Unit
    }
    caption.draw(canvas, out, m + start, center, palette)
    out.setHasAlpha(style == Mat.NONE && hasAlpha())
    return out
}
