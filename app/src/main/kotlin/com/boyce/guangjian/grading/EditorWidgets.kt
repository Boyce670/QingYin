package com.boyce.guangjian.grading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors

@Composable
internal fun Choice(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
                    tint: Color = BrandColors.accent, pick: () -> Unit) {
    Box(modifier.heightIn(min = 40.dp).padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
        .background(if (selected) tint.copy(alpha = .16f) else MaterialTheme.colorScheme.surfaceContainer)
        .selectable(selected, enabled, Role.RadioButton, onClick = pick)
        .padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium,
            color = if (selected) tint else BrandColors.muted)
    }
}

@Composable
internal fun SoftSwitch(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Switch(checked, change, enabled = enabled, thumbContent = if (!checked) null else {
        { Icon(Icons.Default.Check, null, Modifier.size(14.dp)) }
    }, colors = SwitchDefaults.colors(checkedTrackColor = BrandColors.mint,
        checkedThumbColor = BrandColors.surface, checkedIconColor = BrandColors.mint,
        uncheckedTrackColor = BrandColors.tile, uncheckedBorderColor = Color.Transparent))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
                          enabled: Boolean, valueRange: ClosedFloatingPointRange<Float>, steps: Int = 0) {
    val accent = BrandColors.accent
    Slider(value, onValueChange, modifier, enabled = enabled, valueRange = valueRange, steps = steps,
        thumb = {
            Box(Modifier.size(21.dp).background(BrandColors.surface, CircleShape).border(5.dp, accent, CircleShape))
        }, track = {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(BrandColors.tile)) {
                val fraction = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(accent))
                if (valueRange.start < 0f) Box(Modifier.align(Alignment.Center).width(2.dp)
                    .fillMaxHeight().background(BrandColors.surface))
            }
        })
}
