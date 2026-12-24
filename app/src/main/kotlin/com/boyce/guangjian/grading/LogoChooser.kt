package com.boyce.guangjian.grading

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.boyce.guangjian.BrandColors
import com.boyce.guangjian.R
import kotlinx.coroutines.*

internal data class Brand(val id: String, val name: String, val zh: String = name, val monochrome: Boolean = false) {
    fun decode(assets: AssetManager, thumbnail: Boolean): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = if (thumbnail && id != "vivo" && id != "xiaomi") 4 else 1
        }
        return assets.open("brands/png/$id.png").use { checkNotNull(BitmapFactory.decodeStream(it, null, opts)) }
            .apply { density = Bitmap.DENSITY_NONE }
    }
}

internal val cameras = listOf(
    Brand("canon", "Canon", "佳能"), Brand("sony", "Sony", "索尼", true),
    Brand("nikon", "Nikon", "尼康", true), Brand("fujifilm", "Fujifilm", "富士"),
    Brand("panasonic", "LUMIX", "松下", true), Brand("olympus", "Olympus", "奥林巴斯"),
    Brand("leica", "Leica", "徕卡"), Brand("ricoh", "Ricoh", "理光"),
    Brand("hasselblad", "Hasselblad", "哈苏", true), Brand("dji", "DJI", "大疆", true),
    Brand("insta360", "Insta360", monochrome = true)
)
internal val phones = listOf(
    Brand("apple", "Apple", monochrome = true), Brand("huawei", "Huawei", "华为"),
    Brand("samsung", "Samsung", "三星"), Brand("xiaomi", "Xiaomi", "小米"),
    Brand("oppo", "OPPO"), Brand("vivo", "vivo"), Brand("honor", "HONOR", "荣耀", true),
    Brand("oneplus", "OnePlus", "一加"), Brand("iqoo", "iQOO", monochrome = true), Brand("meizu", "Meizu", "魅族")
)

@Composable
internal fun BrandThumbnail(brand: Brand, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val dark = BrandColors.surface.luminance() < 0.5f
    key(brand.id, dark) {
        val preview by produceState<Bitmap?>(null, assets) {
            value = withContext(Dispatchers.IO) {
                try {
                    brand.decode(assets, thumbnail = true)
                } catch (_: java.io.IOException) {
                    null
                }
            }
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            preview?.let { bitmap ->
                val filter = remember(brand, dark) {
                    val tint = when {
                        brand.monochrome && dark -> 0xfff3f4f4.toInt()
                        brand.id == "apple" -> 0xff55585b.toInt()
                        else -> null
                    }
                    brand.logoFilter(dark, tint)?.asComposeColorFilter()
                }
                Image(bitmap.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.matchParentSize(), colorFilter = filter)
            }
        }
    }
}

@Composable
private fun LogoSource(icon: ImageVector, title: Int, hint: Int, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BrandColors.tile)
        .clickable(role = Role.Button, onClick = action).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = BrandColors.accent)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint), color = BrandColors.muted, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.Default.ChevronRight, null)
    }
}

@Composable
internal fun LogoChooser(
    close: () -> Unit,
    custom: () -> Unit,
    activeId: String?,
    selected: (Bitmap, Brand) -> Unit
) {
    val context = LocalContext.current
    val chinese = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "zh"
    var templates by rememberSaveable { mutableStateOf(false) }
    var phone by rememberSaveable(activeId) { mutableStateOf(phones.any { it.id == activeId }) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun back() { if (templates) templates = false else close() }
    fun choose(brand: Brand) {
        if (loading) return
        loading = true
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { brand.decode(context.assets, thumbnail = false) }
                selected(bitmap, brand)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context, R.string.grade_loadfail, Toast.LENGTH_SHORT).show() }
            catch (_: OutOfMemoryError) { Toast.makeText(context, R.string.grade_memory, Toast.LENGTH_SHORT).show() }
            finally { loading = false }
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth(),
            color = BrandColors.surface, contentColor = BrandColors.text, shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (templates) IconButton(::back) { Icon(Icons.Default.ChevronLeft, stringResource(R.string.grade_logo)) }
                    Text(stringResource(if (templates) R.string.brand_templates else R.string.grade_logo),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(close) { Icon(Icons.Default.Close, stringResource(R.string.grade_close)) }
                }
                if (!templates) {
                    LogoSource(Icons.Default.GridView, R.string.brand_templates, R.string.brand_template_hint) { templates = true }
                    LogoSource(Icons.Default.AddPhotoAlternate, R.string.brand_custom, R.string.brand_custom_hint, custom)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (isPhone in listOf(false, true)) {
                            FilterChip(selected = phone == isPhone, onClick = { phone = isPhone },
                                label = { Text(stringResource(if (isPhone) R.string.brand_phone else R.string.brand_camera)) })
                        }
                        if (loading) CircularProgressIndicator(Modifier.size(22.dp).align(Alignment.CenterVertically))
                    }
                    key(phone) {
                        LazyVerticalGrid(GridCells.Fixed(3), Modifier.heightIn(max = 448.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(if (phone) phones else cameras, key = { it.id }) { brand ->
                                val active = brand.id == activeId
                                val shape = RoundedCornerShape(12.dp)
                                val outline = if (active) Modifier.border(1.dp, BrandColors.accent, shape) else Modifier
                                Column(Modifier.clip(shape).then(outline)
                                    .semantics { this.selected = active }
                                    .clickable(enabled = !loading, role = Role.Button) { choose(brand) },
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    BrandThumbnail(brand, Modifier.fillMaxWidth().height(64.dp).padding(10.dp))
                                    Text(if (chinese) brand.zh else brand.name, Modifier.padding(vertical = 5.dp),
                                        color = if (active) BrandColors.accent else BrandColors.text,
                                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
