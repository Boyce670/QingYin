package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*

@Composable
internal fun PresetControls(edits: Edits, info: PhotoInfo, thumbnail: Bitmap?,
                            films: SpectralLooks, enabled: Boolean, change: (Edits) -> Unit) {
    val context = LocalContext.current
    val store = remember { PresetStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var names by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<PhotoPreset?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    val ready = enabled && !busy
    fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun <T> runTask(error: Int = R.string.preset_error, io: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { done(withContext(Dispatchers.IO) { io() }) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { notify(context.getString(error)) }
            catch (_: OutOfMemoryError) { notify(context.getString(R.string.grade_memory)) }
            finally { busy = false }
        }
    }
    fun apply(selected: Edits) {
        val missing = StampField.entries.filter {
            selected.mark.requested(it, selected.frame.mat) && it.read(info).isBlank()
        }
        val messages = mutableListOf<String>()
        if (missing.isNotEmpty()) messages += context.getString(R.string.stamp_missing,
            missing.joinToString(" · ") { context.getString(it.title) })
        if (selected.mark.value(StampField.LOCATION, selected.frame.mat, info).isNotEmpty())
            messages += context.getString(R.string.preset_location)
        if (messages.isNotEmpty()) notify(messages.joinToString("\n"))
        change(selected)
    }

    LaunchedEffect(store) { runTask(io = store::names) { names = it } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask(R.string.preset_bad, { store.importPackage(uri) }) { draft = it }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val name = exporting
        exporting = null
        if (uri != null && name != null) runTask(io = { store.exportPackage(name, uri) }) {
            notify(context.getString(R.string.preset_exported))
        }
    }

    Text(stringResource(R.string.preset_builtin), style = MaterialTheme.typography.titleSmall)
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(builtInPresets, key = { it.title }) { style ->
            val active = edits == style.edits
            val tile by produceState(thumbnail, thumbnail, info, style) {
                value = thumbnail
                if (thumbnail != null) {
                    try {
                        value = withContext(Dispatchers.Default) {
                            thumbnail.renderPreview(style.edits, info, films, context.resources)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { value = null }
                    catch (_: LinkageError) { value = null }
                    catch (_: OutOfMemoryError) { value = null }
                }
            }
            Column(Modifier.width(98.dp).selectable(active, ready, role = Role.RadioButton) {
                if (!active) apply(style.edits)
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                val shape = RoundedCornerShape(8.dp)
                Box(Modifier.size(98.dp, 68.dp).background(BrandColors.tile, shape)
                    .border(2.dp, if (active) BrandColors.accent else Color.Transparent, shape)) {
                    tile?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(3.dp),
                        contentScale = ContentScale.Fit) }
                }
                Text(stringResource(style.title), Modifier.padding(top = 3.dp),
                    color = if (active) BrandColors.accent else BrandColors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    Text(stringResource(R.string.preset_mine), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button({ draft = PhotoPreset("", edits) }, Modifier.weight(1f), enabled = ready,
            contentPadding = PaddingValues(horizontal = 6.dp)) { Text(stringResource(R.string.preset_save)) }
        OutlinedButton({ open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            Modifier.weight(1f), enabled = ready, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(stringResource(R.string.preset_import))
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (names.isEmpty() && !busy) Text(stringResource(R.string.preset_empty), Modifier.padding(vertical = 14.dp))
    for (name in names) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton({ runTask(io = { store.load(name) }, done = { apply(it.edits) }) }, enabled = ready) {
                Text(stringResource(R.string.preset_apply))
            }
            IconButton({
                exporting = name
                create.launch(name.replace('/', '_') + ".zip")
            }, enabled = ready) { Icon(Icons.Default.FileUpload, stringResource(R.string.preset_export)) }
            IconButton({ deleting = name }, enabled = ready) {
                Icon(Icons.Default.DeleteOutline, stringResource(R.string.preset_delete))
            }
        }
    }
    Text(stringResource(R.string.preset_privacy), style = MaterialTheme.typography.bodySmall,
        color = BrandColors.muted, modifier = Modifier.padding(vertical = 8.dp))
    draft?.let { preset ->
        var name by remember(preset) { mutableStateOf(preset.name) }
        val clash = name.trim() in names
        AlertDialog(onDismissRequest = { draft = null },
            title = { Text(stringResource(if (preset.name.isBlank()) R.string.preset_save else R.string.preset_import)) },
            text = {
                Column {
                    OutlinedTextField(name, { if (it.length <= 40) name = it }, singleLine = true,
                        label = { Text(stringResource(R.string.preset_name)) })
                    preset.edits.mark.logo?.let { logo ->
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val brand = preset.edits.mark.brand
                            val thumb = Modifier.size(52.dp, 32.dp)
                            if (brand != null) BrandThumbnail(brand, thumb)
                            else Image(logo.asImageBitmap(), null, thumb, contentScale = ContentScale.Fit)
                            Text(stringResource(R.string.preset_logo), Modifier.padding(start = 8.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (clash) Text(stringResource(R.string.preset_conflict), color = BrandColors.accent)
                    if (preset.edits.mark.fields[StampField.LOCATION] == true)
                        Text(stringResource(R.string.preset_location))
                }
            },
            confirmButton = {
                TextButton({
                    val next = preset.copy(name = name.trim())
                    runTask(io = { store.save(next); store.names() }) {
                        names = it
                        draft = null
                        notify(context.getString(R.string.preset_saved))
                    }
                }, enabled = ready && name.isNotBlank()) {
                    Text(stringResource(if (clash) R.string.preset_replace else R.string.preset_ok))
                }
            },
            dismissButton = { TextButton({ draft = null }) { Text(stringResource(R.string.grade_cancel)) } })
    }
    deleting?.let { name ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.preset_remove, name)) },
            confirmButton = {
                TextButton({
                    runTask(io = { store.delete(name); store.names() }) { names = it; deleting = null }
                }, enabled = ready) { Text(stringResource(R.string.preset_delete)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.grade_cancel)) } })
    }
}
