package com.boyce.guangjian.grading

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

/** Scale relative to the centered Fit image, with translation in viewport pixels. */
internal data class PreviewTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun applyGesture(
        viewport: IntSize,
        image: IntSize,
        centroid: Offset,
        pan: Offset,
        zoom: Float
    ): PreviewTransform {
        if (viewport.width <= 0 || viewport.height <= 0 || image.width <= 0 || image.height <= 0) {
            return this
        }
        val nextScale = (scale * zoom).coerceIn(1f, 5f)
        if (nextScale == 1f) return PreviewTransform()

        // Keep the image point under the previous centroid at centroid + pan.
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val focus = centroid - center
        val translation = offset + (offset - focus) * (nextScale / scale - 1f) + pan

        val fit = minOf(viewport.width.toDouble() / image.width, viewport.height.toDouble() / image.height)
        fun clamp(value: Float, source: Int, available: Int): Float {
            val excess = source * fit * nextScale - available
            if (excess <= 0.0) return 0f
            val limit = (excess / 2).toFloat()
            return value.coerceIn(-limit, limit)
        }
        return PreviewTransform(
            nextScale,
            Offset(
                clamp(translation.x, image.width, viewport.width),
                clamp(translation.y, image.height, viewport.height)
            )
        )
    }
}
