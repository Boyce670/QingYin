package com.boyce.guangjian.grading

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Local straight ARGB and interleaved Face Landmarker pixel coordinates. Discard on cancellation. */
internal fun beautifyPixels(
    pixels: IntArray, width: Int, height: Int, points: FloatArray, settings: Beauty,
    checkActive: () -> Unit
) {
    if (width <= 0 || height <= 0 || width.toLong() * height > pixels.size ||
        points.size < 478 * 2 || points.any { !it.isFinite() }
    ) return
    val skin = settings.smooth > 0f || settings.brighten != 0f || settings.warmth != 0f
    val shape = settings.eyeSize != 0f || settings.eyeSpacing != 0f || settings.eyeY != 0f ||
        settings.noseSize != 0f || settings.noseY != 0f || settings.mouthSize != 0f ||
        settings.mouthY != 0f || settings.slim != 0f
    if (!skin && !shape) return
    checkActive()
    val face = PixelFace(points)
    if (!face.span.isFinite() || face.span < 4f || face.span > 4f * maxOf(width, height)) return

    // Use one stable source for both passes. Tone alone needs no copy.
    val buffer = if (shape || settings.smooth > 0f) IntArray(width * height) else pixels
    if (buffer !== pixels) {
        for (y in 0 until height) {
            if (y % 32 == 0) checkActive()
            pixels.copyInto(buffer, y * width, y * width, (y + 1) * width)
        }
    }
    if (shape) {
        if (skin) face.retouch(pixels, buffer, width, height, settings, checkActive)
        face.reshape(buffer, pixels, width, height, settings, checkActive)
    } else {
        face.retouch(buffer, pixels, width, height, settings, checkActive)
    }
}

private val oval = intArrayOf(
    10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378,
    400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109
)
private val protectedContours = arrayOf(
    intArrayOf(33, 160, 159, 158, 133, 153, 145, 144),
    intArrayOf(263, 387, 386, 385, 362, 380, 374, 373),
    intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46),
    intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276),
    intArrayOf(61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146)
)

private class PixelFace(val points: FloatArray) {
    fun x(i: Int) = points[2 * i]
    fun y(i: Int) = points[2 * i + 1]
    fun distance(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))
    val span = distance(234, 454)
}

private fun ease(t: Float): Float {
    val u = t.coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}

// Scan-convert one row. Only visit pixels near each segment when calculating feathering.
private fun PixelFace.maskRow(
    ids: IntArray, row: Int, mask: FloatArray, cuts: FloatArray, outer: Boolean
) {
    val pad = if (outer) 0f else span * .012f
    val fade = maxOf(1f, span * if (outer) .052f else .026f)
    val reach = pad + fade
    var count = 0
    var a = ids.last()
    for (b in ids) {
        val ax = x(a)
        val ay = y(a)
        val bx = x(b)
        val by = y(b)
        a = b
        if ((ay > row) != (by > row)) cuts[count++] = ax + (row - ay) * (bx - ax) / (by - ay)
    }
    cuts.sort(0, count)
    for (i in 0 until count - 1 step 2) {
        val start = ceil(cuts[i]).toInt().coerceIn(0, mask.size)
        val end = ceil(cuts[i + 1]).toInt().coerceIn(start, mask.size)
        mask.fill(if (outer) 1f else 0f, start, end)
    }
    a = ids.last()
    for (b in ids) {
        val ax = x(a)
        val ay = y(a)
        val bx = x(b)
        val by = y(b)
        a = b
        if (row < minOf(ay, by) - reach || row > maxOf(ay, by) + reach) continue
        val dx = bx - ax
        val dy = by - ay
        val inv = 1f / maxOf(.0001f, dx * dx + dy * dy)
        val start = maxOf(0, (minOf(ax, bx) - reach).toInt())
        val end = minOf(mask.lastIndex, (maxOf(ax, bx) + reach).toInt())
        for (col in start..end) {
            if (mask[col] == 0f) continue
            val u = col - ax
            val v = row - ay
            val t = ((u * dx + v * dy) * inv).coerceIn(0f, 1f)
            val ex = u - t * dx
            val ey = v - t * dy
            val d2 = ex * ex + ey * ey
            if (d2 < reach * reach) {
                mask[col] = minOf(mask[col], ease((kotlin.math.sqrt(d2) - pad) / fade))
            }
        }
    }
}

private fun PixelFace.retouch(
    input: IntArray, out: IntArray, w: Int, h: Int, s: Beauty, checkActive: () -> Unit
) {
    val mask = FloatArray(w)
    val cuts = FloatArray(oval.size)
    val radius = maxOf(1, (span * .009f).roundToInt())
    val offsets = intArrayOf(-1, 1, -w, w, -w - 1, -w + 1, w - 1, w + 1)
    val first = maxOf(0, oval.minOf { y(it) }.toInt())
    val last = minOf(h - 1, oval.maxOf { y(it) }.toInt())
    for (row in first..last) {
        checkActive()
        mask.fill(0f)
        maskRow(oval, row, mask, cuts, true)
        for (contour in protectedContours) maskRow(contour, row, mask, cuts, false)
        for (col in 0 until w) {
            if (mask[col] == 0f) continue
            val index = row * w + col
            val c = input[index]
            if (c ushr 24 == 0) continue
            val r = c ushr 16 and 255
            val g = c ushr 8 and 255
            val b = c and 255
            // Soft chroma and luminance gates leave shadows, saturated objects and highlights alone.
            val luma = (r + 2 * g + b) * .25f
            val amount = mask[col] * ease((r - b + 16f) / 30f) * ease((r - g + 14f) / 19f) *
                ease((g - b + 28f) / 26f) * ease((115f - abs(r - g)) / 48f) *
                ease((luma - 6f) / 35f) * ease((255f - luma) / 36f)
            if (amount == 0f) continue
            val lift = s.brighten * 28f * (1f - abs(luma - 128f) / 170f)
            var dr = lift + s.warmth * 13f
            var dg = lift + s.warmth * 2f
            var db = lift - s.warmth * 15f
            if (s.smooth > 0f) {
                // Two sparse bilateral rings keep cost bounded even on full-resolution crops.
                var weight = 1f
                var sr = 0f
                var sg = 0f
                var sb = 0f
                for (ring in 0..1) {
                    val step = if (ring == 0) 1 else radius
                    if (ring == 1 && radius == 1) break
                    if (col < step || row < step || col >= w - step || row >= h - step) break
                    for (offset in offsets) {
                        val p = input[index + offset * step]
                        if (p ushr 24 == 0) continue
                        val red = (p ushr 16 and 255) - r
                        val green = (p ushr 8 and 255) - g
                        val blue = (p and 255) - b
                        val diff = red * red + 2 * green * green + blue * blue
                        val t = 1f - diff / 6400f
                        if (t <= 0f) continue
                        val k = t * t * if (ring == 0) 1f else .65f
                        weight += k
                        sr += red * k
                        sg += green * k
                        sb += blue * k
                    }
                }
                val mix = .84f * s.smooth / weight
                dr += mix * sr
                dg += mix * sg
                db += mix * sb
            }
            out[index] = (c and -0x1000000) or
                ((r + amount * dr).roundToInt().coerceIn(0, 255) shl 16) or
                ((g + amount * dg).roundToInt().coerceIn(0, 255) shl 8) or
                (b + amount * db).roundToInt().coerceIn(0, 255)
        }
    }
}

private class Deformation(
    val cx: Float, val cy: Float, rx: Float, ry: Float,
    val tx: Float, val ty: Float, scale: Float
) {
    val radius = maxOf(rx, ry)
    val invX = 1f / rx
    val invY = 1f / ry
    val shrink = 1f / (1f + scale) - 1f
}

private fun PixelFace.reshape(
    src: IntArray, dst: IntArray, w: Int, h: Int, s: Beauty, checkActive: () -> Unit
) {
    // Eye corners are stable even when the gaze changes. Resolve the vertical sign for selfies.
    var dx = x(263) + x(362) - x(33) - x(133)
    var dy = y(263) + y(362) - y(33) - y(133)
    if (hypot(dx, dy) < .2f * span) {
        dx = x(454) - x(234)
        dy = y(454) - y(234)
    }
    val length = hypot(dx, dy)
    val ux = dx / length
    val uy = dy / length
    val sign = if ((y(152) - y(10)) * ux < (x(152) - x(10)) * uy) -1f else 1f
    val fields = ArrayList<Deformation>(6)
    fun add(a: Int, b: Int, rx: Float, ry: Float, size: Float, across: Float, up: Float) {
        if (size == 0f && across == 0f && up == 0f) return
        val tx = span * (ux * across + uy * sign * up)
        val ty = span * (uy * across - ux * sign * up)
        fields.add(Deformation(
            (x(a) + x(b)) * .5f + tx, (y(a) + y(b)) * .5f + ty,
            span * rx, span * ry, tx, ty, size
        ))
    }
    add(33, 133, .215f, .152f, .19f * s.eyeSize, -.026f * s.eyeSpacing, .025f * s.eyeY)
    add(362, 263, .215f, .152f, .19f * s.eyeSize, .026f * s.eyeSpacing, .025f * s.eyeY)
    add(1, 1, .19f, .205f, .16f * s.noseSize, 0f, .026f * s.noseY)
    add(61, 291, .29f, .175f, .16f * s.mouthSize, 0f, .03f * s.mouthY)
    add(58, 172, .235f, .345f, 0f, .044f * s.slim, 0f)
    add(288, 397, .235f, .345f, 0f, -.044f * s.slim, 0f)

    val shiftX = FloatArray(w)
    val shiftY = FloatArray(w)
    for (row in 0 until h) {
        checkActive()
        var left = w
        var right = -1
        for (i in fields.indices) {
            val field = fields[i]
            val v = row - field.cy
            if (abs(v) >= field.radius) continue
            val start = maxOf(0, (field.cx - field.radius).toInt())
            val end = minOf(w - 1, (field.cx + field.radius).toInt())
            left = minOf(left, start)
            right = maxOf(right, end)
            for (col in start..end) {
                val u = col - field.cx
                val a = (u * ux + v * uy) * field.invX
                val b = (v * ux - u * uy) * field.invY
                val d2 = a * a + b * b
                if (d2 >= 1f) continue
                val weight = ease((1f - d2) / .84f)
                shiftX[col] += weight * (field.shrink * u - field.tx)
                shiftY[col] += weight * (field.shrink * v - field.ty)
            }
        }
        val base = row * w
        if (left > right) {
            src.copyInto(dst, base, base, base + w)
            continue
        }
        src.copyInto(dst, base, base, base + left)
        src.copyInto(dst, base + right + 1, base + right + 1, base + w)
        for (col in left..right) {
            val sx = shiftX[col]
            val sy = shiftY[col]
            dst[base + col] = if (sx == 0f && sy == 0f) src[base + col]
            else sampleArgb(src, w, h, col + sx, row + sy)
            shiftX[col] = 0f
            shiftY[col] = 0f
        }
    }
}

private fun sampleArgb(p: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
    val fx = x.coerceIn(0f, w - 1f)
    val fy = y.coerceIn(0f, h - 1f)
    val ix = fx.toInt()
    val iy = fy.toInt()
    val i = iy * w + ix
    val j = if (ix + 1 < w) i + 1 else i
    val step = if (iy + 1 < h) w else 0
    val a = p[i]
    val b = p[j]
    val c = p[i + step]
    val d = p[j + step]
    val u = fx - ix
    val v = fy - iy
    var wa = (1f - u) * (1f - v)
    var wb = u * (1f - v)
    var wc = (1f - u) * v
    var wd = u * v
    var alpha = 255
    // Weight straight RGB by coverage to keep transparent colors from leaking into edges.
    if ((a and b and c and d) ushr 24 != 255) {
        wa *= (a ushr 24)
        wb *= (b ushr 24)
        wc *= (c ushr 24)
        wd *= (d ushr 24)
        val sum = wa + wb + wc + wd
        alpha = sum.roundToInt()
        if (alpha == 0) return 0
        wa /= sum
        wb /= sum
        wc /= sum
        wd /= sum
    }
    var color = alpha shl 24
    for (shift in 0..16 step 8) {
        val value = (a ushr shift and 255) * wa + (b ushr shift and 255) * wb +
            (c ushr shift and 255) * wc + (d ushr shift and 255) * wd
        color = color or (value.roundToInt() shl shift)
    }
    return color
}
