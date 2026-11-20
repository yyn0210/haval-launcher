package com.janeluo.launcher.ui.voice;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 对话卡配色（Spec §9 / A14）。
 *
 * API 28 没有可用的背景模糊，玻璃材质只能靠"高不透明度 + 细描边 + 柔和阴影"表达；
 * 卡片必须完全不透明，否则桌面卡片会以 5% 的透光"穿"到文字上（实拍已确认）。
 * 深/浅主题各一套，跟随桌面 {@link Theme#isDark()}。
 */
final class VoicePalette {
    static boolean dark() { return Theme.isDark(); }

    static int cardBg() { return dark() ? 0xFF12161C : 0xFFF2F4F8; }
    static int hairline() { return dark() ? 0x33FFFFFF : 0x14000000; }

    static int text() { return dark() ? 0xE9FFFFFF : 0xE6000000; }
    // A2：浅色 0x66/0x4D 黑在 #F2F4F8 上只有 2.83/2.11:1；统一提到 ≥7:1
    static int textSecondary() { return dark() ? 0xCCFFFFFF : 0xCC000000; }
    static int textTertiary() { return dark() ? 0xB3FFFFFF : 0xB3000000; }

    static int userBubbleBg() { return dark() ? 0x33FFFFFF : 0xFFE3E7EE; }
    static int userBubbleText() { return dark() ? 0xF2FFFFFF : 0xE6000000; }

    static int chipBg() { return dark() ? 0x1AFFFFFF : 0x0D000000; }
    static int chipStroke() { return dark() ? 0x26FFFFFF : 0x1A000000; }
    static int chipText() { return dark() ? 0xE6FFFFFF : 0xCC000000; }

    static int actionText() { return dark() ? 0xB3FFFFFF : 0xB3000000; }
    static int errorText() { return dark() ? 0xFFE0B48A : 0xFF7A3E0A; }

    static int generatingBg() { return dark() ? 0xF2FFFFFF : 0xFF1B2027; }
    static int generatingText() { return dark() ? 0xF0000000 : 0xF2FFFFFF; }

    static float corner(float px) { return Ui.px(px); }
    static int stroke() { return Math.max(1, Ui.px(1)); }
    static int alpha(int color, int a) { return Design.alpha(color, a); }

    private VoicePalette() {}
}
