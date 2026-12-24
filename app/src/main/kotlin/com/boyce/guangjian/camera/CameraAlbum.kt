package com.boyce.guangjian.camera

import android.content.ContentResolver
import com.boyce.guangjian.grading.BatchPhoto
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer

internal data class Transfer(val index: Int, val total: Int, val file: CameraFile, val bytes: Long = 0)
internal data class Imported(val photos: List<BatchPhoto>, val failed: Int) {
    val saved get() = photos.size
    val raw = photos.count { it.raw }
    val jpeg get() = saved - raw
}

// A single command channel per camera. Short preview requests already on the wire
// must consume their reply even when their grid cell scrolls out of composition.
internal class CameraAlbum(private val source: CameraSource) {
    private val wire = Mutex()
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val index = PhotoIndex()
    val photos get() = index.photos
    val selected = mutableStateMapOf<String, CameraPhoto>()
    val saved = mutableStateMapOf<String, Boolean>()
    var loading by mutableStateOf(false)
    var more by mutableStateOf(true)
    var hasGeneratedJpeg by mutableStateOf(false)
        private set
    var listError by mutableStateOf(false)
    var transfer by mutableStateOf<Transfer?>(null)
    var result by mutableStateOf<Imported?>(null)

    fun toggle(photo: CameraPhoto) {
        if (selected.remove(photo.key) == null) selected[photo.key] = photo
    }

    suspend fun next() {
        if (loading || !more || transfer != null) return
        loading = true
        listError = false
        try {
            val page = wire.withLock { withContext(Dispatchers.IO) { source.nextPage() } }
            index.add(page.files)
            if (page.files.any { it.cameraJpeg }) hasGeneratedJpeg = true
            more = page.hasMore
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { listError = true }
        finally { loading = false }
    }

    suspend fun preview(file: CameraFile, large: Boolean): Bitmap? {
        val thumb = cache.get(file.id)
        if (!large && thumb != null) return thumb
        return try {
            val bytes = wire.withLock {
                if (transfer != null) return thumb
                withContext(Dispatchers.IO + NonCancellable) { source.preview(file, large) }
            } ?: return thumb
            withContext(Dispatchers.Default) {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
                    val size = info.size
                    val edge = if (large) 1800 else 360
                    val factor = maxOf(size.width, size.height).toDouble() / edge
                    if (factor > 1) d.setTargetSize(maxOf(1, (size.width / factor).toInt()),
                        maxOf(1, (size.height / factor).toInt()))
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                if (!large) cache.put(file.id, bitmap)
                bitmap
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { thumb }
        catch (_: OutOfMemoryError) { cache.evictAll(); thumb }
    }

    suspend fun save(resolver: ContentResolver, queue: List<Pair<CameraPhoto, CameraFile>>) {
        if (transfer != null || queue.isEmpty()) return
        result = null
        val published = mutableListOf<BatchPhoto>()
        try {
            for ((index, pair) in queue.withIndex()) {
                val (photo, file) = pair
                currentCoroutineContext().ensureActive()
                val active = Transfer(index + 1, queue.size, file)
                transfer = active
                try {
                    val uri = wire.withLock {
                        withContext(Dispatchers.IO) {
                            var last = 0L
                            resolver.importOriginal(source, file) { bytes ->
                                if (bytes - last >= 256 * 1024 || bytes == file.bytes) {
                                    transfer = active.copy(bytes = bytes)
                                    last = bytes
                                }
                            }
                        }
                    }
                    selected.remove(photo.key)
                    saved[file.id] = true
                    published.add(BatchPhoto(uri, file.name, file.isRaw))
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) {
                    selected[photo.key] = photo
                    if (source.isClosed) break
                }
            }
            result = Imported(published, queue.size - published.size)
        } finally { transfer = null }
    }
}
