package com.boyce.guangjian.grading

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media as Images
import android.util.Size
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume

internal data class AlbumPhoto(
    val uri: Uri,
    val name: String,
    val folderId: String,
    val folderName: String
)

internal fun albumFolder(
    volume: String,
    relativePath: String?,
    bucketId: String?,
    bucketName: String?
): Pair<String, String> {
    val name = bucketName.orEmpty().ifBlank { "" }
    val key = when {
        !relativePath.isNullOrBlank() -> "path:${relativePath.trimEnd('/')}"
        !bucketId.isNullOrBlank() -> "bucket:$bucketId"
        else -> "name:$name"
    }
    return "$volume:$key" to name
}

internal suspend fun Context.albumPhotos(): List<AlbumPhoto> = mediaRead(Dispatchers.IO) { signal ->
    val columns = arrayOf(
        Images._ID, Images.DISPLAY_NAME, Images.VOLUME_NAME,
        Images.RELATIVE_PATH, Images.BUCKET_ID, Images.BUCKET_DISPLAY_NAME
    )
    // Query all mounted volumes together, but keep each item's volume in its URI.
    contentResolver.query(
        Images.getContentUri(MediaStore.VOLUME_EXTERNAL), columns,
        "${Images.IS_PENDING} = 0 AND (${Images.SIZE} IS NULL OR ${Images.SIZE} > 0)", null,
        "${Images.DATE_ADDED} DESC, ${Images._ID} DESC", signal
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(Images._ID)
        val nameColumn = cursor.getColumnIndexOrThrow(Images.DISPLAY_NAME)
        val volumeColumn = cursor.getColumnIndexOrThrow(Images.VOLUME_NAME)
        val pathColumn = cursor.getColumnIndexOrThrow(Images.RELATIVE_PATH)
        val bucketColumn = cursor.getColumnIndexOrThrow(Images.BUCKET_ID)
        val folderColumn = cursor.getColumnIndexOrThrow(Images.BUCKET_DISPLAY_NAME)
        val collections = mutableMapOf<String, Uri>()
        buildList {
            while (cursor.moveToNext()) {
                signal.throwIfCanceled()
                val id = cursor.getLong(idColumn)
                val volume = cursor.getString(volumeColumn).orEmpty().ifBlank { MediaStore.VOLUME_EXTERNAL }
                val collection = collections.getOrPut(volume) { Images.getContentUri(volume) }
                val (folderId, folderName) = albumFolder(
                    volume, cursor.getString(pathColumn), cursor.getString(bucketColumn), cursor.getString(folderColumn)
                )
                add(AlbumPhoto(
                    ContentUris.withAppendedId(collection, id),
                    cursor.getString(nameColumn).orEmpty().ifBlank { id.toString() },
                    folderId, folderName
                ))
            }
        }
    }
} ?: throw IOException("MediaStore image query failed")

private val rawThumbnailIo = Dispatchers.IO.limitedParallelism(1)
private val thumbnailIo = Dispatchers.IO.limitedParallelism(4)

internal suspend fun Context.albumThumbnail(uri: Uri, pixels: Int, name: String): Bitmap? {
    if (pixels <= 0) return null
    return mediaRead(thumbnailIo) { signal ->
        contentResolver.loadThumbnail(uri, Size(pixels, pixels), signal)
    } ?: if (isCameraRaw(name, null)) withContext(rawThumbnailIo) {
        try { decodePhoto(uri, preview = true, previewEdge = pixels) }
        catch (_: OutOfMemoryError) { null }
    } else null
}

// Cancel the provider call even while its worker is blocked inside ContentResolver.
private suspend fun <T> mediaRead(dispatcher: CoroutineDispatcher, read: (CancellationSignal) -> T): T? =
    withContext(dispatcher) {
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            if (!continuation.isActive) return@suspendCancellableCoroutine
            val result = try {
                read(signal)
            } catch (_: OperationCanceledException) {
                null
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            continuation.resume(result)
        }
    }
