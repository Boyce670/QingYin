package com.boyce.guangjian.grading

import android.graphics.Bitmap
import java.io.File
import kotlin.math.roundToInt

/** Worker thread only. Keep the file (including a borrowed /proc/self/fd path) open for this call. */
internal object RawDecoder {
    init { System.loadLibrary("qingyin_raw") }

    // Serialize the entire lifetime of LibRaw's sensor and demosaic buffers across editors.
    @Synchronized
    fun decode(
        file: File, preview: Boolean, crop: CropBox?, previewEdge: Int,
        onSize: ((Int, Int) -> Unit)?,
    ): Bitmap {
        val dimensions = IntArray(2)
        val handle = nativeOpen(file.absolutePath.toByteArray(Charsets.UTF_8), dimensions)
        try {
            val (w, h) = dimensions
            onSize?.invoke(w, h)
            if (!preview && w.toLong() * h > 64_000_000L) throw PhotoTooLarge()

            val edge = maxOf(w, h)
            val scale = if (preview && previewEdge < edge) previewEdge.toDouble() / edge else 1.0
            val width = maxOf(1, (w * scale).roundToInt())
            val height = maxOf(1, (h * scale).roundToInt())
            val area = crop?.pixels(width, height)

            nativeDevelop(handle, width, height)
            // This overload creates a mutable, sRGB software Bitmap. No source gain map.
            val bitmap = Bitmap.createBitmap(
                area?.width() ?: width, area?.height() ?: height, Bitmap.Config.ARGB_8888,
            )
            try {
                bitmap.density = Bitmap.DENSITY_NONE
                bitmap.setHasAlpha(false)
                nativeDraw(handle, bitmap, area?.left ?: 0, area?.top ?: 0)
                return bitmap
            } catch (failure: Throwable) {
                bitmap.recycle()
                throw failure
            }
        } finally {
            nativeClose(handle)
        }
    }

    private external fun nativeOpen(path: ByteArray, dimensions: IntArray): Long
    private external fun nativeDevelop(handle: Long, width: Int, height: Int)
    private external fun nativeDraw(handle: Long, bitmap: Bitmap, left: Int, top: Int)
    private external fun nativeClose(handle: Long)
}
