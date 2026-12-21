package com.boyce.guangjian.grading

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R

@Composable
internal fun PreviewGuide(close: () -> Unit, tryPreview: () -> Unit) {
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = BrandColors.surface) {
            Column(Modifier.widthIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(stringResource(R.string.viewer_guide), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(22.dp))
                GestureRow(Icons.Default.Fullscreen, BrandColors.accent, R.string.viewer_tap, R.string.viewer_tap_hint)
                Spacer(Modifier.height(18.dp))
                GestureRow(Icons.Default.TouchApp, BrandColors.mint, R.string.viewer_hold, R.string.viewer_hold_hint)
                Spacer(Modifier.height(18.dp))
                GestureRow(Icons.Default.ZoomIn, BrandColors.lilac, R.string.viewer_zoom, R.string.viewer_zoom_hint)
                Spacer(Modifier.height(26.dp))
                Button(tryPreview, Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = MaterialTheme.shapes.large) {
                    Text(stringResource(R.string.viewer_try), style = MaterialTheme.typography.titleMedium)
                }
                TextButton(close, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.viewer_skip), color = BrandColors.muted)
                }
            }
        }
    }
}

@Composable
private fun GestureRow(icon: ImageVector, tint: Color, title: Int, hint: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).background(tint.copy(alpha = .14f), MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(25.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium, color = BrandColors.muted)
        }
    }
}
