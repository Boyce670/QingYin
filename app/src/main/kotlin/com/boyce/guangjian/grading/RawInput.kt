package com.boyce.guangjian.grading

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException

// Some Android providers report RAF/RW2 as application/octet-stream. Detect by
// file name as well as MIME, including items published into MediaStore.Downloads.
internal val rawMimeTypes = mapOf(
    "arw" to "image/x-sony-arw", "raf" to "image/x-fuji-raf",
    "rw2" to "image/x-panasonic-rw2", "nef" to "image/x-nikon-nef",
    "nrw" to "image/x-nikon-nrw", "dng" to "image/x-adobe-dng",
    "raw" to "application/octet-stream"
)

internal fun isCameraRaw(name: String, mime: String?): Boolean {
    val type = mime?.substringBefore(';')?.lowercase()
    return name.substringAfterLast('.', "").lowercase() in rawMimeTypes ||
        (type != "application/octet-stream" && type in rawMimeTypes.values) ||
        type == "image/x-fujifilm-raf" || type == "image/dng" || type == "image/x-raw"
}

internal fun Context.isRawPhoto(uri: Uri): Boolean {
    if (isCameraRaw(uri.lastPathSegment.orEmpty(), null)) return true
    if (uri.scheme != "content") return false
    val mime = try { contentResolver.getType(uri) } catch (_: Exception) { null }
    if (isCameraRaw("", mime)) return true
    if (mime in setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/avif")) return false
    return try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            it.moveToFirst() && isCameraRaw(it.getString(0).orEmpty(), mime)
        } == true
    } catch (_: Exception) { false }
}

private const val MAX_RAW_BYTES = 512L * 1024 * 1024

/** LibRaw needs a seekable input. Keep the provider's FD open during the synchronous
 * decode. For pipes or asset slices use a bounded temporary file in private storage. */
internal fun <T> Context.withRawFile(uri: Uri, block: (File) -> T): T {
    if (uri.scheme == "file") {
        val file = File(requireNotNull(uri.path))
        if (!file.isFile || file.length() !in 1..MAX_RAW_BYTES) throw IOException("Invalid RAW file")
        return block(file)
    }
    val asset = contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("Missing RAW file")
    asset.use {
        if (it.length > MAX_RAW_BYTES) throw IOException("RAW file too large")
        val stat = Os.fstat(it.fileDescriptor)
        if (OsConstants.S_ISREG(stat.st_mode) && it.startOffset == 0L &&
            stat.st_size in 1..MAX_RAW_BYTES && (it.length < 0 || stat.st_size == it.length)) {
            val file = File("/proc/self/fd/" + it.parcelFileDescriptor.fd)
            if (file.canRead()) return block(file)
        }
        val temp = File.createTempFile("photo-", ".raw", cacheDir)
        try {
            it.createInputStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_RAW_BYTES) throw IOException("RAW stream too large")
                        output.write(buffer, 0, n)
                    }
                }
            }
            return block(temp)
        } finally { temp.delete() }
    }
}
