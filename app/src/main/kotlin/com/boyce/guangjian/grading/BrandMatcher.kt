package com.boyce.guangjian.grading

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory

// ZIP v2 contains the original PNG, not a pointer into the asset library.
// Recover a template only on a pixel match, never from the aspect ratio alone.
internal class BrandMatcher(private val assets: AssetManager) {
    private val bySize by lazy {
        (cameras + phones).groupBy { brand ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            assets.open("brands/png/${brand.id}.png").use { BitmapFactory.decodeStream(it, null, options) }
            options.outWidth to options.outHeight
        }
    }
    fun match(bitmap: Bitmap): Brand? = bySize[bitmap.width to bitmap.height]?.firstOrNull {
        val reference = it.decode(assets, thumbnail = false)
        try { reference.sameAs(bitmap) } finally { reference.recycle() }
    }
}
