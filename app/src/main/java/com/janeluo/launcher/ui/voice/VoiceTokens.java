package com.janeluo.launcher.ui.voice;

/**
 * 语音助手设计基线（2026-12-05）的尺寸/坐标常量，全部为设计 px。
 *
 * 卡片位置不再写死 1920：运行时用 {@link #cardX(int, int)} 按实际屏宽水平居中。
 */
final class VoiceTokens {
    // ---- 卡片形态（§6.2）：720×512 固定，水平居中 ----
    static final int CARD_W = 720;
    static final int CARD_H = 512;
    /** 1920×720 基准下的居中 x：x = (1920 − 720) / 2。 */
    static final int CARD_X = 600;
    static final int CARD_Y = 104;
    static final int CARD_RADIUS = 28;

    /** 按实际屏宽计算卡片居中 x，不写死 1920；窄屏不为负。 */
    static int cardX(int screenWidthPx, int cardWidthPx) {
        return Math.max(0, (screenWidthPx - cardWidthPx) / 2);
    }

    // ---- 胶囊形态（§6.1） ----
    static final int CAPSULE_H = 52;
    static final int CAPSULE_RADIUS = 26;
    static final int CAPSULE_MIN_W = 208;
    static final int CAPSULE_MAX_W = 520;
    /** 系统栏 48 + 4；窗口层再与真实状态栏取大。 */
    static final int CAPSULE_TOP = 52;

    // ---- 声核（§4 / §6.3） ----
    static final int CORE_CAPSULE = 28;
    static final int CORE_HEADER = 36;
    static final int CORE_FULL = 168;
    static final int CORE_FULL_CENTER_X = 960;
    static final int CORE_FULL_TOP = 206;

    // ---- 全屏形态（§6.3） ----
    static final int FULL_STATUS_TOP = 148;
    static final int FULL_CAPTION_TOP = 424;
    static final int FULL_CAPTION_MAX_W = 1200;
    static final int FULL_CHIPS_TOP = 580;
    static final int FULL_HINT_TOP = 680;
    static final int FULL_CLOSE_X = 1832;
    static final int FULL_CLOSE_Y = 34;
    static final int FULL_CLOSE_SIZE = 52;
    /** 全屏空闲回落卡片的超时（§6.3 / §12）。 */
    static final long FULL_IDLE_MS = 12000L;

    // ---- 卡片内部栅格（§6.2） ----
    static final int PAD_X = 32;
    static final int HEADER_H = 76;
    static final int CLOSE_SIZE = 52;
    static final int EXPAND_SIZE = 52;
    /** 关键动作最小热区（§11.1）：视觉 52，触摸 56。 */
    static final int TOUCH_MIN = 56;
    static final int CONTENT_W = CARD_W - PAD_X * 2; // 656

    // ---- 动作芯片（§6.2 / §8） ----
    static final int CHIP_H = 56;
    static final int CHIP_RADIUS = 28;
    static final int CHIP_MIN_W = 120;
    static final int CHIP_GAP = 12;

    // ---- 结果卡（§6.2 / §7.5） ----
    static final int RESULT_RADIUS = 20;
    static final int RESULT_ICON = 40;
    static final int ERROR_RADIUS = 20;
    static final int ERROR_ICON = 32;

    // ---- 字号（§5.2） ----
    static final float T_DISPLAY = 40f;
    static final float T_TITLE = 32f;
    static final float T_BODY = 28f;
    static final float T_SUB = 24f;
    static final float T_LABEL = 20f;
    static final float T_META = 16f;
    static final float T_LEGAL = 14f;

    private VoiceTokens() {}
}
