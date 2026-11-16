package com.janeluo.launcher.util;

import android.content.Context;
import android.view.View;

/**
 * 设计像素换算：设计基准 1920×720（APTIV GWM V3 中控）。
 * 运行时按实际屏宽等比缩放，设计稿中的 px 值经 px() 换算后使用。
 */
public final class Ui {
    public static float scale = 1f; // 真实屏宽 / 1920
    public static float density = 1f; // 实际 density（dp → px）

    public static void init(Context ctx) {
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int w = dm.widthPixels;
        if (w > 0) scale = w / 1920f;
        if (dm.density > 0) density = dm.density;
    }

    /** 设计像素 → 实际像素 */
    public static int px(float designPx) { return Math.round(designPx * scale); }
    /** 设计像素（不缩放，用于固定比例路径） */
    public static int raw(float v) { return Math.round(v); }

    /** dp → 实际像素。48dp 触控目标必须走这里，不能用设计 px 顶替。 */
    public static int dp(float dp) { return Math.round(dp * density); }

    /** 设计尺寸与 dp 下限取大：保证高密度屏上可点区域仍 ≥ minDp。 */
    public static int touch(float designPx, float minDp) {
        return Math.max(px(designPx), dp(minDp));
    }

    public static void visible(View v, boolean vis) { v.setVisibility(vis ? View.VISIBLE : View.GONE); }

    private Ui() {}
}
