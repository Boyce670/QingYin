package com.boyce.guangjian.camera

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import com.boyce.guangjian.grading.PreviewTransform
import com.boyce.guangjian.grading.BatchPhoto
import kotlinx.coroutines.*

@Composable
internal fun CameraGallery(album: CameraAlbum, edit: (List<BatchPhoto>) -> Unit, disconnect: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("camera_import", Context.MODE_PRIVATE) }
    var format by remember { mutableStateOf(if (prefs.getBoolean("raw", false)) OriginalFormat.RAW else OriginalFormat.JPG) }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableIntStateOf(-1) }
    var confirm by remember { mutableStateOf<ImportPlan?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val transfer = album.transfer
    val photos = album.photos
    val current = photos.getOrNull(focused)
    val grid = rememberLazyGridState()
    val back = {
        when {
            transfer != null -> leaving = true
            current != null -> focused = -1
            album.selected.isNotEmpty() -> album.selected.clear()
            else -> disconnect()
        }
    }
    BackHandler { back() }
    // Keep pairing the RAW inventory with earlier JPEG pages in the background.
    LaunchedEffect(album) {
        while (album.more && !album.listError) {
            if (album.transfer == null) album.next()
            delay(100)
        }
    }

    fun save(queue: List<Pair<CameraPhoto, CameraFile>>) {
        confirm = null
        scope.launch { album.save(context.contentResolver, queue) }
    }
    fun plan(photosToSave: Collection<CameraPhoto>) {
        val order = ImportPlan(photosToSave, format)
        if (order.alternate.isEmpty()) save(order.all) else confirm = order
    }

    CameraBar(current?.let { (it.file(format) ?: it.preview).name } ?: stringResource(R.string.cam_album), back) {
        if (current != null) {
            PickButton(album, current)
        } else if (photos.isNotEmpty()) {
            val all = photos.size == album.selected.size
            TextButton({
                if (all) album.selected.clear() else photos.forEach { album.selected[it.key] = it }
            }, enabled = transfer == null) {
                Text(stringResource(when {
                    all -> R.string.cam_clear
                    album.more -> R.string.cam_all
                    else -> R.string.cam_select_all
                }))
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        if (current == null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pluralStringResource(if (album.more) R.plurals.cam_indexing else R.plurals.cam_total,
                    photos.size, photos.size),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = BrandColors.muted)
                if (album.loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.cam_tap), style = MaterialTheme.typography.bodySmall, color = BrandColors.muted)
            }
            if (album.hasGeneratedJpeg) {
                Text(stringResource(R.string.cam_generated), Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.muted)
            }
            if (album.listError) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cam_list_failed), Modifier.weight(1f), color = BrandColors.peach)
                    TextButton(disconnect) { Text(stringResource(R.string.cam_reconnect)) }
                }
            }
            if (photos.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (album.more && !album.listError) CircularProgressIndicator()
                    else if (!album.listError) Text(stringResource(R.string.cam_empty), color = BrandColors.muted)
                }
            } else LazyVerticalGrid(GridCells.Adaptive(104.dp), state = grid, modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(photos, key = { _, photo -> photo.key }) { i, photo ->
                    val selected = album.selected.contains(photo.key)
                    val shape = MaterialTheme.shapes.medium
                    Box(Modifier.aspectRatio(1f).clip(shape).background(BrandColors.tile)
                        .then(if (selected) Modifier.border(3.dp, BrandColors.accent, shape) else Modifier)
                        .clickable { focused = i }, contentAlignment = Alignment.Center) {
                        CameraImage(album, photo, large = false)
                        Box(Modifier.align(Alignment.TopEnd)) { PickButton(album, photo) }
                        val saved = album.saved.containsKey((photo.file(format) ?: photo.preview).id)
                        Surface(Modifier.align(Alignment.BottomStart).padding(6.dp),
                            shape = MaterialTheme.shapes.small, color = BrandColors.background.copy(alpha = .9f)) {
                            Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (saved) Icon(Icons.Default.Check, stringResource(R.string.cam_saved),
                                    Modifier.size(14.dp), tint = BrandColors.mint)
                                Text(photo.types(), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                key(current.key) { CameraImage(album, current, large = true) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                IconButton({ focused-- }, enabled = focused > 0) {
                    Icon(Icons.Default.ChevronLeft, stringResource(R.string.cam_prev))
                }
                Text("${focused + 1} / ${photos.size}   ·   ${current.types()}", color = BrandColors.muted)
                IconButton({ focused++ }, enabled = focused < photos.lastIndex) {
                    Icon(Icons.Default.ChevronRight, stringResource(R.string.cam_next))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.cam_prefer), style = MaterialTheme.typography.labelSmall, color = BrandColors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OriginalFormat.entries.forEach { option ->
                        FilterChip(format == option, {
                            format = option
                            prefs.edit().putBoolean("raw", format == OriginalFormat.RAW).apply()
                        }, label = { Text(option.name) }, shape = MaterialTheme.shapes.medium)
                    }
                }
            }
            Button({
                plan(if (current == null) photos.filter { it.key in album.selected } else listOf(current))
            }, enabled = transfer == null && (current != null || album.selected.isNotEmpty()),
                modifier = Modifier.heightIn(min = 50.dp), shape = MaterialTheme.shapes.large) {
                Text(if (current != null) stringResource(R.string.cam_one)
                    else stringResource(R.string.cam_count, album.selected.size))
            }
        }
    }

    confirm?.let { plan ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(pluralStringResource(R.plurals.cam_mix_title, plan.all.size, plan.all.size)) },
            text = {
                Column {
                    Text(pluralStringResource(R.plurals.cam_mix, plan.alternate.size, plan.alternate.size, plan.preferred.name, plan.fallback.name))
                    if (album.more) Text(stringResource(R.string.cam_still), color = BrandColors.peach)
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(Modifier.heightIn(max = 174.dp)) {
                        items(plan.alternate) { (_, file) ->
                            Text(file.name, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }, confirmButton = {
                Button({ save(plan.all) }) {
                    Text(if (plan.exact.isEmpty()) stringResource(R.string.cam_use, plan.fallback.name)
                        else stringResource(R.string.cam_import_all))
                }
            }, dismissButton = {
                TextButton({ confirm = null }) { Text(stringResource(android.R.string.cancel)) }
                if (plan.exact.isNotEmpty()) TextButton({ save(plan.exact) }) {
                    Text(stringResource(R.string.cam_only, plan.exact.size, plan.preferred.name))
                }
            })
    }

    if (transfer != null) {
        if (leaving) AlertDialog(onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.cam_stop)) },
            text = { Text(stringResource(R.string.cam_keep)) },
            confirmButton = { TextButton(disconnect) { Text(stringResource(R.string.cam_disconnect)) } },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.cam_continue)) } })
        else AlertDialog(onDismissRequest = { leaving = true },
            title = { Text(stringResource(R.string.cam_importing, transfer.index, transfer.total)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(transfer.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (transfer.file.bytes == 0L) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { (transfer.bytes.toFloat() / transfer.file.bytes).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                }
            }, confirmButton = { TextButton({ leaving = true }) { Text(stringResource(android.R.string.cancel)) } })
    }
    album.result?.let { result ->
        val done = { album.result = null; leaving = false }
        AlertDialog(onDismissRequest = done,
            title = { Text(pluralStringResource(R.plurals.cam_done, result.saved, result.saved)) },
            text = { Column {
                if (result.failed != 0) Text(pluralStringResource(R.plurals.cam_failed, result.failed, result.failed), color = BrandColors.peach)
                if (result.jpeg > 0) Text(stringResource(R.string.cam_jpg_path, result.jpeg))
                if (result.raw > 0) Text(stringResource(R.string.cam_raw_path, result.raw))
            } },
            confirmButton = {
                if (result.photos.isNotEmpty()) Button(onClick = {
                    done()
                    edit(result.photos)
                }) {
                    Text(stringResource(R.string.batch_edit))
                } else TextButton(done) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                if (result.photos.isNotEmpty()) TextButton(done) { Text(stringResource(android.R.string.ok)) }
                if (result.failed > 0) TextButton(disconnect) { Text(stringResource(R.string.cam_reconnect)) }
            })
    }
}

private fun CameraPhoto.types() = when {
    jpeg == null -> "RAW"
    jpeg?.cameraJpeg == true && raw != null -> "JPG · L + RAW"
    jpeg?.cameraJpeg == true -> "JPG · L"
    raw == null -> "JPG"
    else -> "JPG + RAW"
}

@Composable
private fun PickButton(album: CameraAlbum, photo: CameraPhoto) {
    val selected = album.selected.containsKey(photo.key)
    IconToggleButton(selected, { album.toggle(photo) }) {
        Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            stringResource(R.string.cam_choose, photo.preview.name),
            Modifier.size(26.dp).background(BrandColors.surface.copy(.9f), CircleShape),
            tint = if (selected) BrandColors.accent else BrandColors.muted)
    }
}

@Composable
private fun CameraImage(album: CameraAlbum, photo: CameraPhoto, large: Boolean) {
    val file = photo.preview
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    var waiting by remember(file) { mutableStateOf(true) }
    val blocked = album.transfer != null
    LaunchedEffect(file, blocked) {
        if (!blocked && bitmap == null) {
            bitmap = album.preview(file, large)
            waiting = false
        }
    }
    val image = bitmap
    if (image == null) {
        if (waiting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Default.BrokenImage, stringResource(R.string.cam_no_preview), tint = BrandColors.muted)
        return
    }
    var zoom by remember(file) { mutableStateOf(PreviewTransform()) }
    val gestures = if (!large) Modifier else Modifier.pointerInput(image) {
        detectTransformGestures { center, pan, scale, _ ->
            zoom = zoom.applyGesture(size, IntSize(image.width, image.height), center, pan, scale)
        }
    }
    Image(image.asImageBitmap(), file.name, Modifier.fillMaxSize().then(gestures).graphicsLayer {
        scaleX = zoom.scale; scaleY = zoom.scale
        translationX = zoom.offset.x; translationY = zoom.offset.y
    }, contentScale = if (large) ContentScale.Fit else ContentScale.Crop)
}
