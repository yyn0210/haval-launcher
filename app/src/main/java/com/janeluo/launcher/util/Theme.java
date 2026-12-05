package com.janeluo.launcher.util;

import android.graphics.Color;

/**
 * 视觉 token（2026-11-06「深空座舱」重构）。
 *
 * 设计逻辑：深色玻璃仪表 + 固定品牌强调色。
 * - 卡片不再靠固定色块区分，靠三级表面（hero/card/subtle）+ 顶部高光 + 发丝描边；
 * - 强调色固定冰蓝，不从壁纸推导；壁纸随明暗成对切换，避免主题与壁纸互相驱动；
 * - 保留旧 token 方法名，浮层/旧组件可平滑迁移。
 */
public final class Theme {
    public static final int MODE_AUTO = 0, MODE_LIGHT = 1, MODE_DARK = 2;

    private static int sOverride = MODE_AUTO;
    private static int sDetected = MODE_DARK;
    /** 旧版本壁纸亮度判定；P0 起不再参与主题决策，仅保留兼容字段。 */
    private static boolean sWallpaperDark = true;
    /** 自动模式的车灯判定：null=未知（回落本地时间）；true=大灯开→深色 */
    private static volatile Boolean sCarNight;
    private static int sAmbient = 0;          // 旧氛围色（P0 起不参与 accent 计算）
    private static int sAccentOverride = 0;   // 用户自定义强调色（预留）

    public static int mode() {
        switch (sOverride) {
            case MODE_LIGHT: return MODE_LIGHT;
            case MODE_DARK: return MODE_DARK;
            default:
                // 自动：优先跟随大灯/夜间信号；无信号时按本地时间（7:00–18:00 亮）。
                // 不再用壁纸亮度判定——壁纸本身会随明暗成对切换，否则会形成循环。
                if (sCarNight != null) return sCarNight ? MODE_DARK : MODE_LIGHT;
                return isNightByClock() ? MODE_DARK : MODE_LIGHT;
        }
    }

    /** 无车灯信号时的时钟兜底：7:00–18:00 视为白天。 */
    private static boolean isNightByClock() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int h = c.get(java.util.Calendar.HOUR_OF_DAY);
        return h < 7 || h >= 18;
    }

    public static boolean isDark() { return mode() == MODE_DARK; }

    public static void setWallpaperDark(boolean dark) {
        sWallpaperDark = dark;
        sDetected = dark ? MODE_DARK : MODE_LIGHT;
    }

    public static void setOverride(int m) { sOverride = m; }
    public static int override() { return sOverride; }

    /** 车灯夜间状态（null=未知）；由 VehicleBridge 在低灯/夜间信号变化时写入。 */
    public static void setCarNight(Boolean night) { sCarNight = night; }
    public static Boolean carNight() { return sCarNight; }

    /** 持久化深浅色覆盖（0=自动，1=浅色，2=深色）。 */
    public static void saveOverride(android.content.Context ctx, int m) {
        try {
            ctx.getSharedPreferences("h6_launcher_settings",
                    android.content.Context.MODE_PRIVATE)
                    .edit().putInt("theme_override", m).apply();
        } catch (Throwable ignored) {}
    }

    /** 由壁纸主色推导强调色：同色相、受控饱和/明度；灰壁纸回落品牌冰蓝。 */
    public static void setAmbientColor(int mainColor) {
        float[] hsv = new float[3];
        Color.colorToHSV(mainColor, hsv);
        if (hsv[1] < 0.16f) { sAmbient = 0; return; }
        // 警告红区间轻微偏向橙，避免被误读为告警
        if (hsv[0] < 18f || hsv[0] > 345f) hsv[0] = 22f;
        hsv[1] = Math.max(0.42f, Math.min(0.72f, hsv[1]));
        hsv[2] = 1f;
        sAmbient = Color.HSVToColor(hsv);
    }

    public static void setAccentOverride(int c) { sAccentOverride = c; }
    public static void clearAmbient() { sAmbient = 0; }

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

    // ---------------- 核心色 ----------------

    /** 强调色固定为品牌冰蓝：不再从壁纸推导，保证交互色可预测、对比可控。 */
    public static int accent() {
        if (sAccentOverride != 0) return sAccentOverride;
        return isDark() ? 0xFF5CA8FF : 0xFF0B63E8;
    }

    /** 强调色的低透明度版本（用于发光/底纹）。 */
    public static int accentSoft(int alpha) {
        return Design.alpha(accent(), alpha);
    }

    public static int accentInk() { return Design.onColor(accent()); }

    // ---------------- 语音语义令牌（2026-12-05 设计基线 §5.1） ----------------
    // 只从既有「深空座舱」色板派生，不新增品牌色；语义命名供 Voice* 组件统一取色。

    /** 卡片底：暗色为纵向渐变两端，亮色为单色底。 */
    public static int voiceCardTop() { return isDark() ? 0xFF171E27 : 0xFFFFFFFF; }
    public static int voiceCardBottom() { return isDark() ? 0xFF0C1015 : 0xFFEEF2F8; }

    /** 全屏 scrim 两端（§6.3 74% → 93%）。 */
    public static int voiceFullScrimTop() { return 0xBD070A0F; }
    public static int voiceFullScrimBottom() { return 0xED05070B; }

    /** 声核：中心白 → accent，外沿即 accent。 */
    public static int voiceCoreCenter() { return isDark() ? 0xEBFFFFFF : 0xF5FFFFFF; }
    public static int voiceCoreAccent() { return accent(); }
    public static int voiceRing() { return Design.alpha(accent(), isDark() ? 0x52 : 0x47); }
    public static int voiceTrack() { return Design.alpha(0xFFFFFF, 0x14); }

    /** 五态颜色。 */
    public static int voiceListen() { return accent(); }
    public static int voiceThinkAccent() { return Design.alpha(accent(), 0x99); }
    public static int voiceThinkCore() { return 0xFF9AA7B8; }
    public static int voiceSpeakRing() { return isDark() ? 0xFFE8F0FF : 0xFF0B63E8; }
    public static int voiceError() { return bad(); }
    public static int voiceWarn() { return warn(); }

    /** 文字：主 / 次 / 三级（对比度沿用 Theme.ink 系列）。 */
    public static int voiceTextPrimary() { return ink(); }
    public static int voiceTextSecondary() { return inkSecondary(); }
    public static int voiceTextTertiary() { return inkTertiary(); }

    public static int voiceHairline() { return isDark() ? 0x33FFFFFF : 0x140C1626; }
    public static int voiceHighlight() { return isDark() ? 0x2EFFFFFF : 0x2EFFFFFF; }
    public static int voiceCardBorder() { return isDark() ? 0x1AFFFFFF : 0x120C1626; }

    // ---- 固定深色表面（全屏 scrim / 胶囊）的前景：不随明暗主题翻转 ----
    public static int voiceOnDarkPrimary() { return 0xFFF3F6FB; }
    public static int voiceOnDarkSecondary() { return 0xFFA8B5C8; }
    public static int voiceOnDarkTertiary() { return 0xFF8A97AB; }
    public static int voiceOnDarkAccent() { return 0xFF5CA8FF; }
    public static int voiceOnDarkSpeakRing() { return 0xFFE8F0FF; }

    public static int ink() { return isDark() ? 0xFFF3F6FB : 0xFF0C1320; }
    public static int inkSecondary() { return isDark() ? 0xFFA8B5C8 : 0xFF414D60; }
    /**
     * 三级文字：在卡片表面上需 ≥4.5:1（WCAG AA 普通字号）。
     * 旧值 #718096 / #7B8798 实测仅 3.1–4.4:1，12–16px 标签在车机亮度下不可读；
     * 2026-11-22 组件 E2E 审计后校正，仍保持「比二级更弱」的层级关系。
     */
    public static int inkTertiary() { return isDark() ? 0xFF8A97AB : 0xFF4E5A6C; }

    // ---- 直接画在壁纸上的 chrome（状态轨）：跟随主题取色，配合顶部 scrim 保证对比 ----

    public static int wallpaperInk() {
        return isDark() ? 0xFFF3F6FB : 0xFF0C1320;
    }

    public static int wallpaperInkSecondary() {
        return isDark() ? 0xFFA8B5C8 : 0xFF414D60;
    }

    /** 壁纸上的三级文字：亮色壁纸下旧值 #66758A 仅 3.2:1，压深到 ≥5:1。 */
    public static int wallpaperInkTertiary() {
        return isDark() ? 0xFFA3B1C6 : 0xFF46536A;
    }

    public static int wallpaperBorder() {
        return isDark() ? 0x1AFFFFFF : 0x120C1626;
    }

    public static int wallpaperChipBg() {
        return isDark() ? 0x1FFFFFFF : 0x140C1626;
    }

    public static int wallpaperChipBgStrong() {
        return isDark() ? 0x33FFFFFF : 0x1F0C1626;
    }

    /** 状态轨顶部 scrim：亮 14% → 暗 22% 的黑，向下渐隐。 */
    public static int scrimTop() {
        return isDark() ? 0x38000000 : 0x24000000;
    }

    public static int good() { return Color.parseColor(isDark() ? "#5BE3A6" : "#0E9F62"); }
    public static int bad() { return Color.parseColor(isDark() ? "#FF7C7C" : "#D93A3A"); }
    /** 亮色告警色压深：旧值 #C77B12 在浅色徽标底上仅 2.4:1。 */
    public static int warn() { return Color.parseColor(isDark() ? "#FFC46B" : "#7A4700"); }

    // ---------------- 三级表面 ----------------

    public static final int LEVEL_HERO = 0, LEVEL_CARD = 1, LEVEL_SUBTLE = 2, LEVEL_DOCK = 3, LEVEL_PANEL = 4;

    public static int surfaceTop(int level) {
        if (isDark()) {
            switch (level) {
                case LEVEL_HERO: return 0xCC0D1420;   // 地图底更透，让画面透出来
                case LEVEL_CARD: return 0xE61A2230;
                case LEVEL_SUBTLE: return 0x1AFFFFFF;
                case LEVEL_DOCK: return 0xFA151B26;
                case LEVEL_PANEL: return 0xFF0E131D;
                default: return 0xE61A2230;
            }
        } else {
            switch (level) {
                case LEVEL_HERO: return 0xCCF7F9FD;
                case LEVEL_CARD: return 0xF2FFFFFF;
                case LEVEL_SUBTLE: return 0xCCFFFFFF;
                case LEVEL_DOCK: return 0xFAFFFFFF;
                case LEVEL_PANEL: return 0xFFFBFCFE;
                default: return 0xF2FFFFFF;
            }
        }
    }

    public static int surfaceBottom(int level) {
        if (isDark()) {
            switch (level) {
                case LEVEL_HERO: return 0xF2050810;
                case LEVEL_CARD: return 0xF20A0F17;
                case LEVEL_SUBTLE: return 0x0DFFFFFF;
                case LEVEL_DOCK: return 0xFF080B11;
                case LEVEL_PANEL: return 0xFF070B12;
                default: return 0xF20A0F17;
            }
        } else {
            switch (level) {
                case LEVEL_HERO: return 0xF2EDF1F8;
                case LEVEL_CARD: return 0xF2EFF3FA;
                case LEVEL_SUBTLE: return 0x99FFFFFF;
                case LEVEL_DOCK: return 0xFFF3F6FB;
                case LEVEL_PANEL: return 0xFFF2F5FB;
                default: return 0xF2EFF3FA;
            }
        }
    }

    public static int surfaceBorder() {
        return isDark() ? 0x1AFFFFFF : 0x120C1626;
    }

    public static int surfaceHighlight() {
        return isDark() ? 0x2EFFFFFF : 0xB3FFFFFF;
    }

    public static int surfaceShadow() {
        return isDark() ? 0x66000000 : 0x1F16203A;
    }

    public static int chipBg() {
        return isDark() ? 0x1FFFFFFF : 0x140C1626;
    }

    public static int chipBgStrong() {
        return isDark() ? 0x33FFFFFF : 0x1F0C1626;
    }

    // ---------------- 旧 token 兼容（渐进迁移） ----------------

    private static final int L_CARD_BG = 0xF2FFFFFF;
    private static final int L_CARD_BG_GLASS = 0xCCFFFFFF;
    private static final int L_CARD_STROKE = 0x140C1626;
    private static final int L_TEXT_PRIMARY = 0xFF101724;
    private static final int L_TEXT_SECOND = 0xFF414D60;
    private static final int L_TEXT_DISABLED = 0x5A7B8798;
    private static final int L_DOCK_BG = 0xF2FFFFFF;
    private static final int L_SCRIM = 0x99F2F5FA;
    private static final int L_PANEL_BG = 0xF7FBFCFE;

    private static final int D_CARD_BG = 0xE61A2230;
    private static final int D_CARD_BG_GLASS = 0xCC161D29;
    private static final int D_CARD_STROKE = 0x1AFFFFFF;
    private static final int D_TEXT_PRIMARY = 0xFFF3F6FB;
    private static final int D_TEXT_SECOND = 0xD9A8B5C8;
    private static final int D_TEXT_DISABLED = 0x5F718096;
    private static final int D_DOCK_BG = 0xF2151B26;
    private static final int D_SCRIM = 0xCC060A12;
    private static final int D_PANEL_BG = 0xF20D121B;

    public static int cardBg() { return isDark() ? D_CARD_BG : L_CARD_BG; }
    public static int cardBgGlass() { return isDark() ? D_CARD_BG_GLASS : L_CARD_BG_GLASS; }
    public static int cardStroke() { return isDark() ? D_CARD_STROKE : L_CARD_STROKE; }
    public static int textPrimary() { return isDark() ? D_TEXT_PRIMARY : L_TEXT_PRIMARY; }
    public static int textSecondary() { return isDark() ? D_TEXT_SECOND : L_TEXT_SECOND; }
    public static int textDisabled() { return isDark() ? D_TEXT_DISABLED : L_TEXT_DISABLED; }
    public static int dockBg() { return isDark() ? D_DOCK_BG : L_DOCK_BG; }
    public static int scrim() { return isDark() ? D_SCRIM : L_SCRIM; }
    public static int panelBg() { return isDark() ? D_PANEL_BG : L_PANEL_BG; }
    public static int panelChip() { return isDark() ? 0xCD1E2A3E : 0xCDE7ECF5; }

    /** 浮层（画廊/抽屉）深色玻璃上的固定字色，保证对比度。 */
    public static int onDarkPrimary() { return 0xFFF1F5FC; }
    public static int onDarkSecondary() { return 0xB8A9B6C9; }

    // ---------------- 旧字阶/圆角（兼容） ----------------

    public static final float T_MAIN = 28f, T_MAIN_LG = 30f, T_SUB = 18f, T_MIN = 18f,
            T_CLOCK = 64f, T_TEMP = 48f, T_TITLE = 24f, T_MICRO = 20f;
    public static final float R_CARD = 24f, R_CARD_S = 20f, R_PANEL = 24f, R_FLOAT = 18f;

    private Theme() {}
}
