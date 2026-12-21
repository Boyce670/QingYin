package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.boyce.guangjian.R
import kotlinx.coroutines.*

@Composable
internal fun PreviewButton(expanded: Boolean, change: () -> Unit) {
    IconButton(onClick = change) {
        Icon(if (expanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
            stringResource(if (expanded) R.string.viewer_exit else R.string.viewer_open),
            Modifier.size(32.dp).background(Color.Black.copy(alpha = .40f), CircleShape).padding(5.dp),
            tint = Color.White)
    }
}

// Only show the original after a deliberate hold. A quick tap never flashes the original.
internal fun Modifier.previewTaps(
    enabled: Boolean, compare: (Boolean) -> Unit, tap: () -> Unit,
    viewport: IntSize = IntSize.Zero, doubleTap: ((Offset) -> Unit)? = null
): Modifier = pointerInput(enabled, viewport, doubleTap != null) {
    if (!enabled) return@pointerInput
    detectTapGestures(
        onTap = { tap() }, onDoubleTap = doubleTap,
        onLongPress = { compare(true) },
        onPress = { try { tryAwaitRelease() } finally { compare(false) } }
    )
}

@Composable
internal fun PhotoViewer(
    uri: Uri, original: Bitmap, preview: Bitmap, edits: Edits, crop: CropBox?,
    info: PhotoInfo, films: SpectralLooks, exit: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    // The editor stays mounted underneath, including its scroll positions and open sub-panel.
    Dialog(onDismissRequest = exit, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        // Show the existing render straight away. Re-read only larger photos, at a bounded size.
        val detail by produceState<Bitmap?>(null, uri, edits, crop) {
            if (maxOf(original.width, original.height) < 1200) return@produceState
            delay(180)
            try {
                value = withContext(Dispatchers.IO) {
                    val grade = PhotoGrade(edits.grade, films)
                    context.renderPhoto(uri, edits, grade, info, crop, previewEdge = 2400)
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { /* The current preview remains usable. */ }
              catch (_: OutOfMemoryError) { /* Keep the smaller bitmap. */ }
              catch (_: LinkageError) { /* Keep the existing graded preview. */ }
        }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        var transform by remember(viewport) { mutableStateOf(PreviewTransform()) }
        var held by remember { mutableStateOf(false) }
        var showButton by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            delay(2400)
            showButton = false
        }
        val imageSize = IntSize(preview.width, preview.height)
        val exitText = stringResource(R.string.viewer_exit)
        val resetText = stringResource(R.string.viewer_reset)
        val currentExit by rememberUpdatedState(exit)
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().displayCutoutPadding().clipToBounds()
                .onSizeChanged { viewport = it }
                .semantics {
                    onClick(exitText) { currentExit(); true }
                    customActions = listOf(CustomAccessibilityAction(resetText) {
                        transform = PreviewTransform()
                        true
                    })
                }
                .pointerInput(viewport, imageSize) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        showButton = false
                        transform = transform.applyGesture(viewport, imageSize, centroid, pan, zoom)
                    }
                }
                .previewTaps(true, { held = it }, { currentExit() }, viewport) { point ->
                    showButton = false
                    transform = if (transform.scale > 1f) PreviewTransform()
                        else transform.applyGesture(viewport, imageSize, point, Offset.Zero, 2.5f)
                }
            ) {
                val shown = if (held) original else detail ?: preview
                Image(shown.asImageBitmap(), stringResource(R.string.grade_hold),
                    Modifier.fillMaxSize().graphicsLayer {
                        val pose = if (held) transform.applyGesture(viewport,
                            IntSize(original.width, original.height), Offset.Zero, Offset.Zero, 1f)
                            else transform
                        scaleX = pose.scale
                        scaleY = pose.scale
                        translationX = pose.offset.x
                        translationY = pose.offset.y
                    }, contentScale = ContentScale.Fit)
            }
            if (held) Text(stringResource(R.string.grade_before), color = Color.White, modifier =
                Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(12.dp)
                    .background(Color.Black.copy(alpha = .65f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 5.dp))
            AnimatedVisibility(showButton && !held, modifier = Modifier.align(Alignment.TopEnd)
                .safeDrawingPadding().padding(8.dp), enter = fadeIn(), exit = fadeOut()) {
                PreviewButton(true, exit)
            }
        }
    }
}
