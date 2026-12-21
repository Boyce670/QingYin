package com.boyce.guangjian.grading

import kotlin.math.roundToInt

internal const val MAX_BEAUTY_FACES = 3

/** All geometry outside the detector uses normalized coordinates, including after a manual crop. */
internal class FaceMesh private constructor(private val xy: FloatArray, val bounds: CropBox) {
    companion object {
        fun fromPoints(points: FloatArray, region: CropBox? = null): FaceMesh? {
            if (points.size != 956 || points.any { !it.isFinite() || it !in -.5f..1.5f }) return null
            val xy = FloatArray(points.size) { i ->
                if (region == null) points[i]
                else if (i % 2 == 0) region.left + points[i] * region.width
                else region.top + points[i] * region.height
            }
            val xs = xy.indices step 2
            val bounds = CropBox(xs.minOf { xy[it] }, xs.minOf { xy[it + 1] },
                xs.maxOf { xy[it] }, xs.maxOf { xy[it + 1] })
            if (bounds.width <= 0 || bounds.height <= 0 || !bounds.centerInside(fullFrame)) return null
            return FaceMesh(xy, bounds)
        }
    }

    fun inCrop(crop: CropBox?, width: Int, height: Int): FloatArray {
        val area = crop ?: fullFrame
        return FloatArray(xy.size) { i ->
            if (i % 2 == 0) (xy[i] - area.left) * width / area.width
            else (xy[i] - area.top) * height / area.height
        }
    }

    fun inOriginal(crop: CropBox?): FaceMesh =
        if (crop == null) this else checkNotNull(fromPoints(xy, crop))

    fun visibleIn(crop: CropBox?) = crop == null || bounds.centerInside(crop)

    fun overlaps(other: FaceMesh): Boolean {
        val b = other.bounds
        val dx = minOf(bounds.right, b.right) - maxOf(bounds.left, b.left)
        val dy = minOf(bounds.bottom, b.bottom) - maxOf(bounds.top, b.top)
        return dx > 0 && dy > 0 && dx * dy > .55f * minOf(bounds.width * bounds.height, b.width * b.height)
    }
}

private val fullFrame = CropBox(0f, 0f, 1f, 1f)
private fun CropBox.centerInside(box: CropBox) =
    (left + right) / 2 in box.left..box.right && (top + bottom) / 2 in box.top..box.bottom

// Only associate a face with the upper part of a person. Ignore tiny bystanders.
internal fun CropBox.matchesHead(face: CropBox) =
    face.height in height * .065f..height * .65f &&
        face.centerInside(copy(bottom = top + height * .48f))

internal data class HeadWindow(val x: Int, val y: Int, val size: Int) {
    fun region(w: Int, h: Int) = CropBox(x.toFloat() / w, y.toFloat() / h,
        (x + size).toFloat() / w, (y + size).toFloat() / h)
}

internal fun CropBox.headWindows(w: Int, h: Int, thorough: Boolean): List<HeadWindow> {
    val maxSize = minOf(w, h)
    if (maxSize < 128 || width <= 0f || height * h < 160f) return emptyList()
    val windows = linkedSetOf<HeadWindow>()
    // Center first. Leaning and profile poses often need a different scale and horizontal offset.
    val scales = if (thorough) listOf(.55f, .78f, .42f, .32f) else listOf(.55f, .78f, .42f)
    for (scale in scales) {
        val side = (height * h * scale).roundToInt().coerceIn(128, maxSize)
        val y = ((top + height * .2f) * h - side * .5f).roundToInt().coerceIn(0, h - side)
        for (offset in listOf(0f, -.25f, .25f)) {
            val cx = (left + width * (.5f + offset)) * w
            val x = (cx - side * .5f).roundToInt().coerceIn(0, w - side)
            windows.add(HeadWindow(x, y, side))
        }
    }
    return windows.toList()
}

// One whole-frame face may lie in two overlapping person boxes. Claim only its closest match.
internal fun List<CropBox>.unmatchedPeople(faces: List<FaceMesh>): List<CropBox> {
    val pending = toMutableList()
    for (face in faces) {
        val b = face.bounds
        val match = pending.filter { it.matchesHead(b) }.minByOrNull {
            val dx = ((b.left + b.right - it.left - it.right) / 2) / it.width
            val dy = ((b.top + b.bottom) / 2 - it.top) / it.height - .2f
            dx * dx + dy * dy
        }
        if (match != null) pending.remove(match)
    }
    return pending
}

// Prefer applied landmarks over a fresh estimate. Keep off-screen people for undoing the crop.
internal fun mergeFaces(applied: List<FaceMesh>, scanned: List<FaceMesh>, crop: CropBox?): List<FaceMesh> {
    val (visible, hidden) = applied.partition { it.visibleIn(crop) }
    val result = visible.toMutableList()
    for (candidate in scanned + hidden) {
        if (result.size >= MAX_BEAUTY_FACES) break
        if (result.none { it.overlaps(candidate) }) result.add(candidate)
    }
    return result
}
