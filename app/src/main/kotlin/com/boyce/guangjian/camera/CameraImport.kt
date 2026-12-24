package com.boyce.guangjian.camera

import android.Manifest.permission.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import com.boyce.guangjian.grading.BatchPhoto
import com.boyce.guangjian.grading.BrandThumbnail
import com.boyce.guangjian.grading.cameras
import com.boyce.guangjian.camera.lunapair.LunaDevice
import com.boyce.guangjian.camera.lunapair.findLunas
import com.boyce.guangjian.camera.lunapair.pairLuna
import kotlinx.coroutines.*
import java.util.UUID

@Composable
internal fun CameraImport(edit: (List<BatchPhoto>) -> Unit, back: () -> Unit) {
    var brand by rememberSaveable { mutableStateOf<CameraBrand?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val active = brand
        if (active == null) {
            BackHandler(onBack = back)
            CameraBar(stringResource(R.string.cam_import), back)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.cam_brand), style = MaterialTheme.typography.titleLarge)
                for (option in CameraBrand.entries) {
                    CameraRow(option.label, stringResource(option.subtitle), mint = option.ordinal % 2 == 1,
                        leading = { CameraLogo(option.logo) }) { brand = option }
                }
                Hint(R.string.cam_privacy)
            }
        } else key(active) { CameraConnect(active, edit) { brand = null } }
    }
}

@Composable
internal fun CameraBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cam_back)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
private fun Hint(id: Int) {
    Text(stringResource(id), color = BrandColors.muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CameraLogo(id: String) {
    val brand = remember(id) { cameras.first { it.id == id } }
    // The combined 影石 / Insta360 wordmark needs more horizontal space than Nikon.
    BrandThumbnail(brand, Modifier.size(90.dp, 50.dp)
        .padding(horizontal = if (id == "nikon" || id == "sony") 14.dp else 7.dp))
}

@Composable
private fun CameraRow(
    title: String, detail: String, mint: Boolean = false, leading: @Composable () -> Unit, click: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = click, shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = MaterialTheme.shapes.medium,
                color = if (mint) colors.secondaryContainer else colors.primaryContainer,
                content = leading)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, color = BrandColors.muted, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.ChevronRight, null, tint = BrandColors.muted)
        }
    }
}

internal fun searchPermissions(brand: CameraBrand, sdk: Int) = buildList {
    if (!brand.bluetooth || sdk < 31) {
        add(ACCESS_COARSE_LOCATION)
        add(ACCESS_FINE_LOCATION)
    } else {
        add(BLUETOOTH_SCAN)
        add(BLUETOOTH_CONNECT)
    }
    if (sdk >= 33) add(NEARBY_WIFI_DEVICES)
}.toTypedArray()

private class CameraSession(val context: Context, val scope: CoroutineScope, val brand: CameraBrand) {
    var busy by mutableIntStateOf(0)
    var error by mutableIntStateOf(0)
    var hotspots by mutableStateOf(emptyList<CameraHotspot>())
    var devices by mutableStateOf(emptyList<LunaDevice>())
    var album by mutableStateOf<CameraAlbum?>(null)
    private var job: Job? = null
    private var wifi: CameraWifi? = null
    private var source: CameraSource? = null

    fun disconnect(reason: Int = 0) {
        job?.cancel()
        source?.close()
        source = null
        wifi?.close()
        wifi = null
        album = null
        busy = 0
        error = reason
    }

    fun scan() {
        disconnect()
        hotspots = emptyList()
        devices = emptyList()
        busy = R.string.cam_searching
        job = scope.launch {
            try {
                if (!brand.bluetooth) hotspots = context.scanHotspots(brand)
                else devices = findLunas(context)
                if (hotspots.isEmpty() && devices.isEmpty()) error = R.string.cam_none
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = R.string.cam_scan_failed }
            finally { if (isActive) busy = 0 }
        }
    }

    fun connect(hotspot: CameraHotspot? = null, password: String = "", luna: LunaDevice? = null) {
        disconnect()
        job = scope.launch {
            try {
                val id = if (brand == CameraBrand.INSTA360) context.lunaIdentity() else null
                busy = R.string.cam_approve
                val join = if (luna == null) null else pairLuna(context, luna, checkNotNull(id).toString().uppercase())
                busy = R.string.cam_connecting
                val lease = CameraWifi(context) {
                    // Only this attempt can end its own session.
                    launch { disconnect(R.string.cam_lost) }
                }
                wifi = lease
                val target = join?.let { CameraHotspot(it.ssid, Security.WPA2) } ?: hotspot
                val network = lease.join(target, join?.password ?: password)
                val remote = when (brand) {
                    CameraBrand.NIKON -> NikonSource(network)
                    CameraBrand.PANASONIC -> PanasonicSource(network)
                    CameraBrand.SONY -> SonySource(network)
                    CameraBrand.FUJIFILM -> FujiSource(network)
                    CameraBrand.INSTA360 -> InstaSource(network, checkNotNull(id), join?.serial)
                }
                source = remote
                withContext(Dispatchers.IO) { remote.connect() }
                busy = 0
                album = CameraAlbum(remote)
                // Keep the callback scope alive for network loss until the user exits.
                awaitCancellation()
            } catch (cancel: CancellationException) {
                if (!isActive) throw cancel
                disconnect(R.string.cam_connect_failed)
            } catch (_: Exception) {
                if (isActive) disconnect(if (busy == R.string.cam_approve) R.string.cam_pair_failed else R.string.cam_connect_failed)
            }
        }
    }
}

private fun Context.lunaIdentity(): UUID {
    val settings = getSharedPreferences("camera_identity", Context.MODE_PRIVATE)
    return settings.getString("luna", null)?.let(UUID::fromString) ?: UUID.randomUUID().also {
        settings.edit().putString("luna", it.toString()).apply()
    }
}

@Composable
private fun CameraConnect(brand: CameraBrand, edit: (List<BatchPhoto>) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { CameraSession(context.applicationContext, scope, brand) }
    DisposableEffect(session) { onDispose { session.disconnect() } }
    val album = session.album
    if (album != null) {
        key(album) { CameraGallery(album, edit) { session.disconnect() } }
        return
    }
    val wifiOnly = !brand.bluetooth
    val permissions = remember { searchPermissions(brand, Build.VERSION.SDK_INT) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (permissions.all { name -> it[name] == true }) session.scan()
        else session.error = R.string.cam_denied
    }
    var protected by remember { mutableStateOf<CameraHotspot?>(null) }
    val goBack = { if (session.busy != 0) session.disconnect() else back() }
    BackHandler(onBack = goBack)
    CameraBar(brand.label, goBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.cam_connect), style = MaterialTheme.typography.titleLarge)
        Hint(brand.guide)
        if (session.busy != 0) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(session.busy), color = BrandColors.accent)
            TextButton({ session.disconnect() }) { Text(stringResource(android.R.string.cancel)) }
        } else {
            if (session.error != 0) Text(stringResource(session.error), color = BrandColors.peach,
                style = MaterialTheme.typography.bodyMedium)
            for (device in session.devices) {
                CameraRow(device.name, stringResource(R.string.cam_pair), mint = true,
                    leading = { Icon(Icons.Default.Bluetooth, null, Modifier.padding(13.dp).size(24.dp)) }) {
                    session.connect(luna = device)
                }
            }
            for (ap in session.hotspots) {
                CameraRow(ap.name, stringResource(R.string.cam_wifi),
                    leading = { Icon(Icons.Default.Wifi, null, Modifier.padding(13.dp).size(24.dp)) }) {
                    if (ap.security == Security.OPEN) session.connect(ap) else protected = ap
                }
            }
            Button({ request.launch(permissions) }, Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shape = MaterialTheme.shapes.large) {
                Icon(Icons.Default.Search, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cam_scan))
            }
            Hint(if (wifiOnly) R.string.cam_location else if (Build.VERSION.SDK_INT < 31) R.string.cam_legacy else R.string.cam_nearby)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Hint(if (wifiOnly) R.string.cam_manual else R.string.cam_manual_luna)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton({
                    try { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                    catch (_: android.content.ActivityNotFoundException) { session.error = R.string.cam_connect_failed }
                }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.cam_settings))
                }
                FilledTonalButton({ session.connect() }, Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.cam_current))
                }
            }
        }
    }
    protected?.let { ap ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { protected = null }, title = { Text(ap.name) },
            text = {
                OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.cam_password)) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }, confirmButton = {
                TextButton({ protected = null; session.connect(ap, pass) }, enabled = pass.length in 8..63) {
                    Text(stringResource(R.string.cam_connect))
                }
            }, dismissButton = {
                TextButton({ protected = null }) { Text(stringResource(android.R.string.cancel)) }
            })
    }
}
