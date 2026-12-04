package com.janeluo.launcher.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RoundRectShape;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

/**
 * 「深空座舱」设计系统常量与工具（2026-11-06 桌面重构）。
 *
 * 与旧 page-design 的差异：不再用「一卡一框」表达一切，改为
 * 光（顶部高光） + 材质（半透明渐变） + 层次（hero / card / subtle）建立秩序。
 * 尺寸依旧以 1920×720 设计稿为基准，经 {@link Ui#px(float)} 缩放。
 */
public final class Design {
    // ---------- 间距（4 的倍数） ----------
    public static final int S1 = 4, S2 = 8, S3 = 12, S4 = 16, S5 = 20, S6 = 24,
            S7 = 28, S8 = 32, S10 = 40, S12 = 48, S16 = 64;

    // ---------- 圆角 ----------
    public static final float R_HERO = 28f, R_CARD = 24f, R_MED = 20f, R_SMALL = 16f, R_CHIP = 14f;

    // ---------- 字阶（设计 px，6 档；驾驶可视下限 16，关键 ≥18） ----------
    public static final float T_RAIL = 34f;      // 状态轨时间
    public static final float T_DISPLAY = 40f;   // 主数字（转向距离/面板温度）
    public static final float T_TITLE = 28f;     // 卡片主信息
    public static final float T_BODY = 22f;      // 正文
    public static final float T_LABEL = 18f;     // 标签/按钮
    public static final float T_MICRO = 16f;     // 单位/时间戳（最小）

    // 旧名保留，逐步迁移；新代码用上面的 6 档
    public static final float T_HERO = 44f;
    public static final float T_H1 = 34f;
    public static final float T_H2 = 28f;
    public static final float T_H3 = 24f;
    public static final float T_BODY_OLD = 20f;
    public static final float T_MICRO_OLD = 15f;

    // ---------- 动效（克制：按下/状态/浮层三档） ----------
    public static final int DUR_FAST = 100, DUR_BASE = 160, DUR_SLOW = 220;

    // ---------- 语音助手重设计令牌（2026-12-05 §5.4） ----------
    // 新令牌与全局 DUR_* 分开命名：语音浮层要按设计基线取值，又不能让桌面其他组件跟着变。
    public static final int DUR_INSTANT = 80, DUR_V_FAST = 120, DUR_V_BASE = 180,
            DUR_V_SLOW = 260, DUR_ENTER = 320;

    private static Typeface sLight, sRegular, sMedium, sBold;

    public static Typeface light() {
        if (sLight == null) sLight = Typeface.create("sans-serif-light", Typeface.NORMAL);
        return sLight;
    }

    public static Typeface regular() {
        if (sRegular == null) sRegular = Typeface.create("sans-serif", Typeface.NORMAL);
        return sRegular;
    }

    public static Typeface medium() {
        if (sMedium == null) sMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return sMedium;
    }

    public static Typeface bold() {
        if (sBold == null) sBold = Typeface.create("sans-serif", Typeface.BOLD);
        return sBold;
    }

    /** 统一字号/字体/颜色，避免各处重复 setTextSize(… * Ui.scale)。 */
    public static TextView type(TextView tv, float size, int color, Typeface tf, float letterSpacing) {
        tv.setTextSize(size * Ui.scale);
        tv.setTextColor(color);
        if (tf != null) tv.setTypeface(tf);
        tv.setIncludeFontPadding(false);
        tv.setLetterSpacing(letterSpacing);
        return tv;
    }

    /** 主数字：Medium + 负字距；不再用 Light/Thin，避免细笔画在壁纸上闪烁。 */
    public static TextView number(TextView tv, float size, int color) {
        return type(tv, size, color, medium(), -0.02f);
    }

    public static TextView body(TextView tv, float size, int color) {
        return type(tv, size, color, regular(), 0f);
    }

    public static TextView label(TextView tv, float size, int color) {
        return type(tv, size, color, medium(), 0.06f);
    }

    /** 轻触觉：只用于确认“值变了/选中了”，不做装饰性震动。 */
    public static void tick(View v) {
        if (v == null) return;
        try {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) {}
    }

    public static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | ((a & 0xFF) << 24);
    }

    public static int mix(int c1, int c2, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int a = (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f);
        int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f);
        int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f);
        int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f);
        return Color.argb(a, r, g, b);
    }

    /** 按背景亮度自动选前景色（用于强调色底上的文字）。 */
    public static int onColor(int bg) {
        double lum = (Color.red(bg) * 299 + Color.green(bg) * 587 + Color.blue(bg) * 114) / 1000.0;
        lum = lum / 255.0;
        return lum > 0.62 ? 0xFF0B1220 : 0xFFF7FAFF;
    }

    /** 轻触缩放反馈：不消费事件，不影响子 View 的点击。 */
    public static void press(View v) {
        press(v, 0.97f);
    }

    public static void press(View v, float scale) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(scale).scaleY(scale)
                            .setDuration(DUR_FAST).setInterpolator(easeOut()).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(DUR_BASE).setInterpolator(spring()).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /**
     * 点按 + 长按连续触发：按住 420ms 后每 110ms 执行一次 click。
     * 用于空调温度/风量步进——车机上连续点 10 次 0.5° 不可接受。
     */
    public static void repeatPress(View v, float scale) {
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            v.performClick();
            v.postDelayed(tick[0], 110);
        };
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(scale).scaleY(scale)
                            .setDuration(DUR_FAST).setInterpolator(easeOut()).start();
                    view.postDelayed(tick[0], 420);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.removeCallbacks(tick[0]);
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(DUR_BASE).setInterpolator(spring()).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    public static android.view.animation.Interpolator easeOut() {
        return new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);
    }

    public static android.view.animation.Interpolator spring() {
        // 保留方法名兼容旧调用；改为标准缓出，不再回弹。
        return new PathInterpolator(0.2f, 0f, 0f, 1f);
    }

    /** 语音设计基线 §5.4：默认曲线。 */
    public static android.view.animation.Interpolator easeStandard() {
        return new PathInterpolator(0.2f, 0f, 0f, 1f);
    }

    /** 语音设计基线 §5.4：入场曲线。 */
    public static android.view.animation.Interpolator easeEnter() {
        return new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    }

    /** 语音设计基线 §5.4：退场曲线。禁止回弹。 */
    public static android.view.animation.Interpolator easeExit() {
        return new PathInterpolator(0.30f, 0f, 0.80f, 0.15f);
    }

    /** 圆角 Ripple（水波纹裁剪在圆角内）。 */
    public static Drawable ripple(Drawable content, float radiusPx, int rippleColor) {
        float[] outer = new float[8];
        for (int i = 0; i < 8; i++) outer[i] = radiusPx;
        ShapeDrawable mask = new ShapeDrawable(new RoundRectShape(outer, null, null));
        mask.getPaint().setColor(0xFFFFFFFF);
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** 简单圆角底（非玻璃），用于按钮 pressed 态或占位。 */
    public static android.graphics.drawable.GradientDrawable roundRect(int color, float radius) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** 取屏幕宽度（实际像素）。 */
    public static int screenW(Context c) {
        return c.getResources().getDisplayMetrics().widthPixels;
    }

    private Design() {}
}
