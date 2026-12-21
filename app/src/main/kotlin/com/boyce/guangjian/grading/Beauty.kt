package com.boyce.guangjian.grading

import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.ceil
import kotlin.math.hypot

internal data class Beauty(
    val smooth: Float = 0f, val brighten: Float = 0f, val warmth: Float = 0f,
    val eyeSize: Float = 0f, val eyeSpacing: Float = 0f, val eyeY: Float = 0f,
    val noseSize: Float = 0f, val noseY: Float = 0f,
    val mouthSize: Float = 0f, val mouthY: Float = 0f, val slim: Float = 0f
) {
    companion object {
        val Natural = Beauty(smooth = .5f, brighten = .23f, warmth = .06f, eyeSize = .12f, slim = .15f)
    }
}

// A portrait belongs to the open photo only. Never serialize landmarks or apply them to another person.
internal data class Portrait(val faces: List<FaceMesh>, val settings: Beauty)

internal class FaceMesh(private val xy: FloatArray) {
    fun inCrop(crop: CropBox?, width: Int, height: Int): FloatArray {
        val bounds = crop ?: CropBox(0f, 0f, 1f, 1f)
        return FloatArray(xy.size) { i ->
            if (i % 2 == 0) (xy[i] - bounds.left) * width / bounds.width
            else (xy[i] - bounds.top) * height / bounds.height
        }
    }
}

internal suspend fun Bitmap.retouch(portrait: Portrait, crop: CropBox?) {
    val job = currentCoroutineContext()
    for (face in portrait.faces) {
        job.ensureActive()
        val p = face.inCrop(crop, width, height)
        val span = hypot(p[468] - p[908], p[469] - p[909])
        val pad = span * .32f
        val xs = p.indices step 2
        val x = (xs.minOf { p[it] } - pad).toInt().coerceIn(0, width)
        val y = (xs.minOf { p[it + 1] } - pad).toInt().coerceIn(0, height)
        val w = ceil(xs.maxOf { p[it] } + pad).toInt().coerceIn(0, width) - x
        val h = ceil(xs.maxOf { p[it + 1] } + pad).toInt().coerceIn(0, height) - y
        if (w <= 0 || h <= 0 || span < 4f) continue

        // For a large close-up keep only a strip plus the neighbouring pixels needed
        // for deformation and smoothing. Carry original rows across each write boundary.
        val overlap = (ceil(.10f * span).toInt() + 3).coerceAtMost(h)
        val rows = maxOf(overlap, 2_000_000 / w).coerceAtMost(h)
        val buffer = IntArray(w * minOf(h, rows + 2 * overlap))
        val previous = if (rows < h) IntArray(w * overlap) else null
        for (start in 0 until h step rows) {
            job.ensureActive()
            val count = minOf(rows, h - start)
            val above = minOf(start, overlap)
            val read = minOf(h - start, count + overlap)
            if (above > 0) previous!!.copyInto(buffer)
            getPixels(buffer, above * w, w, x, y + start, w, read)
            if (start + count < h) {
                val end = (above + count) * w
                buffer.copyInto(previous!!, 0, end - previous.size, end)
            }
            val local = FloatArray(p.size) { i ->
                p[i] - if (i % 2 == 0) x else y + start - above
            }
            beautifyPixels(buffer, w, above + read, local, portrait.settings) { job.ensureActive() }
            setPixels(buffer, above * w, w, x, y + start, w, count)
        }
    }
}
