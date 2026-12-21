package com.boyce.guangjian.grading

import kotlin.math.sqrt

internal val fullCrop = CropBox(0f, 0f, 1f, 1f)

// Signs point from the fixed anchor towards the dragged handle.
internal enum class CropHandle(val sx: Int, val sy: Int) {
    MOVE(0, 0), LEFT(-1, 0), RIGHT(1, 0), TOP(0, -1), BOTTOM(0, 1),
    TOP_LEFT(-1, -1), TOP_RIGHT(1, -1), BOTTOM_LEFT(-1, 1), BOTTOM_RIGHT(1, 1)
}

private const val MIN_CROP_SCALE = .08

private fun CropBox.validCrop(): CropBox =
    if (left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && left < right && top < bottom) this
    else fullCrop

// Leave enough precision for two distinct Float endpoints even near 1 on a panorama.
private fun normalizedRatio(imageAspect: Float, ratio: Float): Double? {
    if (!imageAspect.isFinite() || imageAspect <= 0f || !ratio.isFinite() || ratio <= 0f) return null
    return (ratio.toDouble() / imageAspect).coerceIn(1e-5, 1e5)
}

private fun cropBounds(l: Double, t: Double, r: Double, b: Double) = CropBox(
    l.coerceIn(0.0, 1.0).toFloat(), t.coerceIn(0.0, 1.0).toFloat(),
    r.coerceIn(0.0, 1.0).toFloat(), b.coerceIn(0.0, 1.0).toFloat()
)

/** Both aspects are pixel width / height. Preserve area first, then shift the center only as needed. */
internal fun CropBox.fitRatio(imageAspect: Float, ratio: Float): CropBox {
    val box = validCrop()
    val k = normalizedRatio(imageAspect, ratio) ?: return box
    val maxH = minOf(1.0, 1.0 / k)
    val area = (box.right.toDouble() - box.left) * (box.bottom.toDouble() - box.top)
    val h = sqrt(area / k).coerceIn(MIN_CROP_SCALE * maxH, maxH)
    val w = minOf(1.0, h * k)
    val x = ((box.left.toDouble() + box.right - w) / 2).coerceIn(0.0, 1.0 - w)
    val y = ((box.top.toDouble() + box.bottom - h) / 2).coerceIn(0.0, 1.0 - h)
    return cropBounds(x, y, x + w, y + h)
}

/** Deltas are fractions of the whole image. Locked edges pivot around the opposite midpoint. */
internal fun CropBox.dragCrop(
    handle: CropHandle, dx: Float, dy: Float, imageAspect: Float, ratio: Float?
): CropBox {
    val box = validCrop()
    if (!dx.isFinite() || !dy.isFinite() || (dx == 0f && dy == 0f)) return box
    val l = box.left.toDouble()
    val t = box.top.toDouble()
    val r = box.right.toDouble()
    val b = box.bottom.toDouble()
    val w = r - l
    val h = b - t
    if (handle == CropHandle.MOVE) {
        val x = dx.toDouble().coerceIn(-l, 1.0 - r)
        val y = dy.toDouble().coerceIn(-t, 1.0 - b)
        return cropBounds(l + x, t + y, r + x, b + y)
    }

    val sx = handle.sx
    val sy = handle.sy
    val wantedW = w + sx * dx.toDouble()
    val wantedH = h + sy * dy.toDouble()
    if (wantedW == w && wantedH == h) return box

    if (ratio == null) {
        // A narrow selection inherited from a locked panorama can grow without jumping.
        val minW = minOf(MIN_CROP_SCALE, w)
        val minH = minOf(MIN_CROP_SCALE, h)
        return cropBounds(
            if (sx < 0) (l + dx).coerceIn(0.0, r - minW) else l,
            if (sy < 0) (t + dy).coerceIn(0.0, b - minH) else t,
            if (sx > 0) (r + dx).coerceIn(l + minW, 1.0) else r,
            if (sy > 0) (b + dy).coerceIn(t + minH, 1.0) else b
        )
    }

    val cx = (l + r) / 2
    val cy = (t + b) / 2
    val maxW = when (sx) {
        -1 -> r
        1 -> 1.0 - l
        else -> 2 * minOf(cx, 1.0 - cx)
    }
    val maxH = when (sy) {
        -1 -> b
        1 -> 1.0 - t
        else -> 2 * minOf(cy, 1.0 - cy)
    }

    val k = normalizedRatio(imageAspect, ratio) ?: return box
    val limit = minOf(maxH, maxW / k)
    val desired = when {
        sx == 0 -> wantedH
        sy == 0 -> wantedW / k
        else -> {
            // Project the dragged corner onto the aspect diagonal in pixel space.
            val slope = k * imageAspect
            (wantedW * imageAspect * slope + wantedH) / (slope * slope + 1.0)
        }
    }
    val minimum = MIN_CROP_SCALE * minOf(1.0, 1.0 / k)
    val newH = desired.coerceIn(minOf(minimum, limit), limit)
    val newW = k * newH

    val result = cropBounds(
        when (sx) { -1 -> r - newW; 1 -> l; else -> cx - newW / 2 },
        when (sy) { -1 -> b - newH; 1 -> t; else -> cy - newH / 2 },
        when (sx) { -1 -> r; 1 -> l + newW; else -> cx + newW / 2 },
        when (sy) { -1 -> b; 1 -> t + newH; else -> cy + newH / 2 }
    )
    return if (result.width > 0f && result.height > 0f) result else box
}
