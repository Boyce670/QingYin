package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun CropEditor(
    original: Bitmap, source: IntSize, previous: CroppedPhoto?, edits: Edits,
    info: PhotoInfo, films: SpectralLooks, cancel: () -> Unit,
    commit: (CroppedPhoto?, Bitmap?) -> Unit
) {
    val context = LocalContext.current
    val aspect = source.width.toFloat() / source.height
    var selection by remember { mutableStateOf(previous?.box ?: fullCrop) }
    var format by remember { mutableStateOf(previous?.format ?: CropFormat.FREE) }
    var analyzing by remember { mutableStateOf(false) }
    val snapped = format.snap(selection, source.width, source.height)
    val area = snapped.pixels(source.width, source.height)
    fun notify(id: Int) = Toast.makeText(context, id, Toast.LENGTH_SHORT).show()
    fun dismiss() {
        if (analyzing) analyzing = false else cancel()
    }
    fun applySelection() {
        if (area.width() == source.width && area.height() == source.height) {
            commit(null, null)
            return
        }
        if (previous?.box == snapped) {
            commit(previous.copy(format = format), null)
            return
        }
        val r = snapped.pixels(original.width, original.height)
        try {
            val bitmap = Bitmap.createBitmap(original, r.left, r.top, r.width(), r.height())
            commit(CroppedPhoto(snapped, bitmap, format), null)
        } catch (_: OutOfMemoryError) { notify(R.string.grade_memory) }
    }
    // Work on the complete, oriented photo. The frame and watermark are laid out after cropping.
    val showing by produceState(original, original, edits.grade, edits.portrait) {
        if (edits.grade == Grade() && edits.portrait == null) return@produceState
        try {
            value = withContext(Dispatchers.Default) {
                original.renderPreview(Edits(grade = edits.grade, portrait = edits.portrait), info, films, context.resources)
            }
        } catch (e: CancellationException) { throw e }
          catch (_: OutOfMemoryError) { notify(R.string.grade_memory) }
          catch (_: Exception) { notify(R.string.grade_previewfail) }
    }

    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false
    )) {
        com.boyce.guangjian.SystemBarIcons((LocalView.current.parent as? DialogWindowProvider)?.window)
        Surface(Modifier.fillMaxSize(), color = BrandColors.background, contentColor = BrandColors.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 10.dp)) {
                    IconButton(::dismiss, Modifier.align(Alignment.CenterStart)) {
                        Icon(Icons.Default.Close, stringResource(R.string.grade_cancel))
                    }
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.crop_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.crop_size, area.width(), area.height()),
                            style = MaterialTheme.typography.labelSmall, color = BrandColors.muted)
                    }
                    if (!analyzing) Button(::applySelection, Modifier.align(Alignment.CenterEnd),
                        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text(stringResource(R.string.crop_apply))
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val landscape = maxWidth >= 550.dp && maxWidth > maxHeight
                    val canvas: @Composable (Modifier) -> Unit = { modifier ->
                        Box(modifier) {
                            if (analyzing) {
                                SmartCropOverlay(original, showing, edits, info, films,
                                    apply = { crop, output, degraded ->
                                        if (degraded) notify(R.string.crop_degraded)
                                        commit(crop, output)
                                    },
                                    abort = { message -> analyzing = false; notify(message) })
                            } else {
                                CropCanvas(showing, selection, aspect, format.ratio(aspect)) { selection = it }
                            }
                        }
                    }
                    val tools: @Composable () -> Unit = {
                        CropTools(format, aspect, analyzing, onRatio = { next ->
                            format = next
                            next.ratio(aspect)?.let { selection = selection.fitRatio(aspect, it) }
                        }, auto = { analyzing = !analyzing }, reset = {
                            format = CropFormat.FREE
                            selection = fullCrop
                        })
                    }
                    if (landscape) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        canvas(Modifier.weight(1f).fillMaxHeight())
                        Box(Modifier.width(282.dp)) { tools() }
                    } else Column(Modifier.fillMaxSize()) {
                        canvas(Modifier.weight(1f).fillMaxWidth())
                        tools()
                    }
                }
            }
        }
    }
}

@Composable
private fun CropTools(
    format: CropFormat, aspect: Float, analyzing: Boolean,
    onRatio: (CropFormat) -> Unit, auto: () -> Unit, reset: () -> Unit
) {
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, format.ordinal - 2))
    LaunchedEffect(format) {
        if (format.ordinal !in scroll.layoutInfo.visibleItemsInfo.map { it.index })
            scroll.animateScrollToItem(maxOf(0, format.ordinal - 1))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(BrandColors.surface)
        .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalButton(auto, colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = BrandColors.mint.copy(alpha = .14f), contentColor = BrandColors.mint),
                contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(if (analyzing) Icons.Default.Close else Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (analyzing) R.string.grade_cancel else R.string.crop_smart))
            }
            TextButton(reset, enabled = !analyzing) {
                Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.crop_reset))
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), state = scroll,
            contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(CropFormat.entries.size) { index ->
                val item = CropFormat.entries[index]
                val selected = format == item
                val tint = if (selected) BrandColors.accent else BrandColors.muted
                val label = when (item) {
                    CropFormat.FREE -> stringResource(R.string.crop_free)
                    CropFormat.ORIGINAL -> stringResource(R.string.crop_original)
                    else -> "${item.x}:${item.y}"
                }
                Column(Modifier.width(62.dp).height(70.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (selected) tint.copy(alpha = .16f) else MaterialTheme.colorScheme.surfaceContainer)
                    .selectable(selected, !analyzing, Role.RadioButton) { onRatio(item) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val ratio = item.ratio(aspect)
                    if (ratio == null) Icon(Icons.Default.CropFree, null, Modifier.size(26.dp), tint = tint)
                    else Canvas(Modifier.size(26.dp)) {
                        val w = size.width * minOf(1f, ratio)
                        val h = size.height * minOf(1f, 1f / ratio)
                        drawRect(tint, center - Offset(w / 2, h / 2), Size(w, h),
                            style = Stroke(if (selected) 2.dp.toPx() else 1.4.dp.toPx()))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(label, color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        Text(stringResource(R.string.crop_hint), color = BrandColors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

private fun canvasPhoto(width: Float, height: Float, aspect: Float, pad: Float): Rect {
    val available = minOf(pad, minOf(width, height) * .15f)
    val w = minOf(width - 2 * available, (height - 2 * available) * aspect)
    val h = w / aspect
    return Rect(Offset((width - w) / 2, (height - h) / 2), Size(w, h))
}

private fun Rect.selectionBox(box: CropBox) = Rect(
    left + width * box.left, top + height * box.top, left + width * box.right, top + height * box.bottom
)

private fun Rect.hit(p: Offset, margin: Float): CropHandle? {
    if (!inflate(margin).contains(p)) return null
    fun side(v: Float, low: Float, high: Float): Int {
        val limit = minOf(margin, (high - low) * .3f)
        return when {
            v <= low + limit -> -1
            v >= high - limit -> 1
            else -> 0
        }
    }
    val x = side(p.x, left, right)
    val y = side(p.y, top, bottom)
    return CropHandle.entries.first { it.sx == x && it.sy == y }
}

@Composable
private fun CropCanvas(
    bitmap: Bitmap, selection: CropBox, aspect: Float, ratio: Float?, change: (CropBox) -> Unit
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val current by rememberUpdatedState(selection)
    val label = stringResource(R.string.crop_area)
    val handle = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = label }
        .pointerInput(aspect, ratio) {
            // A crop drag belongs to the finger that started it. A second pointer
            // cancels the entire drag, even if one finger stays down after a pinch.
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val start = current
                val full = canvasPhoto(size.width.toFloat(), size.height.toFloat(), aspect, 19.dp.toPx())
                val grip = full.selectionBox(start).hit(down.position, 24.dp.toPx())
                    ?: return@awaitEachGesture
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent()
                    val finger = event.changes.singleOrNull()
                    if (finger == null || finger.id != down.id || finger.isConsumed) {
                        if (dragging) change(start)
                        break
                    }
                    finger.consume()
                    if (!finger.pressed) break
                    val delta = finger.position - down.position
                    if (!dragging && delta.getDistance() <= viewConfiguration.touchSlop) continue
                    dragging = true
                    change(start.dragCrop(grip, delta.x / full.width, delta.y / full.height, aspect, ratio))
                }
            }
        }) {
        val full = canvasPhoto(size.width, size.height, aspect, 19.dp.toPx())
        val box = full.selectionBox(selection)
        drawImage(image, dstOffset = IntOffset(full.left.roundToInt(), full.top.roundToInt()),
            dstSize = IntSize(full.width.roundToInt().coerceAtLeast(1), full.height.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium)
        val shade = Color.Black.copy(alpha = .58f)
        fun shade(l: Float, t: Float, r: Float, b: Float) {
            if (l < r && t < b) drawRect(shade, Offset(l, t), Size(r - l, b - t))
        }
        shade(full.left, full.top, full.right, box.top)
        shade(full.left, box.bottom, full.right, full.bottom)
        shade(full.left, box.top, box.left, box.bottom)
        shade(box.right, box.top, full.right, box.bottom)
        for (i in 1..2) {
            val x = box.left + i * box.width / 3
            val y = box.top + i * box.height / 3
            drawLine(Color.White.copy(alpha = .62f), Offset(x, box.top), Offset(x, box.bottom), .7.dp.toPx())
            drawLine(Color.White.copy(alpha = .62f), Offset(box.left, y), Offset(box.right, y), .7.dp.toPx())
        }
        drawRect(Color.Black.copy(alpha = .28f), box.topLeft, box.size, style = Stroke(2.dp.toPx()))
        drawRect(Color.White, box.topLeft, box.size, style = Stroke(1.dp.toPx()))
        val arm = minOf(18.dp.toPx(), box.minDimension * .18f)
        fun grip(p: Offset, vector: Offset) {
            drawLine(Color.Black.copy(alpha = .5f), p, p + vector, 5.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, p, p + vector, 3.dp.toPx(), StrokeCap.Round)
        }
        for (corner in listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight)) {
            grip(corner, Offset(if (corner.x == box.left) arm else -arm, 0f))
            grip(corner, Offset(0f, if (corner.y == box.top) arm else -arm))
        }
        for (point in listOf(box.topCenter, box.centerLeft, box.bottomCenter, box.centerRight)) {
            drawCircle(Color.White, minOf(4.dp.toPx(), arm * .4f), point)
            drawCircle(handle, minOf(2.5.dp.toPx(), arm * .25f), point)
        }
    }
}
