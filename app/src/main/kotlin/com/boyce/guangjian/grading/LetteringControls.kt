package com.boyce.guangjian.grading

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlin.math.roundToInt

private enum class Section(val label: Int) {
    CHINESE(R.string.mark_chinese), ENGLISH(R.string.mark_english),
    INK(R.string.mark_ink)
}

@Composable
internal fun LetteringControls(mark: Signature, frame: Frame, enabled: Boolean,
                               change: (Signature) -> Unit) {
    var section by rememberSaveable { mutableStateOf(if (mark.lettering.latin) Section.ENGLISH else Section.CHINESE) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (item in Section.entries) {
            val active = item == section
            TextButton({ section = item }, contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = if (active) BrandColors.accent else BrandColors.muted)) {
                Text(stringResource(item.label), maxLines = 1)
            }
        }
    }
    key(section) {
        when (section) {
            Section.INK -> InkControls(mark, frame, enabled, change)
            else -> {
                val latin = section == Section.ENGLISH
                val fonts = remember { Lettering.entries.filter { it.latin == latin } }
                val scroll = rememberLazyListState(fonts.indexOf(mark.lettering).coerceAtLeast(0))
                LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(fonts, key = { it.name }) { font ->
                        val selected = font == mark.lettering
                        val shape = RoundedCornerShape(10.dp)
                        Column(Modifier.width(112.dp).clip(shape).background(BrandColors.tile)
                            .border(1.dp, if (selected) BrandColors.accent else Color.Transparent, shape)
                            .selectable(selected, enabled, Role.RadioButton) { change(mark.copy(lettering = font)) }
                            .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(if (latin) R.string.mark_sample_latin else R.string.mark_sample_cjk), fontSize = 23.sp, lineHeight = 34.sp,
                                fontFamily = remember(font) { FontFamily(Font(font.font)) }, maxLines = 1)
                            Text(stringResource(font.title), color = if (selected) BrandColors.accent else BrandColors.muted,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DataFields(mark: Signature, style: Mat, info: PhotoInfo, enabled: Boolean, change: (Signature) -> Unit) {
    val context = LocalContext.current
    val ordered = listOf(StampField.DATE, StampField.TIME, StampField.LOCATION, StampField.CAMERA,
        StampField.FOCAL, StampField.APERTURE, StampField.SHUTTER, StampField.ISO)
    for (items in ordered.chunked(4)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (field in items) {
                val active = mark.value(field, style, info).isNotEmpty()
                val label = stringResource(field.title)
                val missing = field.read(info).isBlank()
                val shape = RoundedCornerShape(12.dp)
                Box(Modifier.weight(1f).heightIn(min = 46.dp).padding(vertical = 3.dp).clip(shape)
                    .background(if (active) BrandColors.mint.copy(alpha = .17f) else BrandColors.tile)
                    .selectable(active, enabled, Role.Checkbox) {
                        val next = mark.toggle(field, style, info)
                        if (next != null) change(next)
                        else Toast.makeText(context, context.getString(R.string.stamp_missing, label), Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelMedium,
                        color = if (active) BrandColors.mint else if (missing) BrandColors.muted else BrandColors.text)
                }
            }
        }
    }
    if (mark.value(StampField.LOCATION, style, info).isNotEmpty()) {
        Text(stringResource(R.string.stamp_gps), color = BrandColors.accent, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun InkControls(mark: Signature, frame: Frame, enabled: Boolean, change: (Signature) -> Unit) {
    InkRow(R.string.mark_fill, mark.textColor(frame), mark.ink == null && mark.tone == MarkTone.AUTO, enabled) { change(mark.copy(ink = it, tone = MarkTone.AUTO)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.mark_outline), Modifier.weight(1f))
        SoftSwitch(mark.outlined, enabled) { change(mark.copy(outlined = it)) }
    }
    if (mark.outlined) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.mark_outline_width), style = MaterialTheme.typography.labelMedium)
            EditorSlider(mark.outlinePercent.toFloat(), { change(mark.copy(outlinePercent = it.roundToInt())) },
                Modifier.weight(1f).padding(horizontal = 12.dp), enabled = enabled, valueRange = 1f..12f, steps = 10)
            Text("${mark.outlinePercent}%", Modifier.width(42.dp))
        }
        InkRow(R.string.mark_outline_color, mark.strokeColor(frame), mark.outlineInk == null, enabled) {
            change(mark.copy(outlineInk = it))
        }
    }
}

@Composable
private fun InkRow(label: Int, color: Int, automatic: Boolean, enabled: Boolean, change: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        FilterChip(automatic, { change(null) }, enabled = enabled, label = { Text(stringResource(R.string.mark_auto)) })
    }
    SolidPalette(color, enabled) { change(it) }
}
