// Adapted for read-only import from OpenCine and OpenInstaCine (Apache-2.0).
// Copyright 2026 Erik Sutton and OpenCine contributors
// Copyright 2026 Erik Sutton and OpenInstaCine contributors
package com.boyce.guangjian.camera

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

internal class LunaAlbum {
    private var bucket = 0
    private var offset = 0
    private var previous: List<String> = emptyList()
    private val listed = mutableSetOf<String>()

    // Media 2 includes videos, media 3 is DNG. Locations 2 and 3 are internal and SD.
    fun next(fetch: (body: ByteArray, optional: Boolean) -> ByteArray?): CameraPage {
        val files = mutableListOf<CameraFile>()
        // Bound work even for video-only cards. Empty pages can still have a successor.
        var requests = 0
        while (bucket < 4 && files.isEmpty() && requests++ < 4) {
            val media = (2 + bucket % 2).toByte()
            val location = (2 + bucket / 2).toByte()
            val start = if (offset == 0) byteArrayOf() else byteArrayOf(16) + LunaProto.varint(offset)
            val query = byteArrayOf(8, media) + start + byteArrayOf(24, PAGE_SIZE.toByte(), 32, location)
            // Some firmware refuses a missing SD or an unsupported DNG list.
            val response = fetch(query, bucket != 0 && offset == 0)
            val page = LunaProto(response ?: byteArrayOf())
            val total = page.number(2)
            val entries = page.all(1)
            lunaCheck(entries.size <= PAGE_SIZE && total in 0..MAX_ITEMS.toLong())
            val paths = entries.map {
                lunaCheck(it.size in 1..256)
                it.decodeToString()
            }
            val end = offset + paths.size
            lunaCheck(end <= MAX_ITEMS && (paths.isEmpty() || paths != previous), "Luna paging stalled")
            lunaCheck(total == 0L || (end <= total && (paths.isNotEmpty() || end.toLong() == total)))
            for (path in paths) {
                if (PHOTO.matches(path) && listed.add(path)) {
                    files.add(CameraFile(path, path.substringAfterLast('/')))
                }
            }
            val moreInBucket = if (total > 0) end < total else paths.size == PAGE_SIZE
            if (moreInBucket) {
                offset = end
                previous = paths
            } else {
                bucket++
                offset = 0
                previous = emptyList()
            }
        }
        return CameraPage(files, bucket < 4)
    }

    fun path(file: CameraFile): String {
        lunaCheck(file.id in listed && file.name == file.id.substringAfterLast('/'), "Unknown Luna photo")
        return file.id
    }

    companion object {
        private const val PAGE_SIZE = 64
        private const val MAX_ITEMS = 50_000
        // Origin-form DCIM paths only. No authority, escapes, dot segments or request delimiters.
        private val PHOTO = Regex(
            """/(?:storage_(?:internal|sd|external)/)?DCIM/(?:[A-Za-z0-9_-]+/){0,4}[A-Za-z0-9_-]+\.(?i:jpe?g|dng)"""
        )
    }
}

internal class LunaThumbnail(data: ByteArray) {
    val width: Int
    val height: Int
    val nv21: ByteArray

    init {
        val header = ByteBuffer.wrap(data).order(LITTLE_ENDIAN)
        lunaCheck(data.size >= 40 && header.int == 1 && header.int == data.size)
        width = header.getInt(16)
        height = header.getInt(20)
        lunaCheck(width in 2..4096 && height in 2..4096 && width % 2 == 0 && height % 2 == 0)
        val pixels = width * height
        lunaCheck(pixels <= 2_621_440 && data.size == 40 + pixels * 3 / 2)
        nv21 = data.copyOfRange(40, data.size)
        // Camera NV12 is UV, Android YuvImage expects VU.
        for (i in pixels until nv21.size step 2) {
            val u = nv21[i]
            nv21[i] = nv21[i + 1]
            nv21[i + 1] = u
        }
    }
}
