package com.boyce.guangjian.grading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.R
import java.util.Locale

private val solidColors = intArrayOf(
    0xff34383b.toInt(), 0xffffffff.toInt(), 0xff000000.toInt(), 0xfffaf5e8.toInt(),
    0xffddd0ba.toInt(), 0xffa9907b.toInt(), 0xff704f42.toInt(), 0xffb85c45.toInt(),
    0xffe5ae58.toInt(), 0xffa6b29a.toInt(), 0xff29584f.toInt(), 0xff87a6b5.toInt(),
    0xff283b57.toInt(), 0xffb6a6c8.toInt(), 0xffe4b6b5.toInt(), 0xff793b50.toInt()
)

private fun hexRgb(color: Int) = String.format(Locale.ROOT, "#%06X", color and 0xffffff)
private val rgbPattern = Regex("#?[0-9a-fA-F]{6}")

@Composable
internal fun SolidPalette(color: Int, enabled: Boolean, change: (Int) -> Unit) {
    val current = color or 0xff000000.toInt()
    val custom = current !in solidColors
    var editing by rememberSaveable(enabled) { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { editing = true },
            enabled = enabled,
            modifier = Modifier.semantics { selected = custom },
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            if (custom) SolidDot(current, checked = true)
            else Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.solid_custom), maxLines = 1)
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(), enabled = enabled)
            .selectableGroup().alpha(if (enabled) 1f else 0.38f)) {
            for (swatch in solidColors) {
                val active = current == swatch
                val label = stringResource(R.string.solid_swatch, hexRgb(swatch))
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .selectable(active, enabled, role = Role.RadioButton) { change(swatch) }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center
                ) {
                    SolidDot(swatch, checked = active)
                }
            }
        }
    }

    if (enabled && editing) {
        SolidColorDialog(current, dismiss = { editing = false }) {
            editing = false
            change(it)
        }
    }
}

@Composable
private fun SolidDot(value: Int, checked: Boolean) {
    val fill = Color(value)
    Box(
        Modifier.size(32.dp).background(fill, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(Icons.Default.Check, null, Modifier.size(20.dp),
                tint = if (fill.luminance() > 0.18f) Color.Black else Color.White)
        }
    }
}

@Composable
private fun SolidColorDialog(color: Int, dismiss: () -> Unit, confirm: (Int) -> Unit) {
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val hex = hexRgb(color)
        mutableStateOf(TextFieldValue(hex, selection = TextRange(0, hex.length)))
    }
    val hex = input.text.trim()
    val preview = if (rgbPattern.matches(hex)) {
        hex.removePrefix("#").toInt(16) or 0xff000000.toInt()
    } else null

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.solid_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.solid_hex)) },
                    trailingIcon = { if (preview != null) SolidDot(preview, checked = false) },
                    isError = preview == null,
                    supportingText = {
                        if (preview == null) Text(stringResource(R.string.solid_invalid))
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { preview?.let(confirm) })
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { preview?.let(confirm) }, enabled = preview != null) {
                Text(stringResource(R.string.grade_done))
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.grade_cancel)) }
        }
    )
}
