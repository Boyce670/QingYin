package com.boyce.guangjian.grading

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.roundToInt

internal data class PhotoInfo(
    val camera: String = "",
    val focal: String = "",
    val aperture: String = "",
    val shutter: String = "",
    val iso: String = "",
    val date: String = "",
    val time: String = "",
    val location: String = "",
    val make: String = ""
)

private fun Context.readPhotoExif(uri: Uri): ExifInterface? = try {
    if (uri.scheme == "file") ExifInterface(requireNotNull(uri.path))
    else contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
} catch (_: Exception) {
    null
}

internal fun Context.photoInfo(uri: Uri): PhotoInfo {
    // If Android redacts location, keep the other fields from the accessible copy.
    val original = if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
        readPhotoExif(MediaStore.setRequireOriginal(uri))
    } else null
    val exif = original ?: readPhotoExif(uri) ?: return PhotoInfo()
    fun number(tag: String) = exif.getAttributeDouble(tag, Double.NaN)
    val gps = try {
        FloatArray(2).takeIf { exif.getLatLong(it) }
    } catch (_: RuntimeException) {
        null
    }
    return formatPhotoInfo(
        model = exif.getAttribute(ExifInterface.TAG_MODEL),
        focalLength = number(ExifInterface.TAG_FOCAL_LENGTH),
        fNumber = number(ExifInterface.TAG_F_NUMBER),
        exposure = number(ExifInterface.TAG_EXPOSURE_TIME),
        sensitivity = number(ExifInterface.TAG_ISO_SPEED_RATINGS),
        original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
        gps = gps,
        make = exif.getAttribute(ExifInterface.TAG_MAKE)
    )
}

private val exifDate = DateTimeFormatter.ofPattern("uuuu:MM:dd", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
private val exifTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)

internal fun formatPhotoInfo(
    model: String? = null,
    focalLength: Double? = null,
    fNumber: Double? = null,
    exposure: Double? = null,
    sensitivity: Double? = null,
    original: String? = null,
    gps: FloatArray? = null,
    make: String? = null
): PhotoInfo {
    fun Double?.positive() = this?.takeIf { it.isFinite() && it > 0.0 }
    fun format(value: Double) = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

    val stamp = original.orEmpty().trim()
    val date = try {
        LocalDate.parse(stamp.substringBefore(' '), exifDate)
            .takeIf { it.year in 1..9999 }?.format(exifDate)?.replace(':', '.').orEmpty()
    } catch (_: DateTimeParseException) { "" }
    val time = if (date.isEmpty() || ' ' !in stamp) "" else try {
        LocalTime.parse(stamp.substringAfter(' '), exifTime).format(exifTime)
    } catch (_: DateTimeParseException) { "" }

    val location = gps?.takeIf { it.size == 2 }?.let { (lat, lon) ->
        if (lat in -90f..90f && lon in -180f..180f && (lat != 0f || lon != 0f)) {
            String.format(Locale.ROOT, "%.5f, %.5f", lat, lon)
        } else null
    }.orEmpty()

    return PhotoInfo(
        camera = model?.trim()?.take(50).orEmpty(),
        focal = focalLength.positive()?.let { format(it) + " mm" }.orEmpty(),
        aperture = fNumber.positive()?.let { "f/" + format(it) }.orEmpty(),
        shutter = exposure.positive()?.let {
            if (it >= 0.5) format(it) + " s"
            else (1.0 / it).takeIf { denominator -> denominator <= Int.MAX_VALUE }
                ?.let { denominator -> "1/${denominator.roundToInt()} s" }
        }.orEmpty(),
        iso = sensitivity.positive()?.takeIf { it in 0.5..Int.MAX_VALUE.toDouble() }
            ?.let { "ISO ${it.roundToInt()}" }.orEmpty(),
        date = date,
        time = time,
        location = location,
        make = make?.trim()?.take(50).orEmpty()
    )
}
