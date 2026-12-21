package com.boyce.guangjian.grading;

import android.graphics.*;

// Adapted from go-farther-and-farther/photo_watermark, WatermarkRenderer.java.
// Copyright (c) 2026, MIT. See assets/photo_watermark-LICENSE.txt.
// The camera card and its captions are composed separately by PhotoFrame.kt.
final class BlurBackdrop {
    static void drawBlurredBackground(Canvas canvas, Bitmap source, Paint photoPaint,
                                       RectF photoBox, float corner, int shortSide, Integer solid) {
        float ratio = Math.min(1f, 384f / Math.max(canvas.getWidth(), canvas.getHeight()));
        int w = Math.max(1, Math.round(ratio * canvas.getWidth()));
        int h = Math.max(1, Math.round(ratio * canvas.getHeight()));
        Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas thumb = new Canvas(small);
            if (solid != null) {
                thumb.drawColor(solid);
            } else {
                drawBlur(thumb, small, source, photoPaint, w, h);
            }
            // 投影也在缩略图上画，导出大图时无需再分配原图尺寸的阴影遮罩。
            float scaleX = (float) w / canvas.getWidth();
            float scaleY = (float) h / canvas.getHeight();
            RectF shadowBox = new RectF(photoBox.left * scaleX, photoBox.top * scaleY,
                    photoBox.right * scaleX, photoBox.bottom * scaleY);
            shadowBox.inset(.5f, .5f);
            if (!shadowBox.isEmpty()) {
                Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
                float edge = shortSide * Math.min(scaleX, scaleY);
                shadow.setColor(Color.BLACK);
                shadow.setShadowLayer(Math.max(.5f, edge * .019f), 0, edge * .009f, 0x68000000);
                thumb.drawRoundRect(shadowBox, corner * scaleX, corner * scaleY, shadow);
            }
            canvas.drawBitmap(small, null, new RectF(0, 0, canvas.getWidth(), canvas.getHeight()), photoPaint);
            if (solid == null && photoBox.bottom < canvas.getHeight()) {
                Paint shade = new Paint();
                shade.setShader(new LinearGradient(0, photoBox.bottom, 0, canvas.getHeight(),
                        Color.TRANSPARENT, 0x64000000, Shader.TileMode.CLAMP));
                canvas.drawRect(0, photoBox.bottom, canvas.getWidth(), canvas.getHeight(), shade);
            }
        } finally {
            small.recycle();
        }
    }

    private static void drawBlur(Canvas thumb, Bitmap small, Bitmap source, Paint photoPaint, int w, int h) {
        thumb.drawColor(Color.WHITE);
        float scale = Math.max((float) w / source.getWidth(), (float) h / source.getHeight());
        float dw = source.getWidth() * scale;
        float dh = source.getHeight() * scale;
        thumb.drawBitmap(source, null, new RectF((w - dw) / 2, (h - dh) / 2,
                (w + dw) / 2, (h + dh) / 2), photoPaint);
        int[] pixels = new int[w * h];
        int[] scratch = new int[pixels.length];
        small.getPixels(pixels, 0, w, 0, 0, w, h);
        int radius = Math.max(1, Math.round(Math.min(w, h) * .019f));
        for (int pass = 0; pass < 2; pass++) {
            blurLines(pixels, scratch, w, h, 1, w, radius);
            blurLines(scratch, pixels, h, w, w, 1, radius);
        }
        small.setPixels(pixels, 0, w, 0, 0, w, h);
        thumb.drawColor(0x1a000000);
    }

    // 滑动窗口在缩略图上做两次可分离模糊，缓冲区大小不随原图分辨率增加。
    private static void blurLines(int[] src, int[] dst, int length, int lines,
                                  int step, int pitch, int radius) {
        int count = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int start = line * pitch;
            int red = 0, green = 0, blue = 0;
            for (int offset = -radius; offset <= radius; offset++) {
                int color = src[start + clamp(offset, length) * step];
                red += Color.red(color);
                green += Color.green(color);
                blue += Color.blue(color);
            }
            for (int x = 0; x < length; x++) {
                dst[start + x * step] = Color.rgb(red / count, green / count, blue / count);
                int remove = src[start + clamp(x - radius, length) * step];
                int add = src[start + clamp(x + radius + 1, length) * step];
                red += Color.red(add) - Color.red(remove);
                green += Color.green(add) - Color.green(remove);
                blue += Color.blue(add) - Color.blue(remove);
            }
        }
    }

    private static int clamp(int position, int length) {
        return Math.max(0, Math.min(length - 1, position));
    }

}
