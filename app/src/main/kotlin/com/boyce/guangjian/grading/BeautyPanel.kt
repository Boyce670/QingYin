package com.boyce.guangjian.grading

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlin.math.roundToInt

private enum class BeautyGroup(val label: Int) {
    SKIN(R.string.beauty_skin), EYES(R.string.beauty_eyes), NOSE(R.string.beauty_nose),
    LIPS(R.string.beauty_lips), FACE(R.string.beauty_shape)
}

private enum class BeautyTool(
    val group: BeautyGroup, val label: Int, val low: Int, val high: Int,
    val read: (Beauty) -> Float, val update: Beauty.(Float) -> Beauty
) {
    BRIGHTEN(BeautyGroup.SKIN, R.string.beauty_brighten, R.string.beauty_darker, R.string.beauty_lighter,
        Beauty::brighten, { copy(brighten = it) }),
    WARMTH(BeautyGroup.SKIN, R.string.beauty_warmth, R.string.beauty_cool, R.string.beauty_warm,
        Beauty::warmth, { copy(warmth = it) }),
    SMOOTH(BeautyGroup.SKIN, R.string.beauty_smooth, R.string.beauty_original, R.string.beauty_soft,
        Beauty::smooth, { copy(smooth = it) }),
    EYE_SIZE(BeautyGroup.EYES, R.string.beauty_size, R.string.beauty_smaller, R.string.beauty_larger,
        Beauty::eyeSize, { copy(eyeSize = it) }),
    EYE_SPACING(BeautyGroup.EYES, R.string.beauty_spacing, R.string.beauty_closer, R.string.beauty_apart,
        Beauty::eyeSpacing, { copy(eyeSpacing = it) }),
    EYE_Y(BeautyGroup.EYES, R.string.beauty_position, R.string.beauty_down, R.string.beauty_up,
        Beauty::eyeY, { copy(eyeY = it) }),
    NOSE_SIZE(BeautyGroup.NOSE, R.string.beauty_size, R.string.beauty_smaller, R.string.beauty_larger,
        Beauty::noseSize, { copy(noseSize = it) }),
    NOSE_Y(BeautyGroup.NOSE, R.string.beauty_position, R.string.beauty_down, R.string.beauty_up,
        Beauty::noseY, { copy(noseY = it) }),
    MOUTH_SIZE(BeautyGroup.LIPS, R.string.beauty_size, R.string.beauty_smaller, R.string.beauty_larger,
        Beauty::mouthSize, { copy(mouthSize = it) }),
    MOUTH_Y(BeautyGroup.LIPS, R.string.beauty_position, R.string.beauty_down, R.string.beauty_up,
        Beauty::mouthY, { copy(mouthY = it) }),
    SLIM(BeautyGroup.FACE, R.string.beauty_slim, R.string.beauty_wider, R.string.beauty_slimmer,
        Beauty::slim, { copy(slim = it) })
}

@Composable
internal fun BeautyPanel(
    value: Beauty, enabled: Boolean, faceCount: Int, retry: () -> Unit, change: (Beauty) -> Unit
) {
    var tool by rememberSaveable { mutableStateOf(BeautyTool.BRIGHTEN) }
    if (faceCount <= 0) {
        Row(Modifier.fillMaxWidth().heightIn(min = 112.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (faceCount == -1) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(stringResource(when (faceCount) {
                -1 -> R.string.beauty_detecting
                -2 -> R.string.beauty_failed
                else -> R.string.beauty_empty
            }), Modifier.weight(1f, fill = false), color = BrandColors.muted,
                style = MaterialTheme.typography.bodySmall)
            if (faceCount == -2) TextButton(retry, enabled = enabled) {
                Text(stringResource(R.string.beauty_retry))
            }
        }
        return
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val natural = value == Beauty.Natural
            FilledTonalButton({ change(Beauty.Natural) }, enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (natural) BrandColors.peach else BrandColors.peach.copy(alpha = .15f),
                    contentColor = if (natural) BrandColors.surface else BrandColors.peach)) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.beauty_natural), style = MaterialTheme.typography.labelMedium)
            }
            Text(if (faceCount == 1) stringResource(R.string.beauty_single)
                else stringResource(R.string.beauty_all, faceCount),
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = BrandColors.muted)
            TextButton({ change(Beauty()) }, enabled = enabled && value != Beauty(),
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(stringResource(R.string.beauty_reset), style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (group in BeautyGroup.entries) {
                Choice(stringResource(group.label), tool.group == group, enabled, tint = BrandColors.peach) {
                    if (tool.group != group) tool = BeautyTool.entries.first { it.group == group }
                }
            }
        }
        key(tool.group) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (item in BeautyTool.entries) {
                    if (item.group != tool.group) continue
                    val dot = if (item.read(value) != 0f) " •" else ""
                    Choice(stringResource(item.label) + dot, item == tool, enabled) { tool = item }
                }
            }
        }
        key(tool) {
            val amount = tool.read(value)
            val percent = (amount * 100).roundToInt()
            val display = if (percent > 0) "+$percent%" else "$percent%"
            val label = stringResource(tool.group.label) + " · " + stringResource(tool.label)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    EditorSlider(amount, {
                        change(tool.update(value, (it * 100).roundToInt() / 100f))
                    }, Modifier.fillMaxWidth().semantics {
                        contentDescription = label
                        stateDescription = display
                    }, enabled = enabled, valueRange = if (tool == BeautyTool.SMOOTH) 0f..1f else -1f..1f)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(tool.low), style = MaterialTheme.typography.labelSmall, color = BrandColors.muted)
                        Text(stringResource(tool.high), style = MaterialTheme.typography.labelSmall, color = BrandColors.muted)
                    }
                }
                Text(display, Modifier.padding(start = 8.dp).widthIn(min = 44.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (amount == 0f) BrandColors.muted else BrandColors.accent)
                IconButton({ change(tool.update(value, 0f)) }, enabled = enabled && amount != 0f) {
                    Icon(Icons.Default.RestartAlt, stringResource(R.string.beauty_reset_one, label), Modifier.size(19.dp))
                }
            }
        }
    }
}
