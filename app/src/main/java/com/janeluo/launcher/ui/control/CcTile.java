package com.janeluo.launcher.ui.control;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 控制中心磁贴（v6.1）：
 * - TILE：快捷开关 / 车控入口，图标 + 标题 + 状态两行；
 * - ACTION：快捷入口胶囊，图标 + 标题（可选尾部状态）。
 *
 * 激活态用 accentSoft 底 + accent 前景；置灰只改 alpha，不吞点击
 * （编辑桌面等需要靠点击给出「行驶中」提示）。
 */
public class CcTile extends LinearLayout {
    public enum Style { TILE, ACTION }

    private final Style style;
    private final int radius;
    private final IconView icon;
    private final TextView title;
    private final TextView state;

    private boolean active;
    private boolean enabledState = true;
    private float dim = 1f;

    public CcTile(Context c, Style style) {
        super(c);
        this.style = style;
        this.radius = Ui.px(style == Style.ACTION ? 26 : 20);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(style == Style.ACTION ? 18 : 16), 0,
                Ui.px(style == Style.ACTION ? 18 : 14), 0);
        setMinimumHeight(Ui.touch(style == Style.ACTION ? 52 : 92, 48));
        setClickable(true);
        Design.press(this, style == Style.ACTION ? 0.96f : 0.985f);

        icon = new IconView(c);
        icon.icon(Icons.APPS).stroke(1.8f).color(Theme.inkSecondary())
                .iconScale(style == Style.ACTION ? 0.42f : 0.52f);
        addView(icon, new LayoutParams(
                Ui.px(style == Style.ACTION ? 22 : 30),
                Ui.px(style == Style.ACTION ? 22 : 30)));

        LinearLayout textBox = new LinearLayout(c);
        textBox.setOrientation(VERTICAL);
        textBox.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams tlp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.px(style == Style.ACTION ? 10 : 14);
        addView(textBox, tlp);

        title = new TextView(c);
        title.setMaxLines(1);
        Design.label(title, Design.T_LABEL, Theme.ink());
        textBox.addView(title);

        state = new TextView(c);
        state.setMaxLines(1);
        Design.body(state, Design.T_MICRO, Theme.inkSecondary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(style == Style.ACTION ? 0 : 2);
        textBox.addView(state, slp);

        apply();
    }

    public void configure(String iconName, CharSequence titleText, CharSequence stateText) {
        icon.icon(iconName == null ? Icons.APPS : iconName);
        title.setText(titleText == null ? "" : titleText);
        state.setText(stateText == null ? "" : stateText);
        state.setVisibility(stateText == null || stateText.length() == 0
                ? View.GONE : View.VISIBLE);
        apply();
    }

    public void setTitle(CharSequence text) {
        title.setText(text == null ? "" : text);
        updateCd();
    }

    public void setStateText(CharSequence text) {
        state.setText(text == null ? "" : text);
        state.setVisibility(text == null || text.length() == 0 ? View.GONE : View.VISIBLE);
        updateCd();
    }

    public void setActive(boolean on) {
        if (active == on) return;
        active = on;
        apply();
    }

    /** 仅改视觉透明度；是否可点由 {@link #setEnabledState(boolean)} 决定。 */
    public void setDim(float value) {
        dim = Math.max(0.2f, Math.min(1f, value));
        setAlpha(enabledState ? dim : Math.min(dim, 0.3f));
    }

    public void setEnabledState(boolean on) {
        enabledState = on;
        setClickable(on);
        setAlpha(on ? dim : Math.min(dim, 0.3f));
    }

    private void apply() {
        int bg = active ? Theme.accentSoft(0x2E) : Theme.chipBg();
        int ripple = Theme.isDark() ? 0x22FFFFFF : 0x14000000;
        setBackground(Design.ripple(Design.roundRect(bg, radius), radius, ripple));
        icon.color(active ? Theme.accent() : Theme.inkSecondary());
        title.setTextColor(active ? Theme.accent() : Theme.ink());
        state.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
        if (style == Style.TILE && state.getText().length() > 0) {
            state.setVisibility(VISIBLE);
        }
        updateCd();
        setAlpha(enabledState ? dim : Math.min(dim, 0.3f));
    }

    private void updateCd() {
        String cd = title.getText().toString();
        if (state.getText().length() > 0) cd += "，" + state.getText();
        setContentDescription(cd);
    }
}
