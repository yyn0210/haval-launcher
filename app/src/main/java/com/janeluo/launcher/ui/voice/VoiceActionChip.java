package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 动作芯片（设计基线 §6.2 / §8）：高 56、圆角 28、最小宽 120。
 * 只承载「再说一次 / 再低 1 度 / 关掉空调」这类单步动作，不做多选。
 */
public final class VoiceActionChip extends TextView {
    public static final int STYLE_PRIMARY = 0;
    public static final int STYLE_SECONDARY = 1;

    public VoiceActionChip(Context c, String label, int style) {
        this(c, label, style, false);
    }

    /** @param onDark 固定深色表面（全屏 scrim）上使用亮色前景，不随主题翻转。 */
    public VoiceActionChip(Context c, String label, int style, boolean onDark) {
        super(c);
        setText(label);
        setGravity(Gravity.CENTER);
        setSingleLine(true);
        setPadding(Ui.px(24), 0, Ui.px(24), 0);
        setMinWidth(Ui.px(VoiceTokens.CHIP_MIN_W));
        setMinHeight(Ui.touch(VoiceTokens.CHIP_H, 48));
        int fg = onDark
                ? (style == STYLE_PRIMARY ? Theme.voiceOnDarkAccent() : Theme.voiceOnDarkPrimary())
                : (style == STYLE_PRIMARY ? Theme.accent() : Theme.voiceTextPrimary());
        Design.type(this, VoiceTokens.T_LABEL, fg, Design.medium(), 0.02f);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.px(VoiceTokens.CHIP_RADIUS));
        if (style == STYLE_PRIMARY) {
            bg.setColor(onDark ? 0x335CA8FF : Theme.accentSoft(0x33));
            bg.setStroke(Math.max(1, Ui.px(1)), onDark ? 0x995CA8FF : Theme.accentSoft(0x99));
        } else {
            bg.setColor(onDark ? 0x1AFFFFFF : (Theme.isDark() ? 0x1AFFFFFF : 0x0D000000));
            bg.setStroke(Math.max(1, Ui.px(1)),
                    onDark ? 0x33FFFFFF : Theme.voiceCardBorder());
        }
        setBackground(bg);
        setClickable(true);
        Design.press(this);
    }
}
