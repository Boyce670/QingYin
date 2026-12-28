package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

private val StackMode.amount: String
    get() = if (count.first == count.last) count.first.toString() else "${count.first}–${count.last}"

private val StackMode.glyph get() = when (this) {
    StackMode.NIGHT -> Icons.Default.NightsStay
    StackMode.DETAIL -> Icons.Default.ZoomIn
    StackMode.DOUBLE -> Icons.Default.FilterNone
    StackMode.CLEAN -> Icons.Default.PersonRemove
    StackMode.SLOW -> Icons.Default.Waves
    StackMode.LIGHT -> Icons.Default.AutoAwesome
    StackMode.DARK -> Icons.Default.Contrast
    StackMode.SLICE -> Icons.Default.ViewWeek
    StackMode.RGB -> Icons.Default.FilterVintage
}

private val groups = listOf(
    R.string.stack_enhance to listOf(StackMode.NIGHT, StackMode.DETAIL, StackMode.CLEAN),
    R.string.stack_art to listOf(StackMode.DOUBLE, StackMode.RGB, StackMode.SLICE),
    R.string.stack_motion to listOf(StackMode.SLOW, StackMode.LIGHT, StackMode.DARK)
)

@Composable
private fun StackMenu(onPick: (StackMode) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Text(stringResource(R.string.stack_headline), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.stack_intro), Modifier.padding(top = 6.dp),
            color = BrandColors.muted, style = MaterialTheme.typography.bodyMedium)
        for ((title, modes) in groups) {
            val tint = when (title) {
                R.string.stack_enhance -> BrandColors.accent
                R.string.stack_art -> BrandColors.lilac
                else -> BrandColors.mint
            }
            Text(stringResource(title), Modifier.padding(top = 20.dp, bottom = 8.dp),
                color = tint, style = MaterialTheme.typography.labelLarge)
            Column(Modifier.clip(MaterialTheme.shapes.large).background(BrandColors.surface)) {
                modes.forEachIndexed { i, mode ->
                    if (i != 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = BrandColors.tile)
                    Row(Modifier.fillMaxWidth().clickable { onPick(mode) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(42.dp).clip(MaterialTheme.shapes.medium).background(tint.copy(alpha = .12f)),
                            contentAlignment = Alignment.Center) {
                            Icon(mode.glyph, null, tint = tint, modifier = Modifier.size(23.dp))
                        }
                        Text(stringResource(mode.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.stack_count, mode.amount), color = BrandColors.muted,
                            style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.Default.ChevronRight, null, Modifier.size(17.dp), tint = BrandColors.muted)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun StackStudio(close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf<StackMode?>(null) }
    var uris by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    var active by rememberSaveable { mutableIntStateOf(0) }
    var opacity by rememberSaveable { mutableFloatStateOf(.5f) }
    var blend by rememberSaveable { mutableIntStateOf(0) }
    var warning by remember { mutableStateOf<StackFailure?>(null) }
    val cache = remember { mutableStateMapOf<Uri, StackFrame?>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf(StackProgress(R.string.stack_loading, 0f, 1)) }
    var stopping by remember { mutableStateOf(false) }
    var composite by rememberSaveable { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        if (composite?.isFile == false) {
            composite = null
            warning = StackFailure(R.string.stack_failed)
        }
        withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 86_400_000L
            context.cacheDir.listFiles()?.filter { it.name.startsWith("stack-") &&
                it.extension == "png" && it != composite && it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }
    // Decode only newly added thumbnails. Moving frames or returning from the editor is cheap.
    LaunchedEffect(uris) {
        cache.keys.toList().filterNot { it in uris }.forEach { cache.remove(it) }
        for (uri in uris) if (!cache.containsKey(uri)) {
            cache[uri] = try {
                withContext(Dispatchers.IO) {
                    var size = StackSize(0, 0)
                    val bitmap = context.decodePhoto(uri, true, previewEdge = 640) { w, h -> size = StackSize(w, h) }
                    StackFrame(uri, bitmap, size, context.isRawPhoto(uri))
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null }
              catch (_: OutOfMemoryError) { null }
        }
    }

    fun add(items: List<Uri>) {
        if (items.isEmpty()) return
        val merged = (uris + items).distinct()
        if (merged.size > 9) {
            warning = StackFailure(R.string.stack_limit)
            return
        }
        warning = if (merged.size < uris.size + items.size) StackFailure(R.string.stack_duplicates) else null
        uris = ArrayList(merged)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9), ::add)
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::add)
    val pick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    fun run(plan: StackPlan) {
        if (job != null) return
        warning = null
        stopping = false
        progress = StackProgress(R.string.stack_loading, 0f, 1)
        job = scope.launch {
            var temporary: File? = null
            try {
                val file = withContext(Dispatchers.IO) {
                    val output = File.createTempFile("stack-", ".png", context.cacheDir)
                    temporary = output
                    StackEngine.write(context, plan, output) { progress = it }
                    output
                }
                composite = file
                temporary = null
            } catch (e: CancellationException) { throw e }
              catch (e: StackFailure) { warning = e }
              catch (_: OutOfMemoryError) { warning = StackFailure(R.string.grade_memory) }
              catch (_: LinkageError) { warning = StackFailure(R.string.stack_failed) }
              catch (_: Exception) { warning = StackFailure(R.string.stack_failed) }
            finally {
                temporary?.delete()
                job = null
            }
        }
    }
    fun back() {
        if (mode == null) close() else {
            mode = null
            warning = null
        }
    }
    BackHandler(enabled = composite == null && job == null, onBack = ::back)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val current = mode
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.album_back)) }
            Text(stringResource(current?.title ?: R.string.stack_title), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge)
            if (current != null) TextButton(::back) { Text(stringResource(R.string.stack_switch)) }
        }
        if (current == null) {
            StackMenu { mode = it }
        } else {
            val ordered = uris.map { cache[it] }
            val broken = uris.indexOfFirst { cache.containsKey(it) && cache[it] == null }
            val loading = uris.any { !cache.containsKey(it) }
            val frames = ordered.filterNotNull()
            val plan = if (uris.size in current.count && frames.size == uris.size)
                StackPlan(current, frames, blend, opacity) else null
            val mismatch = if (plan != null && current.register)
                frames.indexOfFirst { it.original != frames.first().original } else -1
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(current.hint), color = BrandColors.muted,
                    style = MaterialTheme.typography.bodyMedium)
                if (uris.isEmpty()) {
                    Column(Modifier.fillMaxWidth().heightIn(min = 220.dp).clip(MaterialTheme.shapes.large)
                        .background(BrandColors.tile).clickable { pick() }.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(current.glyph, null, Modifier.size(52.dp), tint = BrandColors.lilac)
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.stack_add), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.stack_count, current.amount), color = BrandColors.muted)
                    }
                } else {
                    if (composite == null) StackPreview(plan, ordered.getOrNull(active)?.thumb, active, uris.size)
                    StackStrip(ordered, active, { active = it }) { delta ->
                        val order = ArrayList(uris)
                        val item = order.removeAt(active)
                        if (delta != 0) order.add(active + delta, item)
                        active = (active + delta).coerceIn(0, order.lastIndex.coerceAtLeast(0))
                        warning = null
                        uris = order
                    }
                    if (current == StackMode.DOUBLE && uris.size == 2)
                        BlendOptions(blend, opacity, { blend = it }, { opacity = it })
                }
                if (uris.size < current.count.last) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { pick() }, Modifier.weight(1f), contentPadding = PaddingValues(10.dp)) {
                            Icon(Icons.Default.Add, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(if (uris.isEmpty()) R.string.stack_gallery else R.string.stack_more))
                        }
                        OutlinedButton({ documents.launch(arrayOf("image/*", "application/octet-stream")) },
                            Modifier.weight(1f), contentPadding = PaddingValues(10.dp)) {
                            Text(stringResource(R.string.stack_files))
                        }
                    }
                }
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val issue = when {
                    broken >= 0 -> StackFailure(R.string.stack_decode_error, broken+1)
                    mismatch >= 0 -> StackFailure(R.string.stack_size_error, mismatch+1)
                    else -> warning
                }
                if (issue != null) Text(stringResource(issue.messageId, issue.index),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                if (uris.isNotEmpty() && uris.size !in current.count)
                    Text(stringResource(R.string.stack_range, current.amount, uris.size), color = BrandColors.peach)
                Text(stringResource(if (current.register) R.string.stack_align_hint else R.string.stack_fit),
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.muted)
                if (plan != null && plan.size != frames.first().original) {
                    Text(stringResource(R.string.stack_scaled), style = MaterialTheme.typography.bodySmall, color = BrandColors.muted)
                }
                Spacer(Modifier.height(4.dp))
            }
            Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (plan != null && mismatch < 0)
                    Text(stringResource(R.string.stack_result, plan.output.w, plan.output.h),
                        Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.labelMedium, color = BrandColors.muted)
                Button({ plan?.let { run(it) } }, enabled = plan != null && mismatch < 0 && job == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.large) {
                    Text(stringResource(R.string.stack_start), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    job?.let { task ->
        fun cancel() { stopping = true; task.cancel() }
        AlertDialog(onDismissRequest = ::cancel, title = {
            Text(if (stopping) stringResource(R.string.stack_stopping)
                else stringResource(progress.stage, progress.index, uris.size))
        }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.stack_working))
            }
        }, confirmButton = {
            TextButton(::cancel, enabled = !stopping) { Text(stringResource(R.string.stack_cancel)) }
        })
    }
    composite?.let { file ->
        // Preserve the private source when Android recreates the activity. A deliberate
        // editor exit releases it; abandoned files are cleaned on a subsequent launch.
        PhotoEditor(Uri.fromFile(file), composite = true) {
            composite = null
            file.delete()
        }
    }
}

@Composable
private fun StackPreview(plan: StackPlan?, thumb: Bitmap?, active: Int, count: Int) {
    val creative = plan?.takeUnless { it.mode.register }
    var inputs by remember(creative?.frames) { mutableStateOf<Array<ByteBuffer>?>(null) }
    var output by remember(creative?.frames, creative?.mode) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(creative) { mutableStateOf(false) }
    LaunchedEffect(creative) {
        if (creative == null) return@LaunchedEffect
        try {
            if (output != null) delay(28)
            val data = inputs ?: withContext(Dispatchers.Default) {
                StackEngine.previewInputs(creative.frames)
            }.also { inputs = it }
            output = withContext(Dispatchers.Default) { StackEngine.preview(creative, data) }
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { failed = true }
          catch (_: LinkageError) { failed = true }
          catch (_: OutOfMemoryError) { failed = true }
    }
    Box(Modifier.fillMaxWidth().height(232.dp).clip(MaterialTheme.shapes.large)
        .background(BrandColors.tile), contentAlignment = Alignment.Center) {
        (output ?: thumb)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        Text(when {
            failed -> stringResource(R.string.stack_preview_error)
            output != null -> stringResource(R.string.stack_live)
            else -> stringResource(R.string.stack_source, active + 1, count)
        }, Modifier.align(Alignment.TopStart).padding(8.dp).clip(MaterialTheme.shapes.medium)
            .background(BrandColors.surface.copy(alpha = .9f)).padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun StackStrip(frames: List<StackFrame?>, active: Int, select: (Int) -> Unit, move: (Int) -> Unit) {
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(active) {
        val x = with(density) { (active * 68).dp.roundToPx() }
        scroll.animateScrollTo((x - scroll.viewportSize / 2 + with(density) { 30.dp.roundToPx() }).coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        frames.forEachIndexed { index, frame ->
            Box(Modifier.size(60.dp).clip(MaterialTheme.shapes.medium).background(BrandColors.tile)
                .border(2.dp, if (index == active) BrandColors.accent else BrandColors.tile, MaterialTheme.shapes.medium)
                .clickable { select(index) }.padding(3.dp), contentAlignment = Alignment.Center) {
                frame?.let { Image(it.thumb.asImageBitmap(), stringResource(R.string.stack_slot, index + 1),
                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
                Text((index + 1).toString(), Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(8.dp))
                    .background(BrandColors.surface.copy(alpha = .88f)).padding(horizontal = 5.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.stack_slot, active + 1), Modifier.weight(1f), color = BrandColors.muted)
        IconButton({ move(-1) }, enabled = active > 0) {
            Icon(Icons.Default.ChevronLeft, stringResource(R.string.stack_move_left))
        }
        IconButton({ move(1) }, enabled = active < frames.lastIndex) {
            Icon(Icons.Default.ChevronRight, stringResource(R.string.stack_move_right))
        }
        TextButton({ move(0) }) { Text(stringResource(R.string.stack_remove)) }
    }
}

@Composable
private fun BlendOptions(blend: Int, opacity: Float, setBlend: (Int) -> Unit, setOpacity: (Float) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(R.string.stack_normal, R.string.stack_screen, R.string.stack_multiply, R.string.stack_soft)
            .forEachIndexed { i, label -> Choice(stringResource(label), i == blend, true) { setBlend(i) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.stack_alpha), style = MaterialTheme.typography.labelMedium)
        EditorSlider(opacity, setOpacity, Modifier.weight(1f), true, 0f..1f)
        Text("${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
    }
}
