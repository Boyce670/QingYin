package com.boyce.guangjian.grading

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Animatable
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
internal fun PhotoHome(
    arrival: State<Float>,
    dark: Boolean, toggleTheme: () -> Unit, choosePhoto: () -> Unit, importCamera: () -> Unit,
    composePhotos: () -> Unit
) {
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val enabled = motion?.scaleFactor != 0f
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val height = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding()
        val compact = height < 480.dp
        val artWidth = (height * .38f).coerceIn(184.dp, 264.dp)
        val landed by remember(arrival) { derivedStateOf { arrival.value >= 1f } }
        val revealing by remember(arrival) { derivedStateOf { homeReveal(arrival.value) > 0f } }
        val visible = !enabled || compact || revealing
        fun revealFrom(offset: Dp): Modifier {
            if (compact || !enabled || landed) return Modifier
            return Modifier.graphicsLayer {
                val progress = homeReveal(arrival.value)
                alpha = progress
                translationY = offset.toPx() * (1f - progress)
            }
        }
        Column(
            // Scroll clips its viewport. Keep it outside all padding so the logo can fill the screen.
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets).padding(top = 56.dp)
                .padding(start = 24.dp, end = 24.dp, bottom = if (compact) 16.dp else 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (!compact) {
                Box(Modifier.size(artWidth * .83f).zIndex(1f), contentAlignment = Alignment.Center) {
                    HomeGlassLogo(dark, enabled, if (!enabled || landed) null else arrival, Modifier.fillMaxSize(.76f))
                }
            }
            Column(revealFrom(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.app_name), color = BrandColors.text,
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_subtitle), color = BrandColors.muted,
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(if (compact) 22.dp else 40.dp))
                Button(
                    onClick = choosePhoto, enabled = visible,
                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 60.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.album_title), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = importCamera, enabled = visible,
                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 60.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Icon(Icons.Default.PhotoCamera, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.cam_import), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = composePhotos, enabled = visible,
                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 60.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Icon(Icons.Default.Layers, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.stack_title), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        FilledIconButton(
            onClick = toggleTheme, enabled = visible,
            modifier = Modifier.align(Alignment.TopEnd).padding(insets).then(revealFrom(0.dp))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.medium,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = BrandColors.accent
            )
        ) {
            Icon(
                if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                stringResource(if (dark) R.string.theme_light else R.string.theme_dark),
                Modifier.size(21.dp)
            )
        }
    }
}

// Ease in logarithmic size so the front-facing Q slows down as it reaches its exact slot.
internal fun homeLogoScale(progress: Float): Float {
    val remaining = 1f - progress.coerceIn(0f, 1f)
    return 16f.pow(remaining * remaining)
}

// Overlap the controls with the zoom without cutting short the logo projection.
internal fun homeReveal(progress: Float): Float {
    val t = ((progress - .40f) / .42f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// The dark preview has a second, faint highlight pass. Keep the same animation
// running across theme switches and lift its opacity and midtones in place.
private val glassOnDark by lazy {
    ColorMatrixColorFilter(ColorMatrix().apply { setScale(1.08f, 1.08f, 1.08f, 1.13f) })
}

@Composable
private fun HomeGlassLogo(dark: Boolean, enabled: Boolean, arrival: State<Float>?, modifier: Modifier) {
    val context = LocalContext.current
    // A fresh drawable shows the initial Q when system animations are disabled
    // mid-loop. Animated WebP is decoded by Android as it plays.
    val logo = remember(context, enabled) {
        requireNotNull(context.getDrawable(R.drawable.home_glass))
    }
    // Draw a high-resolution still directly at its projected size. Scaling a logo-sized
    // graphics layer instead would magnify the low-resolution loop and its compression.
    val projection = if (arrival == null) Modifier else {
        val still = ImageBitmap.imageResource(R.drawable.home_arrival)
        val tint = if (dark) glassOnDark.asComposeColorFilter() else null
        Modifier.drawWithContent {
            val side = (size.width * homeLogoScale(arrival.value)).roundToInt()
            drawImage(still, dstOffset = IntOffset((size.width.toInt() - side) / 2, (size.height.toInt() - side) / 2),
                dstSize = IntSize(side, side), colorFilter = tint, filterQuality = FilterQuality.Low)
        }
    }
    AndroidView(
        factory = { ImageView(it) },
        modifier = modifier.then(projection),
        update = {
            if (it.drawable !== logo) it.setImageDrawable(logo)
            it.colorFilter = if (dark) glassOnDark else null
        }
    )
    if (enabled && arrival == null && logo is Animatable) {
        LifecycleResumeEffect(logo) {
            logo.start()
            onPauseOrDispose { logo.stop() }
        }
    }
}
