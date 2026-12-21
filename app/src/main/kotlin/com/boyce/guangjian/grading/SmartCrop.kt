// Composition scoring adapted from DokaCam, com/dokacam/camera/ai/CompositionAnalyzer.kt
// (evaluateComposition). Copyright (c) 2026 Wen-jh. MIT License.
package com.boyce.guangjian.grading

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.round

/** Normalized image coordinates, with the origin at the top left. */
internal data class CropBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

private fun CropBox.clipped(): CropBox? {
    if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) return null
    return CropBox(maxOf(0f, left), maxOf(0f, top), minOf(1f, right), minOf(1f, bottom))
        .takeIf { it.width > 0f && it.height > 0f }
}

private fun List<CropBox>.envelope() = CropBox(
    minOf { it.left }, minOf { it.top }, maxOf { it.right }, maxOf { it.bottom }
)

private val CropBox.cx get() = (left.toDouble() + right) / 2
private val CropBox.cy get() = (top.toDouble() + bottom) / 2

/** Both aspects are pixel width / height. Only the geometry below uses normalized units. */
internal fun suggestCrop(
    imageAspect: Float,
    targetAspect: Float,
    faces: List<CropBox>,
    subjects: List<CropBox>,
    saliency: CropBox?
): CropBox = searchCrop(imageAspect, targetAspect, faces, subjects, saliency)

/** Choose both the output aspect and framing from the detected scene. */
internal fun autoCrop(
    imageAspect: Float,
    faces: List<CropBox>,
    subjects: List<CropBox>,
    saliency: CropBox?
): CropBox = searchCrop(imageAspect, null, faces, subjects, saliency)

private fun searchCrop(
    imageAspect: Float,
    targetAspect: Float?,
    faces: List<CropBox>,
    subjects: List<CropBox>,
    saliency: CropBox?
): CropBox {
    val full = CropBox(0f, 0f, 1f, 1f)
    if (!imageAspect.isFinite() || imageAspect <= 0f) return full
    if (targetAspect != null && (!targetAspect.isFinite() || targetAspect <= 0f)) return full
    val fixed = targetAspect?.let { it.toDouble() / imageAspect }
    val heads = faces.mapNotNull { it.clipped() }.distinct()
    val objects = subjects.mapNotNull { it.clipped() }.distinct().ifEmpty {
        if (heads.isEmpty()) listOfNotNull(saliency?.clipped()) else emptyList()
    }
    val targets = heads + objects
    if (targets.isEmpty()) {
        val ratio = fixed ?: 1.0
        val maxWidth = ratio.coerceIn(1e-7, 1.0)
        val maxHeight = (1.0 / ratio).coerceIn(1e-7, 1.0)
        val preferred = if (abs(ratio - 1.0) < 1e-5) 0.94 else 1.0
        val x = ((1 - maxWidth * preferred) / 2).toFloat()
        val y = ((1 - maxHeight * preferred) / 2).toFloat()
        return CropBox(x, y, 1f - x, 1f - y)
    }

    val group = targets.envelope()
    val focus = if (heads.isEmpty()) group else heads.envelope()
    val primary = targets.maxWith(compareBy<CropBox> { it.width * it.height }
        .thenBy { it.left }.thenBy { it.top }.thenBy { it.width })
    var best: CropBox? = null
    var bestScore: CropScore? = null
    if (fixed == null && group.width >= 0.96f && group.height >= 0.96f) return full

    // Blend the detection envelope with the original canvas so a narrow face
    // or a row of people does not force an excessively narrow or wide crop.
    fun shape(box: CropBox) = ((0.5 + box.width) / (0.5 + box.height)).coerceIn(0.72, 1 / 0.72)
    val adaptive = shape(group).coerceIn(group.width.toDouble(), 1.0 / group.height)
    val ratios: Set<Double> = if (fixed != null) setOf(fixed) else buildSet {
        add(1.0)
        add(adaptive)
        add(shape(focus))
        for (aspect in listOf(0.75, 0.8, 1.0, 1.25, 4.0 / 3, 1.5, 16.0 / 9)) {
            add(aspect / imageAspect)
        }
    }
    for (ratio in ratios) {
        // Keep Float edges distinct even for extreme aspect ratios.
        val maxWidth = ratio.coerceIn(1e-7, 1.0)
        val maxHeight = (1.0 / ratio).coerceIn(1e-7, 1.0)
        val preferred = if (abs(ratio - 1.0) < 1e-5) 0.94 else 1.0
        // A smaller crop is always contained in some maximum-size crop. Once the
        // group no longer fits, shrinking cannot improve retention. At maximum
        // size only one axis slides, so we can try every overlap breakpoint.
        for (step in 0..8) {
            val scale = 1.0 - step * 0.02
            val w = maxWidth * scale
            val h = maxHeight * scale
            if ((fixed == null || step > 0) && (group.width > w || group.height > h)) break
            if (fixed == null && w * h < 0.68) break
            val penalty = if (fixed != null) {
                80 * abs(scale - preferred)
            } else {
                // Prefer a modest trim and a shape that follows the scene.
                55 * abs(ln(ratio / adaptive)) + 65 * abs(w * h - 0.82)
            }
            fun origins(span: Double, horizontal: Boolean): Set<Double> {
                if (span == 1.0) return setOf(0.0)
                val starts = mutableSetOf<Double>()
                val low = maxOf(0.0, (if (horizontal) group.right else group.bottom) - span)
                val high = minOf(1.0 - span, (if (horizontal) group.left else group.top).toDouble())
                fun add(value: Double) {
                    starts.add(if (low <= high) value.coerceIn(low, high) else value.coerceIn(0.0, 1.0 - span))
                }
                fun center(box: CropBox) = if (horizontal) box.cx else box.cy
                add((1 - span) / 2)
                add(center(group) - span / 2)
                for (anchor in listOf(focus, primary)) {
                    add(center(anchor) - span / 3)
                    add(center(anchor) - span / 2)
                    add(center(anchor) - 2 * span / 3)
                }
                for (box in if (low > high) targets else listOf(group)) {
                    val start = (if (horizontal) box.left else box.top).toDouble()
                    val end = (if (horizontal) box.right else box.bottom).toDouble()
                    add(start)
                    add(end - span)
                    add(start - span)
                    add(end)
                    add(center(box) - span / 2)
                }
                return starts
            }
            val xs = origins(w, true)
            val ys = origins(h, false)
            for (x in xs) for (y in ys) {
                val crop = CropBox(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
                val score = CropScore(
                    crop.retention(heads), crop.retention(objects),
                    crop.composition(focus, primary, heads) - penalty
                )
                if (bestScore == null || score > bestScore) {
                    best = crop
                    bestScore = score
                }
            }
        }
    }
    return checkNotNull(best)
}

private data class CropScore(val faces: Double, val subjects: Double, val composition: Double) :
    Comparable<CropScore> {
    override fun compareTo(other: CropScore): Int {
        if (faces != other.faces) return faces.compareTo(other.faces)
        if (subjects != other.subjects) return subjects.compareTo(other.subjects)
        return composition.compareTo(other.composition)
    }
}

// Each complete detection outweighs the sum of all fractional gains.
private fun CropBox.retention(boxes: List<CropBox>): Double {
    var visible = 0.0
    var whole = 0
    for (box in boxes) {
        if (left <= box.left && top <= box.top && right >= box.right && bottom >= box.bottom) {
            whole++
        } else {
            val w = (minOf(right, box.right) - maxOf(left, box.left)).coerceAtLeast(0f)
            val h = (minOf(bottom, box.bottom) - maxOf(top, box.top)).coerceAtLeast(0f)
            visible += (w.toDouble() / box.width) * (h.toDouble() / box.height)
        }
    }
    return whole.toDouble() * (boxes.size + 1) + round(visible * 1e6) / 1e6
}

// DokaCam's distance bands and weights, evaluated in each candidate's coordinates.
// Frame the group together, using the largest detection for the subject area.
private fun CropBox.composition(focus: CropBox, primary: CropBox, heads: List<CropBox>): Double {
    val x = (focus.cx - left) / width
    val y = (focus.cy - top) / height
    fun third(v: Double) = minOf(abs(v - 1.0 / 3), abs(v - 2.0 / 3))
    val distance = hypot(third(x), third(y))
    val thirds = when {
        distance < 0.06 -> 100
        distance < 0.12 -> 85
        distance < 0.20 -> 65
        distance < 0.30 -> 45
        else -> 30
    }
    val center = hypot(x - 0.5, y - 0.5)
    val bonus = when {
        center < 0.05 -> 25
        center < 0.10 -> 12
        else -> 0
    }
    val area = (primary.width.toDouble() / width) * (primary.height.toDouble() / height)
    val size = when {
        area < 0.04 -> 35
        area < 0.10 -> 55
        area <= 0.55 -> 95
        area > 0.85 -> 50
        else -> 80
    }
    val gaze = if (heads.isEmpty()) 70.0 else heads.sumOf {
        val fx = (it.cx - left) / width
        if (fx > 0.30 && fx < 0.70) 80.0 else 65.0
    } / heads.size
    // Leave breathing room when a face fits but touches the crop boundary.
    val padding = heads.minOfOrNull {
        minOf((it.left - left) / width, (right - it.right) / width,
            (it.top - top) / height, (bottom - it.bottom) / height)
    } ?: 0.05f
    val crowding = (0.05 - padding.coerceAtLeast(0f)).coerceAtLeast(0.0)
    // Prefer the upper third for faces and avoid sliding symmetric groups off center.
    val balance = if (heads.isEmpty()) center else abs(x - 0.5) + abs(y - 1.0 / 3)
    return thirds * 0.45 + bonus * 0.10 + size * 0.30 + gaze * 0.15 - 24 * balance - 240 * crowding
}
