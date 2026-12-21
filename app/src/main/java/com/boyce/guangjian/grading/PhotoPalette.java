package com.boyce.guangjian.grading;

// Adapted from photo_watermark's PhotoPalette and WatermarkRenderer.
// Copyright (c) 2026, MIT. See assets/photo_watermark-LICENSE.txt.
import android.graphics.*;

import java.util.Arrays;

/** 把照片样本按亮度分成五组，再按颜色距离微调色块。 */
final class PhotoPalette {
    static final int COUNT = 5;
    private PhotoPalette() {}

    static int[] extract(int[] samples) {
        int[] colors = new int[COUNT];
        if (samples.length == 0) return colors;
        Integer[] sorted = new Integer[samples.length];
        for (int i = 0; i < samples.length; i++) sorted[i] = samples[i];
        Arrays.sort(sorted, java.util.Comparator.comparingInt(PhotoPalette::luminance));
        for (int i = 0; i < COUNT; i++) colors[i] = sorted[(2 * i + 1) * sorted.length / (COUNT * 2)];
        for (int step = 0; step < 5; step++) {
            int[] red = new int[COUNT], green = new int[COUNT], blue = new int[COUNT], totals = new int[COUNT];
            for (int pixel : samples) {
                int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
                int best = 0, nearest = Integer.MAX_VALUE;
                for (int i = 0; i < COUNT; i++) {
                    int dr = r - (colors[i] >> 16 & 255);
                    int dg = g - (colors[i] >> 8 & 255);
                    int db = b - (colors[i] & 255);
                    int distance = dr * dr + dg * dg + db * db;
                    if (distance < nearest) {
                        nearest = distance;
                        best = i;
                    }
                }
                red[best] += r;
                green[best] += g;
                blue[best] += b;
                totals[best]++;
            }
            for (int i = 0; i < COUNT; i++) {
                int count = totals[i];
                if (count != 0) colors[i] = 0xff000000 | red[i] / count << 16 | green[i] / count << 8 | blue[i] / count;
            }
        }
        for (int i = 1; i < COUNT; i++) {
            for (int k = i; k > 0 && luminance(colors[k]) < luminance(colors[k - 1]); k--) {
                int temp = colors[k];
                colors[k] = colors[k - 1];
                colors[k - 1] = temp;
            }
        }
        return colors;
    }

    private static int luminance(int color) {
        return 213 * (color >> 16 & 255) + 715 * (color >> 8 & 255) + 72 * (color & 255);
    }
    // 只取已经调色的照片内部，白底、文字和色点不参与采样。
    static int[] samplePalette(Bitmap bitmap, int side, int w, int h) {
        int[] samples = new int[18 * 18];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = bitmap.getPixel(side + (int) ((i % 18 * 2L + 1) * w / 36), side + (int) ((i / 18 * 2L + 1) * h / 36));
        }
        return PhotoPalette.extract(samples);
    }

    static void drawPalette(Canvas canvas, Bitmap result, int side, int w, int h, int bottom) {
        int[] colors = samplePalette(result, side, w, h);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float radius = Math.min(bottom * .17f, Math.min(w, h) * .025f);
        float start = side + w - Math.min(w, h) * .04f - radius * (1 + 2.55f * (colors.length - 1));
        for (int i = 0; i < colors.length; i++) {
            paint.setColor(colors[i]);
            canvas.drawCircle(start + i * radius * 2.55f, side + h + bottom * .5f, radius, paint);
        }
    }

    static void drawMatLine(Canvas canvas, RectF photo, int side, int bottom, int unit, boolean dark) {
        float gap = Math.min(unit * .014f, Math.min(side * .5f, bottom * .10f));
        if (gap < 1) return;
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(dark ? 0xff716e67 : 0xffbbb6ab);
        rule.setStyle(Paint.Style.STROKE);
        rule.setStrokeWidth(Math.max(1, unit * .0012f));
        canvas.drawRect(photo.left - gap, photo.top - gap, photo.right + gap, photo.bottom + gap, rule);
    }

}
