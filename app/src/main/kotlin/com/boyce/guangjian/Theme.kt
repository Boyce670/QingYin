package com.boyce.guangjian

import android.view.Window
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

internal val brandShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

internal val dayPalette = lightColorScheme(
    primary = Color(0xFF405F87), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEAFF), onPrimaryContainer = Color(0xFF244464),
    inversePrimary = Color(0xFFB1CEF5),
    secondary = Color(0xFF246357), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F1E9), onSecondaryContainer = Color(0xFF164E43),
    tertiary = Color(0xFF67528C), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDE6FC), onTertiaryContainer = Color(0xFF4C386D),
    error = Color(0xFF9C414A), onError = Color.White,
    errorContainer = Color(0xFFFFDDE0), onErrorContainer = Color(0xFF752433),

    background = Color(0xFFF5F8FC), onBackground = Color(0xFF1A2636),
    surface = Color(0xFFFCFDFF), onSurface = Color(0xFF1A2636),
    surfaceVariant = Color(0xFFE6ECF4), onSurfaceVariant = Color(0xFF536175),
    surfaceTint = Color(0xFF405F87),
    surfaceBright = Color.White, surfaceDim = Color(0xFFD8E0EB),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F6FB),
    surfaceContainer = Color(0xFFEDF2F9),
    surfaceContainerHigh = Color(0xFFE6ECF5),
    surfaceContainerHighest = Color(0xFFDFE6F0),
    inverseSurface = Color(0xFF283443), inverseOnSurface = Color(0xFFF1F5FC),
    outline = Color(0xFF728095), outlineVariant = Color(0xFFCBD5E2),
    scrim = Color(0xFF101823),

    primaryFixed = Color(0xFFDCEAFF), primaryFixedDim = Color(0xFFB1CEF5),
    onPrimaryFixed = Color(0xFF122F50), onPrimaryFixedVariant = Color(0xFF29496B),
    secondaryFixed = Color(0xFFD9F1E9), secondaryFixedDim = Color(0xFFA1DACA),
    onSecondaryFixed = Color(0xFF0C352E), onSecondaryFixedVariant = Color(0xFF185247),
    tertiaryFixed = Color(0xFFEDE6FC), tertiaryFixedDim = Color(0xFFD1BDF0),
    onTertiaryFixed = Color(0xFF30234C), onTertiaryFixedVariant = Color(0xFF503C72)
)

internal val nightPalette = darkColorScheme(
    primary = Color(0xFFB1CEF5), onPrimary = Color(0xFF122F50),
    primaryContainer = Color(0xFF283F5D), onPrimaryContainer = Color(0xFFDCEAFF),
    inversePrimary = dayPalette.primary,
    secondary = Color(0xFFA1DACA), onSecondary = Color(0xFF0C352E),
    secondaryContainer = Color(0xFF1C3B39), onSecondaryContainer = Color(0xFFD9F1E9),
    tertiary = Color(0xFFD1BDF0), onTertiary = Color(0xFF30234C),
    tertiaryContainer = Color(0xFF372F4C), onTertiaryContainer = Color(0xFFEDE6FC),
    error = Color(0xFFFFB2B9), onError = Color(0xFF5B1522),
    errorContainer = Color(0xFF762D39), onErrorContainer = Color(0xFFFFDDE0),

    background = Color(0xFF101620), onBackground = Color(0xFFE8EFF9),
    surface = Color(0xFF151D29), onSurface = Color(0xFFE8EFF9),
    surfaceVariant = Color(0xFF293445), onSurfaceVariant = Color(0xFFB4C1D3),
    surfaceTint = Color(0xFFB1CEF5),
    surfaceBright = Color(0xFF354153), surfaceDim = Color(0xFF101620),
    surfaceContainerLowest = Color(0xFF0C111A),
    surfaceContainerLow = Color(0xFF18212D),
    surfaceContainer = Color(0xFF1D2735),
    surfaceContainerHigh = Color(0xFF253041),
    surfaceContainerHighest = Color(0xFF2D394B),
    inverseSurface = Color(0xFFE0E8F3), inverseOnSurface = Color(0xFF233042),
    outline = Color(0xFF8A99AE), outlineVariant = Color(0xFF3B485B),
    scrim = Color(0xFF060A10),

    primaryFixed = dayPalette.primaryFixed, primaryFixedDim = dayPalette.primaryFixedDim,
    onPrimaryFixed = dayPalette.onPrimaryFixed, onPrimaryFixedVariant = dayPalette.onPrimaryFixedVariant,
    secondaryFixed = dayPalette.secondaryFixed, secondaryFixedDim = dayPalette.secondaryFixedDim,
    onSecondaryFixed = dayPalette.onSecondaryFixed, onSecondaryFixedVariant = dayPalette.onSecondaryFixedVariant,
    tertiaryFixed = dayPalette.tertiaryFixed, tertiaryFixedDim = dayPalette.tertiaryFixedDim,
    onTertiaryFixed = dayPalette.onTertiaryFixed, onTertiaryFixedVariant = dayPalette.onTertiaryFixedVariant
)

internal object BrandColors {
    val accent @Composable get() = MaterialTheme.colorScheme.primary
    val onAccent @Composable get() = MaterialTheme.colorScheme.onPrimary
    val mint @Composable get() = MaterialTheme.colorScheme.secondary
    val lilac @Composable get() = MaterialTheme.colorScheme.tertiary
    val peach @Composable get() = if (background.luminance() > .5f) Color(0xFF934B40) else Color(0xFFFFBBAA)
    val surface @Composable get() = MaterialTheme.colorScheme.surface
    val background @Composable get() = MaterialTheme.colorScheme.background
    val text @Composable get() = MaterialTheme.colorScheme.onSurface
    val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val tile @Composable get() = MaterialTheme.colorScheme.surfaceVariant
}

@Composable
internal fun SystemBarIcons(window: Window?) {
    val light = BrandColors.background.luminance() > .5f
    SideEffect {
        if (window != null) WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
