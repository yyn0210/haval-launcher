package com.janeluo.launcher.ui.control;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 控制中心分段控件（v6.1）：用于驾驶模式 / 方向盘力度。
 * 52 高轨道 + 46 高分段，选中态 accentSoft 底 + accent 文字。
 */
public class CcSegments extends LinearLayout {
    public interface OnSelect {
        void onSelect(int value);
    }

    private int[] values = new int[0];
    private int selected = Integer.MIN_VALUE;
    private boolean enabledState = true;
    private float dim = 1f;
    private OnSelect listener;

    public CcSegments(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(3), Ui.px(3), Ui.px(3), Ui.px(3));
        setMinimumHeight(Ui.touch(56, 48));
        setBackground(Design.roundRect(Theme.chipBg(), Ui.px(18)));
    }

    public void setOnSelect(OnSelect l) { listener = l; }

    public void setOptions(String[] labels, int[] optionValues) {
        removeAllViews();
        values = optionValues == null ? new int[0] : optionValues;
        if (labels == null || labels.length == 0) return;
        for (int i = 0; i < labels.length; i++) {
            final int value = i < values.length ? values[i] : i;
            TextView chip = new TextView(getContext());
            chip.setText(labels[i]);
            chip.setGravity(Gravity.CENTER);
            chip.setMaxLines(1);
            Design.label(chip, Design.T_LABEL, Theme.inkSecondary());
            chip.setMinimumHeight(Ui.touch(50, 48));
            chip.setOnClickListener(v -> {
                if (!enabledState) return;
                Design.tick(v);
                if (listener != null) listener.onSelect(value);
            });
            Design.press(chip, 0.96f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.touch(50, 48), 1f);
            if (i > 0) lp.leftMargin = Ui.px(4);
            addView(chip, lp);
        }
        apply();
    }

    public void setSelected(int value) {
        if (selected == value) return;
        selected = value;
        apply();
    }

    /** 只控制可点；视觉透明度由 {@link #setDim(float)} 决定（pending=0.6，unsupported=0.3）。 */
    public void setEnabledState(boolean on) {
        enabledState = on;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).setClickable(on);
    }

    public void setDim(float value) {
        dim = Math.max(0.2f, Math.min(1f, value));
        setAlpha(dim);
    }

    private void apply() {
        for (int i = 0; i < getChildCount(); i++) {
            TextView chip = (TextView) getChildAt(i);
            int value = i < values.length ? values[i] : i;
            boolean active = value == selected;
            chip.setTextColor(active ? Theme.accent() : Theme.inkSecondary());
            chip.setBackground(Design.roundRect(
                    active ? Theme.accentSoft(0x2E) : 0x00000000, Ui.px(15)));
        }
    }
}
