package com.boyce.guangjian.camera

import android.content.ContentResolver
import android.net.Uri
import com.boyce.guangjian.grading.rawMimeTypes
import android.content.ContentValues
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.OutputStream

internal val CameraFile.mimeType: String get() = when (extension) {
    "jpg", "jpeg" -> "image/jpeg"
    else -> rawMimeTypes.getValue(extension)
}

internal fun CameraFile.safeName(): String {
    require(isPhoto && !name.startsWith('.') && name.toByteArray().size in 5..220)
    require(name.none { it.isISOControl() || it in "/\\:*?\"<>|" })
    return name
}

// Validate the original stream, not a re-encoded preview. In particular a JPEG proxy
// or an HTTP error document must never be published under a RAW filename.
internal class OriginalStream(private val sink: OutputStream) : OutputStream() {
    private val header = ByteArray(16)
    private var count = 0L
    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
    override fun write(bytes: ByteArray, off: Int, len: Int) {
        if (count + len > 512L * 1024 * 1024) throw IOException("Photo too large")
        if (count < header.size) bytes.copyInto(header, count.toInt(), off, off + minOf(header.size - count.toInt(), len))
        sink.write(bytes, off, len)
        count += len
    }

    fun verify(file: CameraFile) {
        if (count < 4 || (file.bytes > 0 && count != file.bytes)) throw IOException("Incomplete file")
        val jpeg = header[0] == (-1).toByte() && header[1] == (-40).toByte() && header[2] == (-1).toByte()
        val magic = header.copyOf(4)
        val tiff = magic.contentEquals(byteArrayOf(73,73,42,0)) || magic.contentEquals(byteArrayOf(77,77,0,42))
        val rw2 = magic.contentEquals(byteArrayOf(73,73,85,0))
        val valid = when (file.extension) {
            "arw", "nef", "nrw", "dng" -> tiff
            "rw2" -> rw2
            "raw" -> tiff || rw2
            "raf" -> header.contentEquals("FUJIFILMCCD-RAW ".toByteArray()) && count >= 108
            "jpg", "jpeg" -> jpeg
            else -> false
        }
        if (!valid) throw IOException("Photo type mismatch")
    }
}

// As in NikonConnect-Android's MediaStoreAssetExporter (MIT), keep RAWs under
// Downloads because some OEM image providers rename or reject uncommon RAW formats.
internal suspend fun ContentResolver.importOriginal(
    source: CameraSource, file: CameraFile, progress: (Long) -> Unit
): Uri {
    val collection = if (file.isRaw) MediaStore.Downloads.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put(MediaColumns.DISPLAY_NAME, file.safeName())
        put(MediaColumns.MIME_TYPE, file.mimeType)
        put(MediaColumns.RELATIVE_PATH, if (file.isRaw) "Download/QingYin" else "Pictures/QingYin")
        put(MediaColumns.IS_PENDING, 1)
    }
    val uri = insert(collection, values) ?: throw IOException("Cannot create file")
    var published = false
    try {
        val stream = openOutputStream(uri, "w") ?: throw IOException("Cannot open file")
        stream.buffered(64 * 1024).use {
            val output = OriginalStream(it)
            source.download(file, output, progress)
            output.verify(file)
        }
        currentCoroutineContext().ensureActive()
        values.clear()
        values.put(MediaColumns.IS_PENDING, 0)
        if (update(uri, values, null, null) != 1) throw IOException("Cannot publish file")
        published = true
        return uri
    } finally {
        if (!published) runCatching { delete(uri, null, null) }
    }
}
