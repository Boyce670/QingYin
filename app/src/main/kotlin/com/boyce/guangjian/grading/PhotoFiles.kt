package com.boyce.guangjian.grading

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.roundToInt

// Use the same normalized crop on the oriented preview and full-resolution image.
internal fun CropBox.pixels(width: Int, height: Int): Rect {
    val x = (left * width).roundToInt().coerceIn(0, width - 1)
    val y = (top * height).roundToInt().coerceIn(0, height - 1)
    return Rect(x, y, (right * width).roundToInt().coerceIn(x + 1, width),
        (bottom * height).roundToInt().coerceIn(y + 1, height))
}

/** Called on a worker. ImageDecoder applies EXIF orientation before handing out pixels. */
internal fun Context.decodePhoto(uri: Uri, preview: Boolean, crop: CropBox? = null, previewEdge: Int = 1200,
                                 onSize: ((Int, Int) -> Unit)? = null): Bitmap {
    if (isRawPhoto(uri)) {
        try {
            return withRawFile(uri) { RawDecoder.decode(it, preview, crop, previewEdge, onSize) }
        } catch (failure: LinkageError) {
            throw java.io.IOException("RAW decoder unavailable", failure)
        }
    }
    val source = if (uri.scheme == "file") ImageDecoder.createSource(File(requireNotNull(uri.path)))
                 else ImageDecoder.createSource(contentResolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val (w, h) = info.size.run { width to height }
        onSize?.invoke(w, h)
        val edge = maxOf(w, h)
        if (preview && edge > previewEdge) {
            val scale = previewEdge.toDouble() / edge
            val width = maxOf(1, (w * scale).roundToInt())
            val height = maxOf(1, (h * scale).roundToInt())
            decoder.setTargetSize(width, height)
            if (crop != null) decoder.setCrop(crop.pixels(width, height))
        } else if (!preview && w.toLong() * h > 64_000_000L) {
            throw PhotoTooLarge()
        } else if (crop != null) decoder.setCrop(crop.pixels(w, h))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = true
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }.also {
        it.density = Bitmap.DENSITY_NONE
        // The output is SDR. The source gain map no longer describes the edited pixels.
        if (android.os.Build.VERSION.SDK_INT >= 34 && it.hasGainmap()) it.setGainmap(null)
    }
}

internal class PhotoTooLarge : Exception()

// Full-resolution export edits a fresh decode in place. Only a strip crosses into the Java heap.
internal suspend fun Bitmap.render(grade: PhotoGrade) {
    val stock = grade.stock
    if (stock == null) renderStrips(grade, null)
    else checkNotNull(grade.films).render(stock) { renderStrips(grade, it) }
}

private suspend fun Bitmap.renderStrips(grade: PhotoGrade, film: FilmPass?) {
    val rows = (262144 / width).coerceIn(1, height)
    val buffer = IntArray(width * rows)
    val mapped = if (film == null) null else IntArray(buffer.size)
    for (y in 0 until height step rows) {
        currentCoroutineContext().ensureActive()
        val n = minOf(rows, height - y)
        getPixels(buffer, 0, width, 0, y, width, n)
        grade.apply(buffer, width, n, film, mapped)
        setPixels(buffer, 0, width, 0, y, width, n)
    }
}

internal suspend fun Context.renderPhoto(uri: Uri, settings: Edits, grade: PhotoGrade,
    info: PhotoInfo, crop: CropBox?, previewEdge: Int? = null): Bitmap {
    val original = if (previewEdge == null) decodePhoto(uri, preview = false, crop = crop)
        else decodePhoto(uri, preview = true, crop = crop, previewEdge = previewEdge)
    val photo = try {
        settings.portrait?.let { original.retouch(it, crop) }
        if (settings.grade != Grade()) original.render(grade)
        currentCoroutineContext().ensureActive()
        original.renderMark(settings, info, resources)
    } catch (failure: Throwable) {
        original.recycle()
        throw failure
    }
    if (photo !== original) original.recycle()
    return photo
}

internal suspend fun Context.savePhoto(
    uri: Uri, settings: Edits, grade: PhotoGrade, info: PhotoInfo, crop: CropBox? = null,
    forceJpeg: Boolean = false
): String {
    val photo = renderPhoto(uri, settings, grade, info, crop)
    try {
        // Camera batches always finish as JPG; keep transparency in unrelated single-image edits.
        if (forceJpeg && photo.hasAlpha()) {
            android.graphics.Canvas(photo).drawColor(android.graphics.Color.WHITE, android.graphics.PorterDuff.Mode.DST_OVER)
        }
        val alpha = !forceJpeg && photo.hasAlpha()
        val name = "QingYin_${System.currentTimeMillis()}." + if (alpha) "png" else "jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, if (alpha) "image/png" else "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/QingYin")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val dest = checkNotNull(contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        var published = false
        try {
            checkNotNull(contentResolver.openOutputStream(dest)).use {
                check(photo.compress(if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 96, it))
            }
            currentCoroutineContext().ensureActive()
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            check(contentResolver.update(dest, values, null, null) == 1)
            published = true
            return "${photo.width} × ${photo.height}"
        } finally {
            if (!published) runCatching { contentResolver.delete(dest, null, null) }
        }
    } finally {
        photo.recycle()
    }
}
