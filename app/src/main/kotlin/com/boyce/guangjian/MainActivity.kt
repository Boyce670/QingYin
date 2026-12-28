package com.boyce.guangjian

import android.animation.ValueAnimator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.SystemBarStyle
import com.boyce.guangjian.grading.PhotoEditor
import com.boyce.guangjian.grading.BatchPhoto
import com.boyce.guangjian.grading.BatchPhotoEditor
import com.boyce.guangjian.grading.PhotoHome
import com.boyce.guangjian.grading.StackStudio
import com.boyce.guangjian.grading.LocalAlbum
import com.boyce.guangjian.camera.CameraImport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        val transparent = android.graphics.Color.TRANSPARENT
        val initialBars = SystemBarStyle.auto(transparent, transparent) { prefs.getBoolean("dark", true) }
        enableEdgeToEdge(statusBarStyle = initialBars, navigationBarStyle = initialBars)
        val animateLaunch = savedInstanceState == null && ValueAnimator.areAnimatorsEnabled()
        // Android 12+ normally fades its starting window on top of our first frames.
        val splashGone = if (Build.VERSION.SDK_INT >= 31 && animateLaunch) {
            CompletableDeferred<Unit>().also { ready ->
                splashScreen.setOnExitAnimationListener { view ->
                    view.remove()
                    ready.complete(Unit)
                }
            }
        } else null
        setContent {
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
            // Keep the system starting window in sync with the last selected theme.
            LaunchedEffect(dark) {
                if (Build.VERSION.SDK_INT >= 31) {
                    splashScreen.setSplashScreenTheme(if (dark) R.style.AppTheme else R.style.LightLaunch)
                }
            }
            // Owned by the activity, not the home route: returning from an album is not a launch.
            val arrival = remember { Animatable(if (animateLaunch) 0f else 1f) }
            LaunchedEffect(arrival) {
                if (!animateLaunch) return@LaunchedEffect
                withFrameNanos { }
                // Some warm launches have no splash window and never deliver a callback.
                if (splashGone != null) withTimeoutOrNull(350) { splashGone.await() }
                arrival.animateTo(1f, tween(durationMillis = 750, easing = LinearEasing))
            }
            MaterialTheme(colorScheme = if (dark) nightPalette else dayPalette, shapes = brandShapes) {
                SystemBarIcons(window)
                var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
                // Keep the potentially large URI list outside saved instance state and independent
                // from the camera session: losing camera Wi-Fi must not close a local edit.
                var batch by remember { mutableStateOf<List<BatchPhoto>?>(null) }
                var camera by rememberSaveable { mutableStateOf(false) }
                var stacking by rememberSaveable { mutableStateOf(false) }
                var local by rememberSaveable { mutableStateOf(false) }
                val album = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo = it }
                val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { photo = it }
                Surface(color = BrandColors.background) {
                    val systemPhotos = { album.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    val openFiles = { files.launch(arrayOf("image/*", "application/octet-stream")) }
                    if (stacking) StackStudio { stacking = false }
                    else if (camera) CameraImport(edit = { batch = it }) { camera = false }
                    else if (local) LocalAlbum(
                        editing = photo != null, select = { photo = it }, back = { local = false },
                        systemPhotos = systemPhotos, openFiles = openFiles
                    ) else PhotoHome(
                        arrival = arrival.asState(),
                        dark = dark,
                        toggleTheme = {
                            dark = !dark
                            prefs.edit().putBoolean("dark", dark).apply()
                        },
                        choosePhoto = { local = true },
                        composePhotos = { stacking = true },
                        importCamera = { camera = true }
                    )
                }
                photo?.let { PhotoEditor(it) { photo = null } }
                batch?.let { BatchPhotoEditor(it) { batch = null } }
            }
        }
    }
}
