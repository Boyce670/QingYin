package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private enum class Tab(val label: Int) {
    STYLES(R.string.wm_style), CONTENT(R.string.wm_content), LAYOUT(R.string.wm_layout), MORE(R.string.wm_more)
}

@Composable
internal fun WatermarkPanel(
    edits: Edits, info: PhotoInfo, source: Bitmap?, films: SpectralLooks, enabled: Boolean,
    pickLogo: () -> Unit, paired: Boolean, setPaired: (Boolean) -> Unit, change: (Edits) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.STYLES) }
    var group by rememberSaveable { mutableStateOf(MarkGroup.PICKS) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val mark = edits.mark
    val context = LocalContext.current
    fun update(next: Signature) = change(edits.copy(mark = next))
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val available = maxWidth
        Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = available),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            for (item in Tab.entries) {
                TextButton({ tab = item }, Modifier.heightIn(min = 40.dp), contentPadding = PaddingValues(horizontal = 6.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = if (item == tab) BrandColors.text else BrandColors.muted,
                        containerColor = if (item == tab) BrandColors.tile else Color.Transparent)) {
                    Text(stringResource(item.label), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
            TextButton({ saved = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(Icons.Default.BookmarkBorder, null, Modifier.size(16.dp), tint = BrandColors.lilac)
                val title = if (available < 370.dp) R.string.saved_marks_short else R.string.saved_marks_title
                Text(stringResource(title), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = BrandColors.lilac)
            }
        }
    }
    when (tab) {
        Tab.STYLES -> {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (g in MarkGroup.entries) Choice(stringResource(g.label), group == g, enabled,
                    tint = when (g) {
                        MarkGroup.SIMPLE -> BrandColors.mint
                        MarkGroup.ART -> BrandColors.lilac
                        MarkGroup.FILM -> BrandColors.peach
                        else -> BrandColors.accent
                    }) { group = g }
            }
            val options = remember(group) {
                if (group == MarkGroup.PICKS) MarkStyle.entries.take(3)
                else MarkStyle.entries.filter { it.group == group }
            }
            val toned by produceState<Bitmap?>(null, source, edits.grade) {
                value = null
                if (source != null) try {
                    value = withContext(Dispatchers.Default) {
                        val scale = minOf(1f, 480f / maxOf(source.width, source.height))
                        val small = Bitmap.createScaledBitmap(source, (source.width*scale).roundToInt().coerceAtLeast(1),
                            (source.height*scale).roundToInt().coerceAtLeast(1), true)
                        if (edits.grade == Grade()) small else small.copy(Bitmap.Config.ARGB_8888, true).also {
                            it.render(PhotoGrade(edits.grade, films))
                        }
                    }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { value = source }
                  catch (_: LinkageError) { value = source }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (item in options) key(item) {
                    val target = edits.useStyle(item, paired, LocalResources.current::getString)
                    val active = mark.style == item
                    StyleCard(item, target, toned, info, active, enabled, Modifier.weight(1f)) {
                        change(target)
                        if (!target.hasMarkContent(info))
                            Toast.makeText(context, R.string.wm_no_info, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wm_pair), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                SoftSwitch(paired, enabled, setPaired)
            }
            DensityOptions(mark, enabled, ::update)
            ToneOptions(mark, enabled, ::update)
            if (mark.style != null && !edits.hasMarkContent(info)) {
                TextButton({ tab = Tab.CONTENT }, enabled = enabled) {
                    Text(stringResource(R.string.wm_no_info), color = BrandColors.peach, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Tab.CONTENT -> {
            val detected = info.detectBrand()
            MarkContent(mark, detected, pickLogo, enabled, ::update)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wm_match) + (detected?.let { "  ·  " + it.name } ?: ""),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                SoftSwitch(mark.autoBrand, enabled) {
                    if (it && detected == null) Toast.makeText(context, R.string.wm_no_brand, Toast.LENGTH_SHORT).show()
                    else update(mark.copy(autoBrand = it, logo = null, brand = null, tintLogo = it))
                }
            }
            DensityOptions(mark, enabled, ::update)
            DataFields(mark, edits.frame.mat, info, enabled, ::update)
        }
        Tab.LAYOUT -> {
            ToneOptions(mark, enabled, ::update)
            MarkLayout(mark, enabled, ::update)
        }
        Tab.MORE -> LetteringControls(mark, edits.frame, enabled, ::update)
    }
    TextButton({ update(Signature(fields = StampField.entries.associateWith { false })) }, enabled = enabled) {
        Text(stringResource(R.string.wm_clear), color = BrandColors.muted)
    }
    if (saved) SavedMarksDialog(edits, paired, change) { saved = false }
}

@Composable
private fun StyleCard(style: MarkStyle, target: Edits, source: Bitmap?, info: PhotoInfo, active: Boolean,
                      enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    val resources = LocalContext.current.resources
    val tile by produceState<Bitmap?>(null, source, info, target) {
        if (source != null) try {
            value = withContext(Dispatchers.Default) { source.renderMark(target, info, resources) }
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { value = source }
          catch (_: OutOfMemoryError) { value = source }
    }
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.clip(shape).background(if (active) BrandColors.accent.copy(alpha = .12f) else MaterialTheme.colorScheme.surfaceContainer)
        .border(1.5.dp, if (active) BrandColors.accent else Color.Transparent, shape)
        .selectable(active, enabled, Role.RadioButton, onClick = click).padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(74.dp), contentAlignment = Alignment.Center) {
            tile?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Text(stringResource(style.label), Modifier.padding(top = 3.dp), maxLines = 1,
            color = if (active) BrandColors.accent else BrandColors.text, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DensityOptions(mark: Signature, enabled: Boolean, change: (Signature) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.wm_density), Modifier.width(60.dp), style = MaterialTheme.typography.labelMedium)
        for (level in MarkDensity.entries) Choice(stringResource(level.label), mark.density == level, enabled,
            Modifier.weight(1f), BrandColors.mint) { change(mark.withDensity(level)) }
    }
}

@Composable
private fun ToneOptions(mark: Signature, enabled: Boolean, change: (Signature) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.wm_tone), Modifier.width(60.dp), style = MaterialTheme.typography.labelMedium)
        for (tone in MarkTone.entries) Choice(stringResource(tone.label), mark.tone == tone && mark.ink == null, enabled,
            Modifier.weight(1f), BrandColors.lilac) { change(mark.copy(tone = tone, ink = null)) }
    }
}
