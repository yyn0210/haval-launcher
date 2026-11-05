package com.janeluo.launcher.util;

import android.graphics.Color;

/**
 * 鸿蒙卡片风视觉 token（page-design §3.1 双模式）。
 * 亮/暗模式可由壁纸取色自动判定（MODE_AUTO），亦可手动覆盖；切换时通过事件 410 通知刷新。
 */
public final class Theme {
    public static final int MODE_AUTO = 0, MODE_LIGHT = 1, MODE_DARK = 2;

    private static int sOverride = MODE_AUTO;   // 用户三态覆盖（P4 ⚙）
    private static int sDetected = MODE_DARK;   // 壁纸亮度判定结果
    private static boolean sWallpaperDark = true;

    /** 当前生效模式 */
    public static int mode() {
        switch (sOverride) {
            case MODE_LIGHT: return MODE_LIGHT;
            case MODE_DARK: return MODE_DARK;
            default: return sDetected;
        }
    }

    public static boolean isDark() { return mode() == MODE_DARK; }
    public static void setWallpaperDark(boolean dark) { sWallpaperDark = dark; sDetected = dark ? MODE_DARK : MODE_LIGHT; }
    public static void setOverride(int m) { sOverride = m; }

    /** 启动时恢复用户三态覆盖（SharedPreferences theme_override） */
    public static void restoreOverride(android.content.Context ctx) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences("h6_launcher_settings", android.content.Context.MODE_PRIVATE);
            setOverride(sp.getInt("theme_override", MODE_AUTO));
        } catch (Throwable ignored) {}
    }

    /** 状态栏建议色（顶部条带主色，按模式压暗保证图标对比） */
    public static int statusBarColor(int mainColor) {
        float[] hsv = new float[3];
        Color.colorToHSV(mainColor, hsv);
        hsv[2] = isDark() ? Math.min(0.32f, hsv[2]) : Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
    public static int override() { return sOverride; }

    // ---- 亮模式 token ----
    private static final int L_CARD_BG        = Color.argb(230, 250, 250, 252);
    private static final int L_CARD_BG_GLASS  = Color.argb(200, 244, 246, 250);
    private static final int L_CARD_STROKE    = Color.argb(60, 20, 30, 50);
    private static final int L_TEXT_PRIMARY   = Color.argb(236, 18, 25, 38);
    private static final int L_TEXT_SECOND    = Color.argb(225, 38, 46, 64);
    private static final int L_TEXT_DISABLED  = Color.argb(90, 120, 130, 150);
    private static final int L_ACCENT         = Color.parseColor("#2f6bff");
    private static final int L_DOCK_BG        = Color.argb(215, 240, 243, 250);
    private static final int L_SCRIM          = Color.argb(120, 245, 247, 252);
    private static final int L_PANEL_BG       = Color.argb(242, 250, 251, 255);

    // ---- 暗模式 token ----
    private static final int D_CARD_BG        = Color.argb(225, 18, 26, 40);
    private static final int D_CARD_BG_GLASS  = Color.argb(190, 22, 30, 46);
    private static final int D_CARD_STROKE    = Color.argb(50, 150, 180, 230);
    private static final int D_TEXT_PRIMARY   = Color.argb(242, 238, 244, 252);
    private static final int D_TEXT_SECOND    = Color.argb(235, 200, 210, 228);
    private static final int D_TEXT_DISABLED  = Color.argb(95, 110, 122, 148);
    private static final int D_ACCENT         = Color.parseColor("#6aa2ff");
    private static final int D_DOCK_BG        = Color.argb(205, 14, 20, 32);
    private static final int D_SCRIM          = Color.argb(130, 6, 10, 18);
    private static final int D_PANEL_BG       = Color.argb(240, 16, 22, 36);

    public static int cardBg()        { return isDark() ? D_CARD_BG : L_CARD_BG; }
    public static int cardBgGlass()   { return isDark() ? D_CARD_BG_GLASS : L_CARD_BG_GLASS; }
    public static int cardStroke()    { return isDark() ? D_CARD_STROKE : L_CARD_STROKE; }
    public static int textPrimary()   { return isDark() ? D_TEXT_PRIMARY : L_TEXT_PRIMARY; }
    public static int textSecondary() { return isDark() ? D_TEXT_SECOND : L_TEXT_SECOND; }
    public static int textDisabled()  { return isDark() ? D_TEXT_DISABLED : L_TEXT_DISABLED; }
    public static int accent()        { return isDark() ? D_ACCENT : L_ACCENT; }
    public static int dockBg()        { return isDark() ? D_DOCK_BG : L_DOCK_BG; }
    public static int scrim()         { return isDark() ? D_SCRIM : L_SCRIM; }
    public static int panelBg()       { return isDark() ? D_PANEL_BG : L_PANEL_BG; }
    /** 深色玻璃面板内的固定深 chip 底（不随深浅色翻转） */
    public static int panelChip()     { return Color.argb(205, 30, 42, 62); }

    /** 通用状态色（不受模式翻转，按对比度微调） */
    public static int good()   { return Color.parseColor(isDark() ? "#5fd08a" : "#1fa860"); }
    public static int bad()    { return Color.parseColor(isDark() ? "#ff7a70" : "#e2483d"); }
    public static int warn()   { return Color.parseColor(isDark() ? "#ffc46b" : "#d98a1f"); }

    /** 深色玻璃面板上的固定浅字（浮层/面板不随全局深浅色翻转，以保持对比度 ≥4.5:1） */
    public static int onDarkPrimary()   { return Color.argb(240, 236, 242, 252); }
    public static int onDarkSecondary() { return Color.argb(175, 168, 182, 205); }

    /** 字阶（page-design §3.2） */
    public static final float T_MAIN = 28f, T_MAIN_LG = 30f, T_SUB = 18f, T_MIN = 18f,
            T_CLOCK = 64f, T_TEMP = 48f, T_TITLE = 24f, T_MICRO = 20f;

    /** 卡片圆角 */
    public static final float R_CARD = 24f, R_CARD_S = 20f, R_PANEL = 24f, R_FLOAT = 18f;

    private Theme() {}
}
