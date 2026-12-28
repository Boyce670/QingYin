package com.boyce.guangjian.grading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import com.boyce.guangjian.R
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// IDs are also the native dispatch keys. Keep them independent of display order.
internal enum class StackMode(val id: Int, val title: Int, val hint: Int, val count: IntRange) {
    NIGHT(0, R.string.stack_night, R.string.stack_night_tip, 2..9),
    DETAIL(1, R.string.stack_detail, R.string.stack_detail_tip, 4..9),
    DOUBLE(2, R.string.stack_double, R.string.stack_double_tip, 2..2),
    CLEAN(3, R.string.stack_clean, R.string.stack_clean_tip, 3..9),
    SLOW(4, R.string.stack_slow, R.string.stack_slow_tip, 2..9),
    LIGHT(5, R.string.stack_light, R.string.stack_light_tip, 2..9),
    DARK(6, R.string.stack_dark, R.string.stack_dark_tip, 2..9),
    SLICE(7, R.string.stack_slice, R.string.stack_slice_tip, 2..9),
    RGB(8, R.string.stack_rgb, R.string.stack_rgb_tip, 3..3);

    val register get() = this == NIGHT || this == DETAIL
    val factor get() = if (this == DETAIL) 2 else 1
}

internal data class StackSize(val w: Int, val h: Int) {
    val pixels get() = w.toLong() * h
    val edge get() = maxOf(w, h)
}

internal fun StackSize.workingSize(mode: StackMode, heap: Long, raw: Boolean = false): StackSize {
    require(w > 0 && h > 0)
    // Keep room for the editor, LibRaw and the 4x pixel count of the detail canvas.
    val cap = min(12_500_000L, heap / if (mode == StackMode.DETAIL) 48 else 12)
    // Avoid a full-resolution demosaic of large sensors for a marginal gain over half-size.
    val rawScale = if (raw && pixels > 24_000_000L) .5 else 1.0
    val scale = minOf(rawScale, 5120.0 / edge, sqrt(cap.toDouble() / pixels))
    return StackSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
}

internal data class StackFrame(val uri: Uri, val thumb: Bitmap, val original: StackSize, val raw: Boolean = false)
internal data class StackPlan(val mode: StackMode, val frames: List<StackFrame>, val blend: Int, val opacity: Float) {
    val size = frames.first().original.workingSize(mode, Runtime.getRuntime().maxMemory(),
        if (mode.register) frames.any { it.raw } else frames.first().raw)
    val output = StackSize(size.w * mode.factor, size.h * mode.factor)
}
internal class StackFailure(val messageId: Int, val index: Int = 0) : IOException()
internal data class StackProgress(val stage: Int, val fraction: Float, val index: Int = 0)

internal object StackEngine {
    init { System.loadLibrary("qingyin_raw") }
    private external fun mapFile(fd: Int, size: Int): ByteBuffer
    private external fun releaseMap(buffer: ByteBuffer)
    private external fun canResolve(positions: FloatArray): Boolean
    private external fun align(base: ByteBuffer, frame: ByteBuffer, w: Int, h: Int,
                               positions: FloatArray, index: Int): Boolean
    private external fun rows(inputs: Array<ByteBuffer>, positions: FloatArray, mode: Int,
                              opacity: Float, blend: Int, bitmap: Bitmap, y: Int, end: Int)

    // The same center-fill transformation is used by the interactive preview and the final render.
    private fun pixels(src: Bitmap, size: StackSize, buf: ByteBuffer): ByteBuffer {
        val (w, h) = size
        if (src.width == w && src.height == h && !src.hasAlpha() &&
            src.config == Bitmap.Config.ARGB_8888 && src.rowBytes == 4*w) {
            src.copyPixelsToBuffer(buf)
        } else {
            val normalized = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                normalized.density = Bitmap.DENSITY_NONE
                val canvas = Canvas(normalized)
                canvas.drawColor(Color.WHITE)
                val factor = maxOf(w.toFloat()/src.width, h.toFloat()/src.height)
                canvas.translate((w - factor*src.width)/2, (h - factor*src.height)/2)
                canvas.scale(factor, factor)
                canvas.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                normalized.copyPixelsToBuffer(buf)
            } finally { normalized.recycle() }
        }
        buf.rewind()
        return buf
    }

    // The backing file is unlinked on creation. Explicitly unmap in finally rather than
    // waiting for GC: a second burst may need the same space immediately after cancellation.
    private fun mapped(context: Context, bytes: Int): ByteBuffer {
        val path = File.createTempFile("frame-", ".rgba", context.cacheDir)
        try {
            return ParcelFileDescriptor.open(path, ParcelFileDescriptor.MODE_READ_WRITE).use { file ->
                Os.posix_fallocate(file.fileDescriptor, 0L, bytes.toLong())
                mapFile(file.fd, bytes)
            }
        } finally { path.delete() }
    }

    suspend fun previewInputs(frames: List<StackFrame>): Array<ByteBuffer> {
        val size = frames.first().thumb.run { StackSize(width, height) }
        return frames.map {
            currentCoroutineContext().ensureActive()
            pixels(it.thumb, size, ByteBuffer.allocateDirect((size.pixels * 4).toInt()))
        }.toTypedArray()
    }

    fun preview(plan: StackPlan, inputs: Array<ByteBuffer>): Bitmap {
        val src = plan.frames.first().thumb
        val output = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        check(!plan.mode.register && inputs.size in plan.mode.count)
        rows(inputs, FloatArray(inputs.size*2), plan.mode.id, plan.opacity, plan.blend,
            output, 0, output.height)
        return output
    }

    private suspend fun compose(context: Context, plan: StackPlan, report: (StackProgress) -> Unit): Bitmap {
        val (mode, frames) = plan
        require(frames.size in mode.count)
        val size = plan.size
        val bytes = size.pixels * 4
        if (context.cacheDir.usableSpace < bytes * frames.size + plan.output.pixels * 4 + 32_000_000L)
            throw StackFailure(R.string.stack_storage)
        val store = try { mapped(context, (bytes * frames.size).toInt()) }
            catch (_: Exception) { throw StackFailure(R.string.stack_storage) }
        try {
            val inputs = Array(frames.size) { i ->
                store.position((i * bytes).toInt())
                store.slice().apply { limit(bytes.toInt()) }
            }
            return merge(context, plan, inputs, report)
        } finally { releaseMap(store) }
    }

    private suspend fun merge(context: Context, plan: StackPlan, inputs: Array<ByteBuffer>,
                              report: (StackProgress) -> Unit): Bitmap {
        val (mode, frames, blend, opacity) = plan
        val size = plan.size
        val shifts = FloatArray(frames.size * 2)
        for ((i, frame) in frames.withIndex()) {
            currentCoroutineContext().ensureActive()
            val start = .45f * i / frames.size
            report(StackProgress(R.string.stack_loading, start, i+1))
            if (mode.register && frame.original != frames.first().original)
                throw StackFailure(R.string.stack_size_error, i+1)
            val buffer = inputs[i]
            val source = try {
                val fill = maxOf(size.w.toDouble()/frame.original.w, size.h.toDouble()/frame.original.h)
                val limit = if (frame.raw && frame.original.pixels > 24_000_000L)
                    min(5120, frame.original.edge / 2) else 5120
                val edge = (frame.original.edge*fill).roundToInt().coerceIn(1, limit)
                context.decodePhoto(frame.uri, true, previewEdge = edge)
            } catch (_: Exception) { throw StackFailure(R.string.stack_decode_error, i+1) }
            try {
                currentCoroutineContext().ensureActive()
                pixels(source, size, buffer)
            } finally { source.recycle() }
            if (mode.register && i > 0) {
                currentCoroutineContext().ensureActive()
                report(StackProgress(R.string.stack_align, start + .25f / frames.size, i+1))
                if (!align(inputs.first(), buffer, size.w, size.h, shifts, i))
                    throw StackFailure(R.string.stack_match_error, i+1)
            }
        }
        currentCoroutineContext().ensureActive()
        if (mode == StackMode.DETAIL && !canResolve(shifts)) throw StackFailure(R.string.stack_no_shift)
        val out = Bitmap.createBitmap(plan.output.w, plan.output.h, Bitmap.Config.ARGB_8888)
        try {
            val step = (160_000 / out.width).coerceIn(8, 256)
            for (y in 0 until out.height step step) {
                currentCoroutineContext().ensureActive()
                report(StackProgress(R.string.stack_fusing, .45f + .45f*y/out.height))
                rows(inputs, shifts, mode.id, opacity, blend, out, y, min(y+step, out.height))
            }
            out.setHasAlpha(false)
            return out
        } catch (e: Throwable) { out.recycle(); throw e }
    }

    // A lossless private intermediate lets the editor re-read the composite for cropping
    // and full-size export. Only its explicit Save JPG action publishes a gallery item.
    suspend fun write(context: Context, plan: StackPlan, file: File, report: (StackProgress) -> Unit) {
        val result = compose(context, plan, report)
        try {
            currentCoroutineContext().ensureActive()
            report(StackProgress(R.string.stack_preparing, .92f))
            file.outputStream().buffered().use {
                check(result.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            currentCoroutineContext().ensureActive()
        } finally { result.recycle() }
    }
}
