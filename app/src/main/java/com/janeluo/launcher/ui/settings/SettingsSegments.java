package com.janeluo.launcher.ui.settings;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 设置页内联分段控件（2026-11-21 设置页重构）。
 *
 * 主题/通知栏这类可枚举值不再点开 {@code GlassDialog} 菜单：直接铺成 2–3 段，
 * 当前值一屏可见。选中态用实心 accent（比控制中心的 accentSoft 更强调「当前值」），
 * 段高 48、整轨 56；选中切换带 120ms 底色/文字过渡，避免「啪」一下切换。
 */
public class SettingsSegments extends LinearLayout {
    public interface OnSelect { void onSelect(int value); }

    private static final int ANIM_MS = 120;

    private static final class Seg {
        TextView view;
        int value;
        int bg;
        int fg;
        ValueAnimator animator;
    }

    private final List<Seg> segments = new ArrayList<>();
    private int selected = Integer.MIN_VALUE;
    private OnSelect listener;

    public SettingsSegments(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.px(4), Ui.px(4), Ui.px(4), Ui.px(4));
        setMinimumHeight(Ui.touch(56, 48));
        setBackground(Design.roundRect(Theme.chipBg(), Ui.px(16)));
    }

    public void setOnSelect(OnSelect l) { listener = l; }

    public void setOptions(String[] labels, int[] optionValues) {
        removeAllViews();
        segments.clear();
        int[] values = optionValues == null ? new int[0] : optionValues;
        if (labels == null) return;
        for (int i = 0; i < labels.length; i++) {
            final int value = i < values.length ? values[i] : i;
            TextView tv = new TextView(getContext());
            tv.setText(labels[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(1);
            Design.label(tv, Design.T_LABEL, Theme.inkSecondary());
            // 140 设计 px：18px 字号下「系统通知栏」5 个汉字 90px + 左右内边距 32px 仍有余量，
            // 避免 maxLines=1 把末字裁掉（2026-11-21 实机截图发现的裁字回归）
            tv.setMinimumWidth(Ui.px(140));
            tv.setMinimumHeight(Ui.touch(48, 48));
            tv.setPadding(Ui.px(16), 0, Ui.px(16), 0);
            tv.setOnClickListener(v -> {
                Design.tick(v);
                if (listener != null) listener.onSelect(value);
            });
            Design.press(tv, 0.96f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.touch(48, 48), 1f);
            if (i > 0) lp.leftMargin = Ui.px(4);
            addView(tv, lp);

            Seg seg = new Seg();
            seg.view = tv;
            seg.value = value;
            seg.bg = 0x00000000;
            seg.fg = Theme.inkSecondary();
            segments.add(seg);
            paint(seg, false);
        }
    }

    public void setSelected(int value) {
        if (selected == value) return;
        selected = value;
        for (Seg seg : segments) paint(seg, isAttachedToWindow());
    }

    /** 选中态底色/文字 120ms 过渡；首帧与离屏时直接落位。 */
    private void paint(final Seg seg, boolean animate) {
        final boolean active = seg.value == selected;
        final int targetBg = active ? Theme.accent() : 0x00000000;
        final int targetFg = active ? Theme.accentInk() : Theme.inkSecondary();
        seg.view.setTypeface(active ? Design.medium() : Design.regular());

        if (seg.animator != null) { seg.animator.cancel(); seg.animator = null; }
        if (!animate || (seg.bg == targetBg && seg.fg == targetFg)) {
            seg.bg = targetBg;
            seg.fg = targetFg;
            applyColors(seg, targetBg, targetFg);
            return;
        }

        final int fromBg = seg.bg;
        final int fromFg = seg.fg;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f).setDuration(ANIM_MS);
        anim.setInterpolator(Design.easeOut());
        anim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            applyColors(seg,
                    Color.argb(
                            (int) (Color.alpha(fromBg) + (Color.alpha(targetBg) - Color.alpha(fromBg)) * f),
                            (int) (Color.red(fromBg) + (Color.red(targetBg) - Color.red(fromBg)) * f),
                            (int) (Color.green(fromBg) + (Color.green(targetBg) - Color.green(fromBg)) * f),
                            (int) (Color.blue(fromBg) + (Color.blue(targetBg) - Color.blue(fromBg)) * f)),
                    Color.argb(
                            (int) (Color.alpha(fromFg) + (Color.alpha(targetFg) - Color.alpha(fromFg)) * f),
                            (int) (Color.red(fromFg) + (Color.red(targetFg) - Color.red(fromFg)) * f),
                            (int) (Color.green(fromFg) + (Color.green(targetFg) - Color.green(fromFg)) * f),
                            (int) (Color.blue(fromFg) + (Color.blue(targetFg) - Color.blue(fromFg)) * f)));
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                seg.bg = targetBg;
                seg.fg = targetFg;
                applyColors(seg, targetBg, targetFg);
            }
        });
        seg.animator = anim;
        anim.start();
    }

    private void applyColors(Seg seg, int bg, int fg) {
        seg.view.setTextColor(fg);
        seg.view.setBackground(Design.roundRect(bg, Ui.px(12)));
    }
}
