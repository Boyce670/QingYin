package com.boyce.guangjian.camera

import com.boyce.guangjian.R
import com.boyce.guangjian.grading.rawMimeTypes
import java.io.Closeable
import java.io.OutputStream
import java.util.Locale

internal enum class CameraBrand(val label: String, val logo: String, val subtitle: Int, val guide: Int) {
    NIKON("Nikon", "nikon", R.string.cam_nikon, R.string.cam_nikon_setup),
    INSTA360("Insta360", "insta360", R.string.cam_luna, R.string.cam_luna_setup),
    PANASONIC("Panasonic", "panasonic", R.string.cam_panasonic, R.string.cam_panasonic_setup),
    SONY("Sony", "sony", R.string.cam_sony, R.string.cam_sony_setup),
    FUJIFILM("Fujifilm", "fujifilm", R.string.cam_fuji, R.string.cam_fuji_setup);

    val bluetooth get() = this == INSTA360
}

internal data class CameraFile(
    val id: String, // unique within this connection
    val name: String, // basename, including original extension
    val bytes: Long = 0L, // 0 if unknown
    val folder: String = id.substringBeforeLast('/', ""),
    val cameraJpeg: Boolean = false, // camera-generated, not the original RAW/JPEG
) {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val isRaw = extension in rawMimeTypes
    val isPhoto = isRaw || extension == "jpg" || extension == "jpeg"
}

internal data class CameraPage(val files: List<CameraFile>, val hasMore: Boolean)

// One instance per Wi-Fi connection. Invocations are serialized on IO, except close()
// which must be safe during a blocking read and should abort sockets immediately.
internal interface CameraSource : Closeable {
    val isClosed: Boolean
    suspend fun connect()
    suspend fun nextPage(): CameraPage
    suspend fun preview(file: CameraFile, large: Boolean): ByteArray?
    suspend fun download(file: CameraFile, output: OutputStream, progress: (Long) -> Unit)
}
