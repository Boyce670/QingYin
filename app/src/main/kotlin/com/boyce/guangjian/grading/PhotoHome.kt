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
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R

@Composable
internal fun PhotoHome(
    dark: Boolean, toggleTheme: () -> Unit, choosePhoto: () -> Unit, importCamera: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val compact = maxHeight < 480.dp
        val artWidth = (maxHeight * .38f).coerceIn(184.dp, 264.dp)
        Column(
            Modifier.fillMaxSize().padding(top = 56.dp).verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = if (compact) 16.dp else 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (!compact) {
                Box(Modifier.size(artWidth * .83f), contentAlignment = Alignment.Center) {
                    HomeGlassLogo(dark, Modifier.fillMaxSize(.76f))
                }
            }
            Text(
                stringResource(R.string.home_title), color = BrandColors.text,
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
                onClick = choosePhoto,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 60.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(Icons.Default.PhotoLibrary, null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.album_title), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(
                onClick = importCamera,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 60.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(Icons.Default.PhotoCamera, null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.cam_import), style = MaterialTheme.typography.titleMedium)
            }
        }
        FilledIconButton(
            onClick = toggleTheme, modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 16.dp, vertical = 4.dp),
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

// The dark preview has a second, faint highlight pass. Keep the same animation
// running across theme switches and lift its opacity and midtones in place.
private val glassOnDark = ColorMatrixColorFilter(ColorMatrix().apply {
    setScale(1.08f, 1.08f, 1.08f, 1.13f)
})

@Composable
private fun HomeGlassLogo(dark: Boolean, modifier: Modifier) {
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val enabled = motion?.scaleFactor != 0f
    val context = LocalContext.current
    // A fresh drawable shows the initial Q when system animations are disabled
    // mid-loop. Animated WebP is decoded by Android as it plays.
    val logo = remember(context, enabled) {
        requireNotNull(context.getDrawable(R.drawable.home_glass))
    }
    AndroidView(
        factory = { ImageView(it) },
        modifier = modifier,
        update = {
            if (it.drawable !== logo) it.setImageDrawable(logo)
            it.colorFilter = if (dark) glassOnDark else null
        }
    )
    if (enabled && logo is Animatable) {
        LifecycleResumeEffect(logo) {
            logo.start()
            onPauseOrDispose { logo.stop() }
        }
    }
}
