package com.boyce.guangjian.grading

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.roundToInt

internal data class Edits(val grade: Grade = Grade(), val frame: Frame = Frame(), val mark: Signature = Signature(),
                          val portrait: Portrait? = null)

internal suspend fun Bitmap.renderPreview(
    edits: Edits, info: PhotoInfo, films: SpectralLooks, resources: android.content.res.Resources, crop: CropBox? = null
): Bitmap {
    val grade = edits.grade
    currentCoroutineContext().ensureActive()
    val toned = if (grade == Grade() && edits.portrait == null) this else copy(Bitmap.Config.ARGB_8888, true).also { image ->
        edits.portrait?.let { image.retouch(it, crop) }
        if (grade != Grade()) image.render(PhotoGrade(grade, films))
    }
    currentCoroutineContext().ensureActive()
    return toned.renderMark(edits, info, resources)
}

private enum class Adjustment(val label: Int, val range: ClosedFloatingPointRange<Float>) {
    MIX(R.string.grade_intensity, 0f..1f),
    EV(R.string.grade_exposure, -2f..2f),
    HIGHLIGHTS(R.string.grade_highlights, -1f..1f),
    SHADOWS(R.string.grade_shadows, -1f..1f),
    WARMTH(R.string.grade_warmth, -1f..1f),
    CONTRAST(R.string.grade_contrast, -1f..1f),
    SATURATION(R.string.grade_saturation, -1f..1f);

    fun value(g: Grade) = when (this) {
        MIX -> g.strength
        EV -> g.exposure
        HIGHLIGHTS -> g.highlights
        SHADOWS -> g.shadows
        WARMTH -> g.warmth
        CONTRAST -> g.contrast
        SATURATION -> g.saturation
    }

    fun update(g: Grade, v: Float) = when (this) {
        MIX -> g.copy(strength = v)
        EV -> g.copy(exposure = v)
        HIGHLIGHTS -> g.copy(highlights = v)
        SHADOWS -> g.copy(shadows = v)
        WARMTH -> g.copy(warmth = v)
        CONTRAST -> g.copy(contrast = v)
        SATURATION -> g.copy(saturation = v)
    }
}

private enum class Panel(val title: Int) {
    FILM(R.string.grade_films), ADJUST(R.string.grade_tools), BEAUTY(R.string.beauty_title),
    CROP(R.string.crop_title), FRAME(R.string.grade_frames), MARK(R.string.grade_signature), PRESETS(R.string.presets)
}

@Composable
private fun Controls(edits: Edits, source: Bitmap?, films: SpectralLooks, info: PhotoInfo, pickLogo: () -> Unit,
                     enabled: Boolean, openCrop: () -> Unit, hasCrop: Boolean,
                     beauty: @Composable () -> Unit, preset: Grade?, onPreset: (Grade?) -> Unit, change: (Edits) -> Unit) {
    var panel by rememberSaveable { mutableStateOf(Panel.FILM) }
    var adjustment by rememberSaveable { mutableStateOf(Adjustment.EV) }
    val grade = edits.grade
    val frame = edits.frame
    var pair by remember { mutableStateOf(frame.mat == Mat.NONE) }
    var previousFrame by remember { mutableStateOf(frame) }
    // Only manual frame changes, full presets and reset establish a new baseline.
    var expectedFrame by remember { mutableStateOf(frame) }
    LaunchedEffect(frame, edits == Edits()) {
        if (frame != expectedFrame || edits == Edits()) {
            expectedFrame = frame
            previousFrame = frame
            pair = frame.mat == Mat.NONE
        }
    }
    val thumbnail = remember(source) {
        source?.let {
            val scale = minOf(1f, 180f / maxOf(it.width, it.height))
            Bitmap.createScaledBitmap(it, (it.width * scale).roundToInt().coerceAtLeast(1),
                (it.height * scale).roundToInt().coerceAtLeast(1), true)
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        .background(BrandColors.surface).padding(horizontal = 12.dp, vertical = 9.dp)) {
        // Let longer translated labels use their natural width. Only scroll when needed.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth
            val compact = available < 350.dp
            val label = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
            Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = available),
                horizontalArrangement = Arrangement.SpaceBetween) {
                for (p in Panel.entries) {
                    val active = p == panel
                    val (icon, tint) = when (p) {
                        Panel.FILM -> Icons.Default.CameraRoll to BrandColors.accent
                        Panel.ADJUST -> Icons.Default.Tune to BrandColors.mint
                        Panel.BEAUTY -> Icons.Default.FaceRetouchingNatural to BrandColors.peach
                        Panel.CROP -> Icons.Default.Crop to BrandColors.mint
                        Panel.FRAME -> Icons.Default.CropFree to BrandColors.peach
                        Panel.MARK -> Icons.Default.EditNote to BrandColors.lilac
                        Panel.PRESETS -> Icons.Default.Dashboard to BrandColors.accent
                    }
                    Column(Modifier.widthIn(min = if (compact) 36.dp else 42.dp).heightIn(min = 51.dp).clip(RoundedCornerShape(15.dp))
                        .background(if (active) tint.copy(alpha = .16f) else Color.Transparent)
                        .selectable(active, enabled = enabled, role = Role.Tab) {
                            if (p == Panel.CROP) openCrop() else panel = p
                        }.padding(horizontal = if (compact) 2.dp else 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = tint)
                        Text(stringResource(p.title) + if (p == Panel.CROP && hasCrop) " •" else "",
                            style = label, maxLines = 1,
                            color = if (active) tint else BrandColors.muted)
                    }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        key(panel) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (panel) {
                    Panel.FILM -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (film in listOf(null) + Stock.entries) {
                                val target = grade.selectFilm(film, preset)
                                val tile by produceState(thumbnail, thumbnail, target) {
                                    value = thumbnail
                                    if (target != Grade() && thumbnail != null) {
                                        try {
                                            value = withContext(Dispatchers.Default) {
                                                val filter = PhotoGrade(target, films)
                                                ensureActive()
                                                thumbnail.copy(Bitmap.Config.ARGB_8888, true).also { it.render(filter) }
                                            }
                                        } catch (cancel: CancellationException) { throw cancel }
                                        catch (_: Exception) { value = null }
                                        catch (_: LinkageError) { value = null }
                                    }
                                }
                                val active = film == grade.stock
                                val caption = film?.label ?: stringResource(R.string.grade_none)
                                Column(Modifier.width(92.dp).clip(RoundedCornerShape(13.dp))
                                    .selectable(active, enabled, role = Role.RadioButton) {
                                        if (!active || preset != null) {
                                            onPreset(null)
                                            change(edits.copy(grade = target))
                                        }
                                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(92.dp, 65.dp).clip(RoundedCornerShape(13.dp)).background(BrandColors.tile)
                                        .border(2.dp, if (active) BrandColors.accent else Color.Transparent, RoundedCornerShape(13.dp))) {
                                        tile?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(3.dp),
                                            contentScale = ContentScale.Fit) }
                                    }
                                    Text(caption, Modifier.padding(top = 4.dp), maxLines = 1,
                                        color = if (active) BrandColors.accent else BrandColors.text, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (grade.stock == null) Hint(R.string.grade_mix_hint)
                        else Parameter(Adjustment.MIX, grade, enabled) { change(edits.copy(grade = it)) }
                    }
                    Panel.ADJUST -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()).height(84.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (tool in Adjustment.entries.drop(1)) {
                                Choice(stringResource(tool.label) + if (tool.value(grade) != 0f) " •" else "",
                                    adjustment == tool, enabled, tint = BrandColors.mint) { adjustment = tool }
                            }
                        }
                        Parameter(adjustment, grade, enabled) { change(edits.copy(grade = it)) }
                    }
                    Panel.BEAUTY -> beauty()
                    Panel.CROP -> Unit // Opens a full-screen tool, preserving the active panel.
                    Panel.PRESETS -> PresetControls(edits.copy(portrait = null), info, thumbnail, films, enabled) { selected ->
                        previousFrame = selected.frame
                        pair = selected.frame.mat == Mat.NONE
                        onPreset(selected.grade)
                        change(selected.copy(portrait = edits.portrait))
                    }
                    Panel.MARK -> WatermarkPanel(edits, info, source, films, enabled, pickLogo, pair, { on ->
                        pair = on
                        val target = if (on) edits.mark.style?.frame else previousFrame
                        if (on) previousFrame = frame
                        expectedFrame = target ?: frame
                        if (target != null) change(edits.copy(frame = target))
                    }) { next ->
                        expectedFrame = next.frame
                        change(next)
                    }
                    Panel.FRAME -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()).height(84.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (style in Mat.entries) {
                                val active = style == frame.mat
                                Column(Modifier.width(80.dp).selectable(active, enabled, role = Role.RadioButton) {
                                    if (!active) change(edits.copy(frame = frame.copy(mat = style,
                                        border = when {
                                            style == Mat.BLUR || style == Mat.SOLID ->
                                                if (frame.mat == Mat.BLUR || frame.mat == Mat.SOLID) frame.border else 14
                                            else -> 6
                                        })))
                                }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    val tile = remember(thumbnail, style, info) { thumbnail?.withFrame(Frame(style, 9), info) }
                                    Box(Modifier.size(76.dp, 60.dp).background(BrandColors.tile, RoundedCornerShape(6.dp))
                                        .border(2.dp, if (active) BrandColors.accent else Color.Transparent, RoundedCornerShape(6.dp))) {
                                        tile?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(5.dp),
                                            contentScale = ContentScale.Fit) }
                                    }
                                    Text(stringResource(style.title), Modifier.padding(top = 4.dp), maxLines = 1,
                                        color = if (active) BrandColors.accent else BrandColors.text, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (frame.mat == Mat.CALENDAR && info.date.isEmpty()) Hint(R.string.grade_no_date)
                        if (frame.mat == Mat.SOLID) SolidPalette(frame.color, enabled) {
                            change(edits.copy(frame = frame.copy(color = it)))
                        }
                        if (frame.mat == Mat.NONE) Hint(R.string.grade_frame_skip)
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.grade_border), style = MaterialTheme.typography.labelMedium)
                            EditorSlider(frame.border.toFloat(), { change(edits.copy(frame = frame.copy(border = it.roundToInt()))) },
                                Modifier.weight(1f).padding(horizontal = 10.dp), enabled = enabled, valueRange = 2f..16f, steps = 13)
                            Text("${frame.border}%", Modifier.width(42.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(id: Int) {
    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(id), color = BrandColors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Parameter(tool: Adjustment, grade: Grade, enabled: Boolean, change: (Grade) -> Unit) {
    val value = tool.value(grade)
    val label = stringResource(tool.label)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        EditorSlider(value, { change(tool.update(grade, (it * 100).roundToInt() / 100f)) },
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = label },
            enabled = enabled, valueRange = tool.range)
        Text(if (tool == Adjustment.EV) String.format(Locale.ROOT, "%+.2f", value)
             else "${(value * 100).roundToInt()}%", Modifier.width(52.dp), style = MaterialTheme.typography.labelLarge)
        IconButton({ change(tool.update(grade, tool.value(Grade()))) }, enabled = enabled) {
            Icon(Icons.Default.RestartAlt, stringResource(R.string.grade_reset_tool), Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun PhotoEditor(uri: Uri, batch: EditorBatch? = null, composite: Boolean = false, close: () -> Unit) = key(uri) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val films = remember { SpectralLooks(context.assets) }
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var edits by remember { mutableStateOf(batch?.style ?: Edits()) }
    var presetGrade by remember { mutableStateOf(batch?.preset) }
    // A crop belongs to this photograph, never to a reusable preset.
    var cropped by remember { mutableStateOf<CroppedPhoto?>(null) }
    var cropping by remember { mutableStateOf(false) }
    var sourceSize by remember { mutableStateOf(IntSize.Zero) }
    var renderedBox by remember { mutableStateOf<CropBox?>(null) }
    var savedBox by remember { mutableStateOf<CropBox?>(null) }
    val working = cropped?.bitmap ?: original
    val box = cropped?.box
    // Scan each new working area once, even if it contains a previously edited face.
    var faces by remember(working, box) { mutableStateOf<List<FaceMesh>?>(null) }
    var faceError by remember(working, box) { mutableStateOf(false) }
    var faceAttempt by remember(working, box) { mutableIntStateOf(0) }
    var info by remember { mutableStateOf(PhotoInfo()) }
    var held by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val hints = remember { context.getSharedPreferences("editor_hints", android.content.Context.MODE_PRIVATE) }
    var guide by remember { mutableStateOf(!hints.getBoolean("preview_seen", false)) }
    fun finishGuide() {
        hints.edit().putBoolean("preview_seen", true).apply()
        guide = false
    }
    var loadingLogo by remember { mutableStateOf(false) }
    var logoDialog by remember { mutableStateOf(false) }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { logoUri ->
        if (logoUri != null) scope.launch {
            loadingLogo = true
            try {
                val logo = withContext(Dispatchers.IO) { context.decodePhoto(logoUri, preview = true) }
                edits = edits.copy(mark = edits.mark.copy(logo = logo, brand = null, autoBrand = false, tintLogo = false))
            } catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { Toast.makeText(context, R.string.grade_memory, Toast.LENGTH_SHORT).show() }
            catch (_: Exception) { Toast.makeText(context, R.string.grade_loadfail, Toast.LENGTH_SHORT).show() }
            finally { loadingLogo = false }
        }
    }
    var rendered by remember { mutableStateOf<Edits?>(null) }
    var saved by remember { mutableStateOf(Edits()) }
    var rawSource by remember { mutableStateOf(false) }
    var converted by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }

    val ready = rendered == edits && renderedBox == box
    val recipe = batch?.let { BatchRecipe(edits.sharedStyle(), it.crops.toMap()) }
    val pendingCount = remember(recipe, batch?.lastSave, batch?.completed) {
        if (batch != null && recipe != null) batch.pendingCount(recipe) else 0
    }
    val dirty = if (batch == null) edits != saved || savedBox != box || (composite && original != null && !converted)
        else pendingCount > 0 && (edits != Edits() || batch.crops.isNotEmpty())
    val canSave = if (batch == null) dirty || (rawSource && !converted) else pendingCount > 0
    fun dismiss() {
        if (!saving) {
            if (dirty) confirm = true else close()
        }
    }

    LaunchedEffect(uri) {
        try {
            if (batch == null && !composite) rawSource = withContext(Dispatchers.IO) { context.isRawPhoto(uri) }
            if (!composite) info = withContext(Dispatchers.IO) { context.photoInfo(uri) }
            val (photo, size) = withContext(Dispatchers.IO) {
                var size = IntSize.Zero
                val photo = context.decodePhoto(uri, preview = true) { w, h -> size = IntSize(w, h) }
                photo to size
            }
            if (batch != null) {
                val crop = batch.crops[batch.index]
                val restored = crop?.let {
                    val r = it.box.pixels(photo.width, photo.height)
                    CroppedPhoto(it.box, Bitmap.createBitmap(photo, r.left, r.top, r.width(), r.height()), it.format)
                }
                val style = batch.style
                if (style.portrait != null) {
                    edits = withContext(Dispatchers.Default) {
                        style.forPhoto(context, restored?.bitmap ?: photo, crop?.box)
                    }
                }
                cropped = restored
            }
            sourceSize = size
            original = photo
        } catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { error = R.string.grade_memory }
        catch (_: Exception) { error = R.string.grade_loadfail }
    }
    LaunchedEffect(working, edits) {
        val source = working ?: return@LaunchedEffect
        if (ready) return@LaunchedEffect
        val settings = edits
        error = 0
        try {
            if (settings == Edits()) preview = source
            else {
                delay(35)
                preview = withContext(Dispatchers.Default) {
                    source.renderPreview(settings, info, films, context.resources, box)
                }
            }
            rendered = settings
            renderedBox = box
        } catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { error = R.string.grade_memory }
        catch (_: LinkageError) { error = R.string.grade_previewfail }
        catch (_: Exception) { error = R.string.grade_previewfail }
    }
    fun save() {
        if (saving || loadingLogo || cropping || !ready) return
        val settings = edits
        error = 0
        saving = true
        scope.launch {
            try {
                if (batch != null && recipe != null) {
                    batch.save(context, recipe, settings, films)
                    return@launch
                }
                val size = withContext(Dispatchers.IO) {
                    context.savePhoto(uri, settings,
                        PhotoGrade(settings.grade, films), info, box, forceJpeg = rawSource || composite)
                }
                converted = true
                saved = settings
                savedBox = box
                Toast.makeText(context, context.getString(R.string.grade_saved, size), Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) { throw e }
            catch (_: PhotoTooLarge) { error = R.string.grade_memory }
            catch (_: OutOfMemoryError) { error = R.string.grade_memory }
            catch (_: Exception) { error = R.string.grade_savefail }
            finally { saving = false }
        }
    }

    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        com.boyce.guangjian.SystemBarIcons(window)
        Surface(Modifier.fillMaxSize(), color = BrandColors.background, contentColor = BrandColors.text) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val enabled = !saving && !loadingLogo && !cropping && original != null
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::dismiss, enabled = !saving) {
                        Icon(Icons.Default.Close, stringResource(R.string.grade_close))
                    }
                    if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 360)
                        IconButton({ credits = true }, enabled = !cropping) {
                            Icon(Icons.Default.Info, stringResource(R.string.viewer_help))
                        }
                    Spacer(Modifier.weight(1f))
                    TextButton({
                        edits = Edits()
                        presetGrade = null
                        cropped = null
                        batch?.let { it.crops.remove(it.index) }
                        error = 0
                    }, enabled = enabled, contentPadding = PaddingValues(6.dp)) {
                        Text(stringResource(R.string.grade_reset))
                    }
                    Button(::save, shape = MaterialTheme.shapes.medium, enabled = !held && enabled && ready && canSave,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandColors.accent,
                            contentColor = BrandColors.onAccent)) {
                        Text(when {
                            saving -> stringResource(R.string.grade_saving)
                            batch != null -> stringResource(R.string.batch_save, pendingCount.takeIf { it > 0 } ?: batch.photos.size)
                            rawSource || composite -> stringResource(R.string.batch_jpg)
                            else -> stringResource(R.string.grade_save)
                        })
                    }
                }
                if (batch != null) BatchStrip(batch, !saving && !loadingLogo && !cropping && !held) {
                    batch.switch(it, edits, presetGrade)
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val wide = maxWidth > maxHeight && maxWidth >= 550.dp
                    val controlHeight = maxHeight * .54f
                    val photo: @Composable (Modifier) -> Unit = { modifier ->
                        Box(modifier.background(BrandColors.background), contentAlignment = Alignment.Center) {
                            (if (held) original else preview)?.let {
                                Image(it.asImageBitmap(), stringResource(R.string.grade_hold),
                                    Modifier.fillMaxSize().previewTaps(enabled, { held = it },
                                        { expanded = true }), contentScale = ContentScale.Fit)
                                if (enabled && !held) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                                    PreviewButton(false) { expanded = true }
                                }
                            }
                            if (error != 0) Text(stringResource(error), color = Color.White, modifier =
                                Modifier.background(Color.Black.copy(alpha = 0.8f)).padding(16.dp))
                            else if (saving || loadingLogo || !ready) CircularProgressIndicator(Modifier.size(30.dp))
                            if (held) Text(stringResource(R.string.grade_before), color = Color.White, modifier =
                                Modifier.align(Alignment.TopCenter).padding(12.dp)
                                    .background(Color.Black.copy(alpha = .64f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 5.dp))
                        }
                    }
                    val beauty: @Composable () -> Unit = {
                        val input = working
                        LaunchedEffect(input, box, faceAttempt) {
                            if (input == null || faces != null || faceError) return@LaunchedEffect
                            try {
                                val thorough = faceAttempt > 0
                                faces = withContext(Dispatchers.Default) {
                                    detectBeauty(context, input, thorough).map { it.inOriginal(box) }
                                }
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: OutOfMemoryError) { faceError = true }
                            catch (_: LinkageError) { faceError = true }
                            catch (_: Exception) { faceError = true }
                        }
                        val detected = mergeFaces(edits.portrait?.faces.orEmpty(), faces.orEmpty(), box)
                        val count = detected.count { it.visibleIn(box) }
                        val status = when {
                            faces != null || count > 0 -> count
                            faceError -> -2
                            else -> -1
                        }
                        BeautyPanel(edits.portrait?.settings ?: Beauty(), enabled, status, {
                                faces = null
                                faceError = false
                                faceAttempt++
                            }) { next ->
                            if (enabled && count > 0) {
                                edits = edits.copy(portrait = if (next == Beauty()) null else Portrait(detected, next))
                            }
                        }
                    }
                    val controls: @Composable () -> Unit = {
                        Controls(edits, working, films, info, { logoDialog = true }, enabled,
                            { cropping = true }, cropped != null, beauty, presetGrade, { presetGrade = it }) {
                            if (!cropping && !saving) edits = it
                        }
                    }
                    if (wide) Row(Modifier.fillMaxSize()) {
                        photo(Modifier.weight(1f).fillMaxHeight())
                        Box(Modifier.width(308.dp).align(Alignment.CenterVertically)) { controls() }
                    } else Column(Modifier.fillMaxSize()) {
                        photo(Modifier.weight(1f).fillMaxWidth())
                        Box(Modifier.heightIn(max = controlHeight)) { controls() }
                    }
                }
            }
        }
        if (batch != null) BatchDialogs(batch)
        if (logoDialog) LogoChooser(
            close = { logoDialog = false },
            custom = {
                logoDialog = false
                logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            activeId = edits.mark.brand?.id,
            selected = { logo, brand ->
                edits = edits.copy(mark = edits.mark.copy(logo = logo, brand = brand, autoBrand = false, tintLogo = brand.monochrome))
                logoDialog = false
            }
        )
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.grade_discard)) },
            confirmButton = { TextButton(close) { Text(stringResource(R.string.grade_leave)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.grade_stay)) } })
        val input = original
        val shown = preview
        if (cropping && input != null) {
            CropEditor(input, sourceSize, cropped, edits, info, films,
                cancel = { cropping = false },
                commit = { crop, output ->
                    cropped = crop
                    if (batch != null) {
                        if (crop == null) batch.crops.remove(batch.index)
                        else batch.crops[batch.index] = BatchCrop(crop.box, crop.format)
                    }
                    if (output != null) {
                        preview = output
                        rendered = edits
                        renderedBox = crop?.box
                    }
                    error = 0
                    cropping = false
                })
        }
        if (input != null && shown != null && !cropping && !saving && !loadingLogo) {
            if (guide && !credits) PreviewGuide(::finishGuide) {
                finishGuide()
                expanded = true
            }
            if (expanded) PhotoViewer(uri, input, shown, rendered ?: edits, renderedBox, info, films) {
                expanded = false
            }
        }
        if (credits) Credits(showGuide = { credits = false; guide = true }) { credits = false }
    }
}

@Composable
private fun Credits(showGuide: () -> Unit, close: () -> Unit) {
    val browser = LocalUriHandler.current
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.viewer_help)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FilledTonalButton(showGuide, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.TouchApp, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.viewer_guide))
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.grade_info), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("DokaCam · © 2026 Wen-jh · MIT · MediaPipe Tasks Vision")
                TextButton({ browser.openUri("https://github.com/Wen-jh/DokaCam") }) {
                    Text("Wen-jh/DokaCam")
                }
                Text("photo_watermark · MIT")
                TextButton({ browser.openUri("https://github.com/go-farther-and-farther/photo_watermark") }) {
                    Text("go-farther-and-farther/photo_watermark")
                }
                Text("SIL OFL 1.1 · IBM Plex Sans · Ma Shan Zheng · LXGW WenKai · Noto Serif SC · ZCOOL KuaiLe · " +
                    "Long Cang · Smiley Sans · Liu Jian Mao Cao · Zhi Mang Xing · " +
                    "Great Vibes · Pacifico · Playfair Display · Space Mono · Caveat · Montserrat · " +
                    "Lora · Bebas Neue · Allura · Cinzel · Josefin Sans · Sacramento · Anton")
                Text("Spektrafilm for Android by Akshay Sharma · GPLv3")
                TextButton({ browser.openUri("https://github.com/thetechgeekko/Spektrafilm-android") }) {
                    Text("github.com/thetechgeekko/Spektrafilm-android")
                }
                Text("Film modeling powered by spektrafilm (Andrea Volpato)")
                TextButton({ browser.openUri("https://github.com/andreavolpato/spektrafilm") }) {
                    Text("github.com/andreavolpato/spektrafilm")
                }
                Text("QingYin · GPLv3 · OpenInstaCine (Apache 2.0) · Spektrafilm for Android (GPLv3)")
            }
        }, confirmButton = { TextButton(close) { Text(stringResource(R.string.grade_ok)) } })
}

@Composable
internal fun MarkContent(mark: Signature, detected: Brand?, pickLogo: () -> Unit,
                         enabled: Boolean, change: (Signature) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    if (editing) {
        var text by remember { mutableStateOf(mark.caption) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(stringResource(R.string.grade_text)) },
            text = { OutlinedTextField(text, { if (it.length <= 60) text = it.replace('\n', ' ') },
                singleLine = true, supportingText = { Text("${text.length}/60") }) },
            confirmButton = { TextButton({ change(mark.copy(caption = text.trim())); editing = false }) {
                Text(stringResource(R.string.grade_done))
            } }, dismissButton = { TextButton({ editing = false }) { Text(stringResource(R.string.grade_cancel)) } })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(pickLogo, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) {
            if (mark.autoBrand && detected != null) {
                BrandThumbnail(detected, Modifier.padding(end = 6.dp).size(36.dp, 24.dp))
            }
            mark.logo?.let { bitmap ->
                val thumb = Modifier.padding(end = 6.dp).size(36.dp, 24.dp)
                if (mark.brand != null) BrandThumbnail(mark.brand, thumb)
                else Image(bitmap.asImageBitmap(), null, thumb)
            }
            Text(stringResource(if (mark.logo == null && !mark.autoBrand) R.string.grade_logo else R.string.grade_logo_change))
        }
        if (mark.logo != null) IconButton({ change(mark.copy(logo = null, brand = null, autoBrand = false)) }, enabled = enabled) {
            Icon(Icons.Default.Clear, stringResource(R.string.grade_logo_remove))
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton({ editing = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Icon(Icons.Default.Edit, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(mark.caption.ifBlank { stringResource(R.string.grade_text) }, Modifier.widthIn(max = 120.dp), maxLines = 1)
        }
    }
}

@Composable
internal fun MarkLayout(mark: Signature, enabled: Boolean, change: (Signature) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (pos in Placement.entries) Choice(stringResource(pos.title), mark.placement == pos, enabled) {
            change(mark.copy(placement = pos))
        }
    }
    MarkSlider(R.string.grade_text_size, mark.textSize, enabled) { change(mark.copy(textSize = it)) }
    if (mark.logo != null || mark.autoBrand) MarkSlider(R.string.grade_logo_size, mark.logoSize, enabled) { change(mark.copy(logoSize = it)) }
    if (mark.logo != null || mark.autoBrand) MarkToggle(R.string.grade_tint, mark.tintLogo, enabled) {
        change(mark.copy(tintLogo = it))
    }

}

@Composable
private fun MarkSlider(label: Int, amount: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        EditorSlider(amount.toFloat(), { onChange(it.roundToInt()) }, Modifier.weight(1f).padding(horizontal = 12.dp),
            enabled = enabled, valueRange = 50f..200f, steps = 29)
        Text("$amount%", Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MarkToggle(label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        SoftSwitch(checked, enabled, onChange)
    }
}
