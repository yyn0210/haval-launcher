package com.janeluo.launcher.wallpaper;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.janeluo.launcher.util.Theme;

/**
 * 取色与深浅色（Palette 同义自实现，WP-06 语义）：
 * - 状态栏建议色：顶部 1920×120 条带主色（RGB 均值加权饱和度）
 * - 亮/暗判定：全图平均亮度（YIQ），<0.45 → 暗模式
 */
public final class ColorExtractor {
    public static final class Result {
        public int mainColor = Color.parseColor("#0a1220");
        public boolean dark = true;
    }

    /** 全量提取（应用壁纸后调用一次） */
    public static Result extract(Bitmap src) {
        Result r = new Result();
        if (src == null || src.getWidth() == 0) return r;
        // 顶部条带 0,0,W,120 主色
        int topH = Math.max(8, (int) (src.getHeight() * (120f / 720f)));
        int topYStep = Math.max(1, topH / 24), topXStep = Math.max(1, src.getWidth() / 64);
        long rs = 0, gs = 0, bs = 0, n = 0;
        for (int y = 0; y < topH; y += topYStep) {
            for (int x = 0; x < src.getWidth(); x += topXStep) {
                int c = src.getPixel(x, y);
                rs += Color.red(c); gs += Color.green(c); bs += Color.blue(c); n++;
            }
        }
        if (n > 0) {
            int avg = Color.rgb((int) (rs / n), (int) (gs / n), (int) (bs / n));
            float[] hsv = new float[3];
            Color.colorToHSV(avg, hsv);
            // 提升饱和度用于着色
            hsv[1] = Math.min(1f, hsv[1] * 1.6f + 0.08f);
            hsv[2] = Math.max(0.12f, Math.min(0.75f, hsv[2]));
            r.mainColor = Color.HSVToColor(hsv);
        }
        // 全图亮度（抽样）
        int stepX = Math.max(1, src.getWidth() / 48), stepY = Math.max(1, src.getHeight() / 24);
        long lum = 0; long m = 0;
        for (int y = 0; y < src.getHeight(); y += stepY) {
            for (int x = 0; x < src.getWidth(); x += stepX) {
                int c = src.getPixel(x, y);
                lum += (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
                m++;
            }
        }
        if (m > 0) r.dark = (lum / (float) m) < 115f;
        return r;
    }

    /** 应用到全局 Theme（壁纸亮度作为自动模式兜底；同时推导氛围强调色） */
    public static void apply(Bitmap src) {
        Result r = extract(src);
        Theme.setWallpaperDark(r.dark);
        Theme.setAmbientColor(r.mainColor);
        com.janeluo.launcher.data.EventCenter.sendEvent(com.janeluo.launcher.data.EventConstant.EVENT_THEME_CHANGE);
    }

    private ColorExtractor() {}
}
