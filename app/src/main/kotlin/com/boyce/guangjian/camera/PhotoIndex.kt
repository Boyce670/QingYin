package com.boyce.guangjian.camera

import androidx.compose.runtime.*
import java.util.Locale

internal enum class OriginalFormat { JPG, RAW }

internal class CameraPhoto(first: CameraFile) {
    val key = first.id
    var jpeg by mutableStateOf(first.takeUnless { it.isRaw })
        private set
    var raw by mutableStateOf(first.takeIf { it.isRaw })
        private set
    val preview get() = jpeg ?: checkNotNull(raw)
    fun file(format: OriginalFormat) = if (format == OriginalFormat.RAW) raw else jpeg
    fun pair(file: CameraFile) {
        if (file.isRaw) raw = file else jpeg = file
    }
}

// RAW lists may arrive several pages later. Keep the same item, preview position
// and selection when its companion arrives. Never collapse two files of the same type.
internal class PhotoIndex {
    private val known = hashSetOf<String>()
    private val pending = mutableMapOf<Pair<String, String>, ArrayDeque<CameraPhoto>>()
    val photos = mutableStateListOf<CameraPhoto>()

    fun add(files: List<CameraFile>) {
        val added = mutableListOf<CameraPhoto>()
        for (file in files) {
            if (!file.isPhoto || !known.add(file.id)) continue
            val key = file.folder to file.name.substringBeforeLast('.').lowercase(Locale.ROOT)
            val waiting = pending.getOrPut(key) { ArrayDeque() }
            val match = waiting.firstOrNull()
            if (match != null && match.preview.isRaw != file.isRaw) {
                waiting.removeFirst().pair(file)
                if (waiting.isEmpty()) pending.remove(key)
            } else {
                val photo = CameraPhoto(file)
                waiting.addLast(photo)
                added.add(photo)
            }
        }
        photos.addAll(added)
    }
}

internal class ImportPlan(photos: Collection<CameraPhoto>, val preferred: OriginalFormat) {
    val all = photos.map { it to (it.file(preferred) ?: it.preview) }
    private val split = all.partition { it.second.isRaw == (preferred == OriginalFormat.RAW) }
    val exact get() = split.first
    val alternate get() = split.second
    val fallback get() = if (preferred == OriginalFormat.JPG) OriginalFormat.RAW else OriginalFormat.JPG
}
