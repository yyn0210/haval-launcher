package com.janeluo.launcher.ui.settings;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 设置页行组件工厂（2026-11-21 设置页重构）。
 *
 * 全页统一度量：分组卡圆角 24、卡内留 8、行高 84、主标签 22、副标题 16、尾部值 18。
 * 行类型只有四种——动作（›）、开关、分段、只读值——避免再出现「点一行弹一层菜单」。
 */
public final class SettingsRows {
    public static final int ROW_H = 84;
    public static final float CARD_RADIUS = 24f;
    public static final float T_LABEL = 22f;
    public static final float T_SUB = 16f;
    public static final float T_VALUE = 18f;

    private static final int PAD_H = 24;

    /** 行句柄：分类页在交互后回写状态用。 */
    public static class Row {
        public final LinearLayout view;
        public TextView label;
        public TextView sub;
        public TextView value;
        public SettingsSwitch toggle;
        public SettingsSegments segments;
        public SettingsSlider slider;

        private Row(LinearLayout v) { view = v; }

        /** 行驶锁：置灰但仍可点（点击给出提示），与旧设置的交互一致。 */
        public void setLocked(boolean on) {
            view.setAlpha(on ? 0.38f : 1f);
        }

        public void setValue(String text) {
            if (value != null) value.setText(text == null ? "" : text);
        }
    }

    /** 分组标签 + 分组卡；后续行都加进返回的卡里。 */
    public static LinearLayout section(Context c, LinearLayout parent, String label) {
        if (label != null && !label.isEmpty()) {
            TextView t = new TextView(c);
            t.setText(label);
            Design.label(t, T_SUB, Theme.inkTertiary());
            t.setPadding(Ui.px(4), Ui.px(14), Ui.px(4), Ui.px(8));
            parent.addView(t, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new SurfaceDrawable(Theme.LEVEL_SUBTLE, Ui.px(CARD_RADIUS)));
        int pad = Ui.px(8);
        card.setPadding(pad, pad, pad, pad);
        parent.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    /** 动作行：尾部默认 ›，也可给状态文字（如「已开启 / 一键开启」）。 */
    public static Row action(Context c, LinearLayout card, String label, String sub,
                             String trailing, View.OnClickListener click) {
        Row row = base(c, card, label, sub);
        if (trailing != null && !trailing.isEmpty()) {
            row.value = valueText(c, trailing);
            row.view.addView(row.value);
        } else {
            IconView chevron = new IconView(c);
            chevron.icon(Icons.CHEVRON).stroke(1.9f).color(Theme.inkTertiary()).iconScale(0.56f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20));
            lp.leftMargin = Ui.px(12);
            row.view.addView(chevron, lp);
        }
        row.view.setOnClickListener(click);
        return row;
    }

    /** 开关行：整行可点，尾部胶囊开关。 */
    public static Row toggle(Context c, LinearLayout card, String label, String sub,
                             boolean checked, SettingsSwitch.OnToggle onToggle) {
        Row row = base(c, card, label, sub);
        row.toggle = new SettingsSwitch(c);
        row.toggle.setOn(checked, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(16);
        row.view.addView(row.toggle, lp);
        row.view.setOnClickListener(v -> {
            boolean next = !row.toggle.isOn();
            row.toggle.setOn(next, true);
            if (onToggle != null) onToggle.onToggle(next);
        });
        return row;
    }

    /** 分段行：副标题下铺开 2–3 段（分段在行内右对齐会太窄，这里独占一行）。 */
    public static Row segments(Context c, LinearLayout card, String label, String sub,
                               String[] labels, int[] values, int selected,
                               SettingsSegments.OnSelect onSelect) {
        Row row = base(c, card, label, sub);
        row.segments = new SettingsSegments(c);
        row.segments.setOptions(labels, values);
        row.segments.setSelected(selected);
        row.segments.setOnSelect(onSelect);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(16);
        row.view.addView(row.segments, lp);
        row.view.setClickable(false);   // 分段自带点击，行本身不响应
        return row;
    }

    /** 滑块行：标题/说明 + 行尾当前值，下方整行滑轨；值变化实时回写行尾。 */
    public static Row slider(Context c, LinearLayout card, String label, String sub,
                             int min, int max, int step, int value, String suffix,
                             SettingsSlider.OnChange onChanged) {
        if (card.getChildCount() > 0) addDivider(c, card);
        final String unit = suffix == null ? "" : suffix;
        LinearLayout block = new LinearLayout(c);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(Ui.px(PAD_H), Ui.px(12), Ui.px(PAD_H - 4), Ui.px(8));

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(c);
        t.setText(label);
        Design.body(t, T_LABEL, Theme.ink());
        texts.addView(t, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView s = null;
        if (sub != null && !sub.isEmpty()) {
            s = new TextView(c);
            s.setText(sub);
            Design.body(s, T_SUB, Theme.inkTertiary());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.px(3);
            texts.addView(s, slp);
        }
        header.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView val = valueText(c, value + unit);
        header.addView(val);
        block.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final SettingsSlider slider = new SettingsSlider(c);
        slider.setRange(min, max, step);
        slider.setValue(value);
        slider.setContentDescription(label + " " + value + unit);
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sliderLp.topMargin = Ui.px(2);
        slider.setListener((v, fromUser) -> {
            String text = v + unit;
            val.setText(text);
            slider.setContentDescription(label + " " + text);
            if (onChanged != null) onChanged.onChange(v, fromUser);
        });
        block.addView(slider, sliderLp);

        card.addView(block, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Row handle = new Row(block);
        handle.label = t;
        handle.sub = s;
        handle.value = val;
        handle.slider = slider;
        return handle;
    }

    /** 只读值行（关于页的版本信息）。 */
    public static Row info(Context c, LinearLayout card, String label, String text) {
        Row row = base(c, card, label, null);
        row.value = valueText(c, text);
        row.view.addView(row.value);
        row.view.setClickable(false);
        return row;
    }

    /** 说明块：卡片下方的长文本（关于页的描述）。 */
    public static TextView note(Context c, LinearLayout parent, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        Design.body(t, T_SUB, Theme.inkTertiary());
        t.setLineSpacing(Ui.px(4), 1f);
        t.setPadding(Ui.px(8), Ui.px(14), Ui.px(8), Ui.px(4));
        parent.addView(t, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return t;
    }

    // ---------------- 内部 ----------------

    private static Row base(Context c, LinearLayout card, String label, String sub) {
        if (card.getChildCount() > 0) addDivider(c, card);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(PAD_H), 0, Ui.px(PAD_H - 4), 0);
        row.setMinimumHeight(Ui.touch(ROW_H, 48));
        row.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(20)),
                Ui.px(20), 0x14FFFFFF));

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(c);
        t.setText(label);
        Design.body(t, T_LABEL, Theme.ink());
        texts.addView(t, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView s = null;
        if (sub != null && !sub.isEmpty()) {
            s = new TextView(c);
            s.setText(sub);
            Design.body(s, T_SUB, Theme.inkTertiary());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.px(3);
            texts.addView(s, slp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Design.press(row, 0.985f);
        card.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Row handle = new Row(row);
        handle.label = t;
        handle.sub = s;
        return handle;
    }

    private static TextView valueText(Context c, String text) {
        TextView v = new TextView(c);
        v.setText(text == null ? "" : text);
        Design.label(v, T_VALUE, Theme.inkSecondary());
        v.setMaxWidth(Ui.px(320));
        v.setMaxLines(2);
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.px(16);
        v.setLayoutParams(lp);
        return v;
    }

    private static void addDivider(Context c, LinearLayout card) {
        View d = new View(c);
        d.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(PAD_H);
        lp.rightMargin = Ui.px(PAD_H);
        card.addView(d, lp);
    }

    private SettingsRows() {}
}
