package com.boyce.guangjian.grading

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*

internal data class BatchPhoto(val uri: Uri, val name: String, val raw: Boolean)
internal data class BatchCrop(val box: CropBox, val format: CropFormat)

// A style contains the beauty sliders, never another photo's facial landmarks.
internal fun Edits.sharedStyle() = if (portrait == null || portrait.faces.isEmpty()) this
    else copy(portrait = Portrait(emptyList(), portrait.settings))

internal data class BatchRecipe(val style: Edits, val crops: Map<Int, BatchCrop>) {
    fun pending(size: Int, saved: BatchRecipe?, completed: Set<Int>, raw: Set<Int> = emptySet()): List<Int> {
        val shared = style != Edits()
        if (!shared && crops.isEmpty() && raw.isEmpty()) return emptyList()
        val changed = style != saved?.style
        return (0 until size).filter { i ->
            (shared || i in crops || i in raw) &&
                (changed || i !in completed || saved.crops[i]?.box != crops[i]?.box)
        }
    }
}

internal class EditorBatch(val photos: List<BatchPhoto>) {
    private val raw = photos.indices.filterTo(mutableSetOf()) { photos[it].raw }
    var index by mutableIntStateOf(0)
    var style = Edits()
    var preset: Grade? = null
    val crops = mutableStateMapOf<Int, BatchCrop>()
    var lastSave by mutableStateOf<BatchRecipe?>(null)
    var completed by mutableStateOf(emptySet<Int>())
    var progress by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var stop by mutableStateOf(false)
    var report by mutableStateOf<BatchReport?>(null)

    // A slider generates many recipes. Do not allocate an index for every picture on every drag.
    fun pendingCount(recipe: BatchRecipe): Int {
        if (recipe.style != lastSave?.style) {
            return if (recipe.style == Edits()) raw.size + recipe.crops.keys.count { it !in raw } else photos.size
        }
        return recipe.pending(photos.size, lastSave, completed, raw).size
    }

    fun switch(to: Int, edits: Edits, baseline: Grade?) {
        style = edits.sharedStyle()
        preset = baseline
        index = to
    }

    suspend fun save(
        context: Context, recipe: BatchRecipe, current: Edits, films: SpectralLooks
    ) {
        val targets = recipe.pending(photos.size, lastSave, completed, raw)
        total = targets.size
        stop = false
        val finished = if (recipe.style == lastSave?.style) completed.toMutableSet() else mutableSetOf()
        // A changed crop that fails to save must remain a retry target.
        finished.removeAll(targets.toSet())
        val failed = mutableListOf<String>()
        var saved = 0
        var noFace = 0
        try {
            for ((position, i) in targets.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (stop) break
                progress = position + 1
                val photo = photos[i]
                val crop = recipe.crops[i]?.box
                try {
                    val (written, missed) = withContext(Dispatchers.IO) {
                        val info = context.photoInfo(photo.uri)
                        val settings = if (i == index) current else {
                            val base = recipe.style
                            if (base.portrait == null) base else {
                                val sample = context.decodePhoto(photo.uri, preview = true, crop = crop)
                                try { base.forPhoto(context, sample, crop) } finally { sample.recycle() }
                            }
                        }
                        val noPortrait = settings.portrait?.faces?.none { it.visibleIn(crop) } == true
                        val output = if (noPortrait) settings.copy(portrait = null) else settings
                        val writeCopy = photo.raw || output != Edits() || crop != null
                        if (writeCopy) {
                            context.savePhoto(photo.uri, output, PhotoGrade(output.grade, films), info, crop, forceJpeg = true)
                        }
                        writeCopy to noPortrait
                    }
                    if (missed) noFace++
                    if (written) saved++
                    finished.add(i)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed.add(photo.name) }
                catch (_: LinkageError) { failed.add(photo.name) }
                catch (_: OutOfMemoryError) { failed.add(photo.name) }
            }
            lastSave = recipe
            completed = finished
            report = BatchReport(saved, noFace, failed, total - progress)
        } finally { progress = 0 }
    }
}

internal data class BatchReport(val saved: Int, val noFace: Int, val failed: List<String>, val left: Int)

internal suspend fun Edits.forPhoto(context: Context, sample: Bitmap, box: CropBox?): Edits {
    val beauty = portrait?.settings ?: return this
    val faces = try {
        detectBeauty(context, sample).map { it.inOriginal(box) }
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { emptyList() }
    catch (_: LinkageError) { emptyList() }
    return copy(portrait = Portrait(faces, beauty))
}

@Composable
internal fun BatchPhotoEditor(input: List<BatchPhoto>, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var readable by remember(input) { mutableStateOf(input.takeIf { files -> files.none { it.raw } }) }
    var acknowledged by remember(input) { mutableStateOf(false) }
    val photos = readable
    if (photos == null) {
        // Probe each file with the same RAW decoder as the editor without
        // keeping any full-sized images or assuming a system thumbnail is decodable.
        var checked by remember { mutableIntStateOf(0) }
        LaunchedEffect(input) {
            val accepted = mutableListOf<BatchPhoto>()
            for (photo in input) {
                ensureActive()
                if (!photo.raw || withContext(Dispatchers.IO) {
                    try {
                        context.decodePhoto(photo.uri, preview = true, previewEdge = 96).recycle()
                        true
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { false }
                    catch (_: OutOfMemoryError) { false }
                }) accepted.add(photo)
                checked++
            }
            readable = accepted
        }
        AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.batch_check)) },
            text = { LinearProgressIndicator(progress = { checked.toFloat() / input.size }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(close) { Text(stringResource(android.R.string.cancel)) } })
    } else if (!acknowledged && photos.size < input.size) {
        AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.batch_edit)) },
            text = { Text(pluralStringResource(R.plurals.batch_raw, input.size - photos.size, input.size - photos.size)) },
            confirmButton = {
                if (photos.isNotEmpty()) Button({ acknowledged = true }) {
                    Text(stringResource(R.string.batch_continue, photos.size))
                } else TextButton(close) { Text(stringResource(android.R.string.ok)) }
            }, dismissButton = {
                if (photos.isNotEmpty()) TextButton(close) { Text(stringResource(android.R.string.cancel)) }
            })
    } else if (photos.size == 1) {
        PhotoEditor(photos.single().uri, close = close)
    } else {
        val batch = remember(photos) { EditorBatch(photos) }
        PhotoEditor(photos[batch.index].uri, batch, close = close)
    }
}

@Composable
internal fun BatchStrip(batch: EditorBatch, enabled: Boolean, switch: (Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scroll = rememberLazyListState((batch.index - 1).coerceAtLeast(0))
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(stringResource(R.string.batch_position, batch.index + 1, batch.photos.size),
                color = BrandColors.accent, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.batch_scope), color = BrandColors.muted,
                style = MaterialTheme.typography.labelSmall)
        }
        LazyRow(Modifier.weight(1f), state = scroll, horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(end = 12.dp)) {
            itemsIndexed(batch.photos) { i, item ->
                val selected = batch.index == i
                val shape = MaterialTheme.shapes.small
                Box(Modifier.size(46.dp).clip(shape).background(BrandColors.tile)
                    .then(if (selected) Modifier.border(2.dp, BrandColors.accent, shape) else Modifier)
                    .clickable(enabled = enabled && !selected) { switch(i) }, contentAlignment = Alignment.Center) {
                    val bitmap by produceState<Bitmap?>(null, item) {
                        value = try { context.albumThumbnail(item.uri, 160, item.name) }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { null }
                        catch (_: OutOfMemoryError) { null }
                    }
                    val image = bitmap
                    if (image == null) Text((i + 1).toString())
                    else Image(image.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
    }
}

@Composable
internal fun BatchDialogs(batch: EditorBatch) {
    if (batch.progress > 0) {
        AlertDialog(onDismissRequest = {}, title = {
            Text(stringResource(R.string.batch_progress, batch.progress, batch.total))
        }, text = {
            LinearProgressIndicator(progress = { (batch.progress - 1f) / batch.total }, modifier = Modifier.fillMaxWidth())
        }, confirmButton = {
            TextButton({ batch.stop = true }, enabled = !batch.stop) {
                Text(stringResource(if (batch.stop) R.string.batch_stopping else R.string.batch_stop))
            }
        })
    }
    batch.report?.let { report ->
        val done = { batch.report = null }
        AlertDialog(onDismissRequest = done, title = { Text(pluralStringResource(R.plurals.batch_done, report.saved, report.saved)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (report.saved > 0) Text(stringResource(R.string.batch_folder))
                    if (report.noFace > 0) Text(pluralStringResource(R.plurals.batch_faces, report.noFace, report.noFace))
                    if (report.failed.isNotEmpty()) Text(stringResource(R.string.batch_failed, report.failed.size,
                        report.failed.take(3).joinToString(", ")), color = BrandColors.peach)
                    if (report.left > 0) Text(pluralStringResource(R.plurals.batch_left, report.left, report.left))
                }
            }, confirmButton = { TextButton(done) { Text(stringResource(android.R.string.ok)) } })
    }
}
