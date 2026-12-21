// Face and object detection adapted from DokaCam's CompositionAnalyzer.kt
// Copyright (c) 2026 Wen-jh, MIT License.
package com.boyce.guangjian.grading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class CropDetection(
    val faces: List<CropBox>,
    val subjects: List<CropBox>,
    val saliency: CropBox?,
    val degraded: Boolean,
)

// Include allocation and teardown in the lock. A cancelled native call must finish and
// relinquish its model before the next photo can start, even on another dispatcher thread.
private val visionInference = Mutex()

internal suspend fun detectCrop(
    context: Context,
    bitmap: Bitmap,
    stage: (Int) -> Unit,
): CropDetection = visionInference.withLock {
    val job = currentCoroutineContext()
    val app = context.applicationContext
    var degraded = false
    var lowMemory = false

    fun report(step: Int) {
        job.ensureActive()
        stage(step)
        job.ensureActive()
    }

    // Missing assets/native libraries and a failed detector should not discard other results.
    fun <T> attempt(block: () -> T): T? {
        try {
            return block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            lowMemory = true
        } catch (error: LinkageError) {
            android.util.Log.w("SmartCrop", "Detector unavailable: " + error.javaClass.simpleName)
        } catch (error: Exception) {
            android.util.Log.w("SmartCrop", "Detector failed: " + error.javaClass.simpleName)
        }
        degraded = true
        return null
    }

    report(1)
    val frame = attempt { analysisFrame(bitmap, 480) }
    var image: MPImage? = null
    var faces = emptyList<CropBox>()
    var subjects = emptyList<CropBox>()
    var saliency: CropBox? = null
    try {
        job.ensureActive()
        if (frame != null) {
            val input = attempt { BitmapImageBuilder(frame).build() }
            image = input
            if (input != null) {
                job.ensureActive()
                faces = attempt { faceBoxes(app, input, job) }.orEmpty()
            }
        }

        report(2)
        val input = image
        if (input != null && frame != null && !lowMemory) {
            subjects = attempt { objectBoxes(app, input, frame.width, frame.height, job) }.orEmpty()
        }

        report(3)
        // Healthy models often find nothing in a landscape. That alone is not a failure.
        if (frame != null && faces.isEmpty() && subjects.isEmpty()) {
            saliency = attempt { salientRegion(frame, job) }
        }
    } finally {
        try {
            image?.let { attempt { it.close() } }
        } finally {
            if (frame != null && !frame.isRecycled) frame.recycle()
        }
    }
    job.ensureActive()
    CropDetection(faces, subjects, saliency, degraded)
}

// Always own the pixels passed to MPImage, even for a small, immutable source. Drawing
// directly into the target avoids a full-size software copy of high-resolution photos.
private fun analysisFrame(source: Bitmap, maxEdge: Int): Bitmap {
    require(!source.isRecycled)
    val scale = minOf(1f, maxEdge.toFloat() / maxOf(source.width, source.height))
    val w = (source.width * scale).roundToInt().coerceAtLeast(1)
    val h = (source.height * scale).roundToInt().coerceAtLeast(1)
    val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    try {
        // A software Canvas cannot sample hardware pixels. Limit readback to preview size.
        val copy = if (source.config == Bitmap.Config.HARDWARE) {
            require(source.width.toLong() * source.height <= 1_440_000L)
            checkNotNull(source.copy(Bitmap.Config.ARGB_8888, false))
        } else null
        try {
            Canvas(frame).drawBitmap(copy ?: source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            copy?.recycle()
        }
        return frame
    } catch (failure: Throwable) {
        frame.recycle()
        throw failure
    }
}

internal suspend fun detectBeauty(
    context: Context, bitmap: Bitmap, thorough: Boolean = false
): List<FaceMesh> = visionInference.withLock {
    val job = currentCoroutineContext()
    val app = context.applicationContext
    val frame = analysisFrame(bitmap, 1200)
    try {
        val image = BitmapImageBuilder(frame).build()
        try {
            val found = mutableListOf<FaceMesh>()
            for (points in facePoints(app, image, job, .5f)) {
                val face = points.mesh(null) ?: continue
                if (found.none { it.overlaps(face) }) found.add(face)
            }
            if (found.size < MAX_BEAUTY_FACES) {
                try {
                    supplementFaces(app, image, frame, job, found, thorough)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Keep valid whole-frame results if the optional object detector fails.
                    if (found.isEmpty()) throw error
                } catch (error: LinkageError) {
                    if (found.isEmpty()) throw error
                } catch (error: OutOfMemoryError) {
                    if (found.isEmpty()) throw error
                }
            }
            job.ensureActive()
            found
        } finally {
            image.close()
        }
    } finally {
        if (!frame.isRecycled) frame.recycle()
    }
}

private fun List<NormalizedLandmark>.mesh(region: CropBox?): FaceMesh? {
    if (size < 478) return null
    val xy = FloatArray(956)
    for (i in 0 until 478) {
        xy[i * 2] = this[i].x()
        xy[i * 2 + 1] = this[i].y()
    }
    return FaceMesh.fromPoints(xy, region)
}

// Already inside visionInference. Reuse the composition model without re-entering the mutex.
private fun supplementFaces(
    app: Context, image: MPImage, frame: Bitmap, job: CoroutineContext,
    found: MutableList<FaceMesh>, thorough: Boolean
) {
    val w = frame.width
    val h = frame.height
    val people = objectBoxes(app, image, w, h, job, peopleOnly = true)
        .filter { it.height * h >= 160 }
        .unmatchedPeople(found)
        .sortedByDescending { it.width * it.height }
        .take(MAX_BEAUTY_FACES)
    if (people.isEmpty()) return

    // Local windows favor recall at detection but require stronger landmark presence.
    job.ensureActive()
    val detector = faceModel(app, .32f, .68f)
    try {
        for (person in people) {
            if (found.size >= MAX_BEAUTY_FACES) break
            for (window in person.headWindows(w, h, thorough)) {
                job.ensureActive()
                // Never hand the shared frame to an MPImage owned by this window.
                if (window.size == w && window.size == h) continue
                val local = Bitmap.createBitmap(frame, window.x, window.y, window.size, window.size)
                val candidates = try {
                    val input = BitmapImageBuilder(local).build()
                    try {
                        detector.detect(input).faceLandmarks().mapNotNull { it.mesh(window.region(w, h)) }
                    } finally {
                        input.close()
                    }
                } finally {
                    if (local !== frame && !local.isRecycled) local.recycle()
                }
                job.ensureActive()
                val best = candidates.filter { face ->
                    val b = face.bounds
                    person.matchesHead(b) && b.width * w >= 20 && b.height * h >= 24 &&
                        found.none { face.overlaps(it) } &&
                        (window.size >= person.height * h * .5f || frame.hasFaceDetail(b))
                }.maxByOrNull { it.bounds.width * it.bounds.height } ?: continue
                found.add(best)
                break
            }
        }
    } finally {
        detector.close()
    }
}

// At high magnification the model can fit a face to a flat patch. Check local contrast,
// independent of average brightness or skin color, ignoring isolated highlights.
private fun Bitmap.hasFaceDetail(box: CropBox): Boolean {
    val levels = IntArray(100) { index ->
        val x = (box.left + box.width * (index % 10 + .5f) / 10) * width
        val y = (box.top + box.height * (index / 10 + .5f) / 10) * height
        val rgb = getPixel(x.toInt().coerceIn(0, width - 1), y.toInt().coerceIn(0, height - 1))
        (54 * (rgb shr 16 and 255) + 183 * (rgb shr 8 and 255) + 19 * (rgb and 255)) shr 8
    }
    levels.sort()
    return levels[89] - levels[10] >= 36
}

private fun faceModel(app: Context, detection: Float, presence: Float): FaceLandmarker {
    val options = FaceLandmarker.FaceLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
        .setNumFaces(MAX_BEAUTY_FACES)
        .setMinFaceDetectionConfidence(detection)
        .setMinFacePresenceConfidence(presence)
        .build()
    return FaceLandmarker.createFromOptions(app, options)
}

private fun facePoints(app: Context, input: MPImage, job: CoroutineContext, confidence: Float):
    List<List<NormalizedLandmark>> {
    val detector = faceModel(app, confidence, confidence)
    try {
        job.ensureActive()
        val result = detector.detect(input)
        job.ensureActive()
        return result.faceLandmarks()
    } finally {
        detector.close()
    }
}

private fun faceBoxes(app: Context, input: MPImage, job: CoroutineContext): List<CropBox> {
    return facePoints(app, input, job, .3f).mapNotNull { points ->
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (point in points) {
            val x = point.x()
            val y = point.y()
            if (!x.isFinite() || !y.isFinite()) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
        if (right <= left || bottom <= top) return@mapNotNull null
        val dx = (right - left) * 0.18f
        val dy = (bottom - top) * 0.25f
        normalizedBox(left - dx, top - dy, right + dx, bottom + dy)
    }
}

private fun objectBoxes(
    app: Context, input: MPImage, width: Int, height: Int, job: CoroutineContext,
    peopleOnly: Boolean = false,
): List<CropBox> {
    val options = ObjectDetector.ObjectDetectorOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("efficientdet_lite0.tflite").build())
        .setScoreThreshold(if (peopleOnly) .5f else .35f)
        .setMaxResults(if (peopleOnly) 8 else 4)
        .apply { if (peopleOnly) setCategoryAllowlist(listOf("person")) }
        .build()
    val detector = ObjectDetector.createFromOptions(app, options)
    try {
        job.ensureActive()
        val result = detector.detect(input)
        job.ensureActive()
        return result.detections().mapNotNull { detection ->
            val r = detection.boundingBox() ?: return@mapNotNull null
            if (peopleOnly) {
                // Preserve the estimated height for subjects extending past the bottom edge.
                return@mapNotNull CropBox(r.left / width, r.top / height, r.right / width, r.bottom / height)
                    .takeIf { it.width.isFinite() && it.height.isFinite() && it.width > 0 && it.height > 0 }
            }
            val box = normalizedBox(r.left / width - .018f, r.top / height - .018f,
                r.right / width + .018f, r.bottom / height + .018f)
                ?: return@mapNotNull null
            box.takeIf { (r.width() / width) * (r.height() / height) < 0.98f }
        }
    } finally {
        detector.close()
    }
}

private fun normalizedBox(left: Float, top: Float, right: Float, bottom: Float): CropBox? {
    if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) return null
    val l = left.coerceIn(0f, 1f)
    val t = top.coerceIn(0f, 1f)
    val r = right.coerceIn(0f, 1f)
    val b = bottom.coerceIn(0f, 1f)
    return if (r > l && b > t) CropBox(l, t, r, b) else null
}

/** Combine contrast against the scene with local detail on a small, filtered grid. */
private fun salientRegion(frame: Bitmap, job: CoroutineContext): CropBox? {
    val sample = analysisFrame(frame, 96)
    val w = sample.width
    val h = sample.height
    val pixels = try {
        IntArray(w * h).also { sample.getPixels(it, 0, w, 0, 0, w, h) }
    } finally {
        sample.recycle()
    }
    var meanLight = 0f
    var meanChroma = 0f
    for (i in pixels.indices) {
        val rgb = pixels[i]
        val red = (rgb ushr 16) and 255
        val green = (rgb ushr 8) and 255
        val blue = rgb and 255
        val light = (54 * red + 183 * green + 19 * blue) ushr 8
        // Value-weighted HSV saturation avoids boosting noise in very dark areas.
        val chroma = maxOf(red, green, blue) - minOf(red, green, blue)
        meanLight += light
        meanChroma += chroma
        pixels[i] = (chroma shl 8) or light
    }
    meanLight /= pixels.size
    meanChroma /= pixels.size

    val columns = FloatArray(w)
    val rows = FloatArray(h)
    var total = 0f
    for (y in 0 until h) {
        job.ensureActive()
        for (x in 0 until w) {
            val i = y * w + x
            val light = pixels[i] and 255
            val chroma = pixels[i] ushr 8
            val dx = if (x == 0) 0 else abs(light - (pixels[i - 1] and 255))
            val dy = if (y == 0) 0 else abs(light - (pixels[i - w] and 255))
            val contrast = abs(light - meanLight) + abs(chroma - meanChroma)
            val strength = (contrast + 1.5f * (dx + dy) - 12f).coerceAtLeast(0f)
            val weight = strength * strength
            columns[x] += weight
            rows[y] += weight
            total += weight
        }
    }
    if (total <= 0f) return null

    // Trim weak outliers on each side, retaining a whole cell at the upper bound.
    fun boundary(axis: FloatArray, end: Boolean): Float {
        var remaining = total * 0.08f
        for (i in if (end) axis.indices.reversed() else axis.indices) {
            remaining -= axis[i]
            if (remaining <= 0f) return (if (end) i + 1f else i.toFloat()) / axis.size
        }
        return if (end) 1f else 0f
    }
    // Leave space for softer outlines outside the high-detail core (petals, fur).
    return normalizedBox(boundary(columns, false) - .04f, boundary(rows, false) - .04f,
        boundary(columns, true) + .04f, boundary(rows, true) + .04f)
}
