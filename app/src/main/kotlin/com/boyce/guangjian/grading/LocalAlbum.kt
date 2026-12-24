package com.boyce.guangjian.grading

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Access { NONE, SELECTED, FULL }

internal fun albumPermissions(sdk: Int): Array<String> = buildList {
    add(if (sdk >= 33) READ_MEDIA_IMAGES else READ_EXTERNAL_STORAGE)
    if (sdk >= 34) add(READ_MEDIA_VISUAL_USER_SELECTED)
    add(ACCESS_MEDIA_LOCATION)
}.toTypedArray()

private fun Context.albumAccess(): Access {
    fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
    return when {
        granted(if (Build.VERSION.SDK_INT >= 33) READ_MEDIA_IMAGES else READ_EXTERNAL_STORAGE) -> Access.FULL
        Build.VERSION.SDK_INT >= 34 && granted(READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SELECTED
        else -> Access.NONE
    }
}

@Composable
private fun PhotoSourceMenu(systemPhotos: () -> Unit, openFiles: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilledIconButton(
            onClick = { expanded = true }, shape = MaterialTheme.shapes.medium,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = BrandColors.accent
            )
        ) { Icon(Icons.Default.MoreHoriz, stringResource(R.string.album_more)) }
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.album_system)) },
                leadingIcon = { Icon(Icons.Default.Collections, null, tint = BrandColors.mint) },
                onClick = { expanded = false; systemPhotos() }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.album_file)) },
                leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = BrandColors.lilac) },
                onClick = { expanded = false; openFiles() }
            )
        }
    }
}

@Composable
internal fun LocalAlbum(
    editing: Boolean, select: (Uri) -> Unit, back: () -> Unit,
    systemPhotos: () -> Unit, openFiles: () -> Unit
) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(context.albumAccess()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var index by remember { mutableStateOf<AlbumIndex?>(null) }
    var failed by remember { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    fun refresh() {
        val current = context.albumAccess()
        // Never retain a previous list when returning from a change to selected access.
        if (current != Access.FULL || access != current) index = null
        access = current
        revision++
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        denied = access == Access.NONE
    }
    fun request() = permission.launch(albumPermissions(Build.VERSION.SDK_INT))
    fun openSettings() {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)))
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    BackHandler(enabled = !editing, onBack = back)
    LaunchedEffect(revision, editing) {
        if (editing || access == Access.NONE) return@LaunchedEffect
        failed = false
        try {
            val photos = context.albumPhotos()
            val loaded = withContext(Dispatchers.Default) { AlbumIndex(photos) }
            if (folder !in loaded.folders) folder = null
            index = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            index = null
            failed = true
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.album_back)) }
            Text(
                stringResource(R.string.album_title), Modifier.weight(1f).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold
            )
            if (access != Access.NONE) {
                FilledIconButton(
                    onClick = ::refresh, shape = MaterialTheme.shapes.medium,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.surfaceContainer, contentColor = BrandColors.accent
                    )
                ) { Icon(Icons.Default.Refresh, stringResource(R.string.album_refresh)) }
            }
            PhotoSourceMenu(systemPhotos, openFiles)
        }
        if (access == Access.SELECTED) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                    .background(colors.primaryContainer, MaterialTheme.shapes.medium)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.album_partial), Modifier.weight(1f),
                    color = colors.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                TextButton(::request) { Text(stringResource(R.string.album_manage)) }
            }
        }
        val current = index
        when {
            access == Access.NONE -> {
                AlbumPrompt(
                    title = stringResource(if (denied) R.string.album_denied_title else R.string.album_access),
                    message = stringResource(if (denied) R.string.album_denied else R.string.album_info),
                    action = stringResource(if (denied) R.string.album_use_system else R.string.album_grant),
                    onAction = if (denied) systemPhotos else ::request,
                    secondary = stringResource(if (denied) R.string.album_retry else R.string.album_use_system),
                    onSecondary = if (denied) ::request else systemPhotos,
                    settings = if (denied) ::openSettings else null
                )
            }
            failed || current?.photos?.isEmpty() == true -> {
                AlbumPrompt(
                    title = stringResource(if (failed) R.string.album_error else R.string.album_empty),
                    action = stringResource(R.string.album_refresh), onAction = ::refresh,
                    secondary = stringResource(R.string.album_use_system), onSecondary = systemPhotos, failed = failed
                )
            }
            current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> {
                val entries = current.folders[folder] ?: current.photos
                LazyRow(
                    Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FolderChip(stringResource(R.string.album_all), current.photos.size, folder == null) {
                            folder = null
                        }
                    }
                    items(current.folderIds, key = { it }) { id ->
                        val list = current.folders.getValue(id)
                        val name = list.first().folderName.ifBlank { stringResource(R.string.album_other) }
                        FolderChip(name, list.size, folder == id) { folder = id }
                    }
                }
                key(folder) {
                    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(entries, key = { it.uri }) { photo -> AlbumTile(photo, revision, select) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumPrompt(
    title: String, action: String, onAction: () -> Unit,
    secondary: String, onSecondary: () -> Unit,
    message: String? = null, failed: Boolean = false, settings: (() -> Unit)? = null
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        val tint = if (failed) BrandColors.peach else BrandColors.accent
        Box(
            Modifier.size(76.dp).background(tint.copy(alpha = .12f), MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center
        ) {
            Icon(if (failed) Icons.Default.BrokenImage else Icons.Default.PhotoLibrary,
                null, Modifier.size(36.dp), tint = tint)
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold)
        if (message != null) {
            Spacer(Modifier.height(12.dp))
            Text(message, Modifier.widthIn(max = 348.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium, color = BrandColors.muted)
        }
        Spacer(Modifier.height(28.dp))
        Column(
            Modifier.widthIn(max = 348.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onAction, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
                Text(action, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
            FilledTonalButton(onSecondary, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.large) {
                Text(secondary, textAlign = TextAlign.Center)
            }
            if (settings != null) TextButton(settings) { Text(stringResource(R.string.album_settings)) }
        }
    }
}

@Composable
private fun FolderChip(name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, shape = MaterialTheme.shapes.small, border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            labelColor = BrandColors.muted,
            selectedContainerColor = BrandColors.accent,
            selectedLabelColor = BrandColors.onAccent
        ),
        label = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(count.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    )
}

private class AlbumIndex(val photos: List<AlbumPhoto>) {
    val folders = photos.groupBy { it.folderId }
    val folderIds = folders.keys.toList()
}

@Composable
private fun AlbumTile(photo: AlbumPhoto, revision: Int, select: (Uri) -> Unit) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { 160.dp.roundToPx().coerceIn(128, 512) }
    Box(
        Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button) { select(photo.uri) },
        contentAlignment = Alignment.Center
    ) {
        key(photo.uri, revision, pixels) {
            var missing by remember { mutableStateOf(false) }
            val thumbnail by produceState<android.graphics.Bitmap?>(null) {
                value = try {
                    context.albumThumbnail(photo.uri, pixels, photo.name)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                missing = value == null
            }
            thumbnail?.let {
                Image(it.asImageBitmap(), photo.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            if (missing) Icon(Icons.Default.BrokenImage, stringResource(R.string.album_missing), tint = BrandColors.muted)
        }
    }
}
