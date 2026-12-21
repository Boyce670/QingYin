package com.boyce.guangjian.grading

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal data class CroppedPhoto(val box: CropBox, val bitmap: Bitmap, val format: CropFormat = CropFormat.FREE)

/**
 * Owned by the open editor, so cancelling or dismissing the operation disposes
 * its coroutine. Commit only once both the full crop decision and preview exist.
 */
@Composable
internal fun SmartCropOverlay(
    original: Bitmap, showing: Bitmap, edits: Edits, info: PhotoInfo, films: SpectralLooks,
    apply: (CroppedPhoto, Bitmap, Boolean) -> Unit, abort: (Int) -> Unit
) {
    val context = LocalContext.current.applicationContext
    var stage by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<CropBox?>(null) }
    val lock = remember { Animatable(0f) }
    val zoom = remember { Animatable(0f) }
    val finish = remember { Animatable(0f) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    // The AI always measures the unframed image. Keep the current grade in view when possible.
    val scanImage = if (showing.width == original.width && showing.height == original.height &&
        edits.mark == Signature()) showing else original
    LaunchedEffect(original) {
        try {
            val detection = withContext(Dispatchers.Default) {
                detectCrop(context, original) { stage = it }
            }
            val box = withContext(Dispatchers.Default) {
                autoCrop(original.width.toFloat() / original.height, detection.faces,
                    detection.subjects, detection.saliency)
            }
            val bounds = box.pixels(original.width, original.height)
            if (bounds.width() == original.width && bounds.height() == original.height) {
                abort(R.string.crop_keep)
                return@LaunchedEffect
            }
            target = box
            stage = 4
            val (bitmap, output) = coroutineScope {
                launch { lock.animateTo(1f, tween(310, easing = FastOutSlowInEasing)) }
                withContext(Dispatchers.Default) {
                    val bitmap = Bitmap.createBitmap(original, bounds.left, bounds.top, bounds.width(), bounds.height())
                    bitmap to bitmap.renderPreview(edits, info, films, context.resources, box)
                }
            }
            result = output
            zoom.animateTo(1f, tween(370, easing = FastOutSlowInEasing))
            finish.animateTo(1f, tween(135))
            ensureActive()
            apply(CroppedPhoto(box, bitmap), output, detection.degraded)
        } catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { abort(R.string.grade_memory) }
        catch (_: LinkageError) { abort(R.string.crop_error) }
        catch (_: Exception) { abort(R.string.crop_error) }
    }
    val label = stringResource(when (stage) {
        0 -> R.string.crop_start
        1 -> R.string.crop_faces
        2 -> R.string.crop_subjects
        3 -> R.string.crop_balance
        else -> R.string.crop_frame
    })
    Box(Modifier.fillMaxSize().background(BrandColors.background), contentAlignment = Alignment.Center) {
        CropViewfinder(scanImage, target, lock, zoom)
        result?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { alpha = finish.value },
                contentScale = ContentScale.Fit)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)
            .graphicsLayer { alpha = 1f - finish.value }
            .background(Color(0xe61a1a1d), RoundedCornerShape(24.dp))
            .padding(horizontal = 15.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = Color(0xffaeddd6))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}

@Composable
private fun CropViewfinder(
    bitmap: Bitmap, target: CropBox?, lock: Animatable<Float, AnimationVector1D>,
    zoom: Animatable<Float, AnimationVector1D>
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val pulse = rememberInfiniteTransition(label = "Viewfinder").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1050, easing = LinearEasing), RepeatMode.Reverse), label = "Scan")
    val scanColor = Color(0xffaeddd6)
    Canvas(Modifier.fillMaxSize()) {
        fun fit(w: Float, h: Float): Rect {
            val scale = minOf(size.width / w, size.height / h)
            val half = Offset(w * scale * .5f, h * scale * .5f)
            return Rect(center - half, center + half)
        }
        val full = fit(image.width.toFloat(), image.height.toFloat())
        val chosen = target?.let {
            Rect(full.left + full.width * it.left, full.top + full.height * it.top,
                full.left + full.width * it.right, full.top + full.height * it.bottom)
        } ?: full
        val t = zoom.value
        val progress = lock.value
        val frame = lerp(chosen, fit(chosen.width, chosen.height), t)
        val scale = frame.width / chosen.width
        val origin = frame.topLeft - (chosen.topLeft - full.topLeft) * scale
        val window = lerp(full.deflate(full.minDimension * (.028f + .012f * pulse.value)), frame, progress)
        val clip = lerp(full, frame, t)
        clipRect(clip.left, clip.top, clip.right, clip.bottom) {
            drawImage(image, dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                dstSize = IntSize((full.width * scale).roundToInt().coerceAtLeast(1),
                    (full.height * scale).roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.Medium)
            val shade = Color.Black.copy(alpha = .58f * progress)
            if (progress > 0f && t < 1f) {
                drawRect(shade, clip.topLeft, Size(clip.width, (window.top - clip.top).coerceAtLeast(0f)))
                drawRect(shade, Offset(clip.left, window.bottom), Size(clip.width, (clip.bottom - window.bottom).coerceAtLeast(0f)))
                drawRect(shade, Offset(clip.left, window.top), Size((window.left - clip.left).coerceAtLeast(0f), window.height))
                drawRect(shade, window.topRight, Size((clip.right - window.right).coerceAtLeast(0f), window.height))
            }
            if (progress < 1f) {
                val y = full.top + full.height * pulse.value
                val glow = scanColor.copy(alpha = .24f * (1f - progress))
                val radius = full.height * .16f
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, glow, Color.Transparent),
                    startY = y - radius, endY = y + radius))
                drawLine(scanColor.copy(alpha = .86f * (1f - progress)), Offset(full.left, y), Offset(full.right, y), 1.dp.toPx())
            }
            val grid = Color.White.copy(alpha = (.20f + .35f * progress) * (1 - t))
            drawRect(grid, window.topLeft, window.size, style = Stroke(1.dp.toPx()))
            for (n in 1..2) {
                val x = window.left + window.width * n / 3
                val y = window.top + window.height * n / 3
                drawLine(grid, Offset(x, window.top), Offset(x, window.bottom), .7.dp.toPx())
                drawLine(grid, Offset(window.left, y), Offset(window.right, y), .7.dp.toPx())
            }
            val arm = minOf(22.dp.toPx(), window.minDimension * .17f)
            val color = scanColor.copy(alpha = 1f - t)
            fun corner(p: Offset, x: Float, y: Float) {
                drawLine(color, p, p + Offset(x * arm, 0f), 2.5.dp.toPx(), StrokeCap.Round)
                drawLine(color, p, p + Offset(0f, y * arm), 2.5.dp.toPx(), StrokeCap.Round)
            }
            corner(window.topLeft, 1f, 1f)
            corner(window.topRight, -1f, 1f)
            corner(window.bottomLeft, 1f, -1f)
            corner(window.bottomRight, -1f, -1f)
        }
    }
}
