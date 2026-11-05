package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.ui.hvac.HvacQuickBar;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * Dock（page-design §4 P1，2026-11-05 底栏压缩修订）：
 * 高 96，栏体 72 垂直居中（无英文键标注行）；栏体内左起 [应用][语音][编辑][设置]，
 * 右侧空调快捷条（−/24.0°/＋ … 循环）+ [❄ 空调] + 页指示器；无左侧栏。
 * 底色 dockBg token；点击目标 ≥72px。
 */
public class Dock extends FrameLayout implements com.janeluo.launcher.data.EventCenter.EventInterface {
    public static final int HEIGHT = 96, BAR_H = 72;
    private final HvacQuickBar hvacBar;
    private final LinearLayout row;
    private final PageIndicator indicator;
    private final java.util.List<TextView> icons = new java.util.ArrayList<>();
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();
    private FrameLayout editEntry;

    public Dock(Context c, HomeActivity home) {
        super(c);
        applyDockBg();

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL);
        addView(col, colLp);

        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int sidePad = Ui.px(48);
        row.setPadding(sidePad, 0, sidePad, 0);
        col.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(BAR_H)));

        FrameLayout drawer = iconText(c, "⊞", "应用");
        drawer.setOnClickListener(v -> home.showAllApps());
        row.addView(drawer);

        FrameLayout voice = iconText(c, "◉", "语音");
        voice.setOnClickListener(v -> sendVoiceClick());
        row.addView(voice);

        FrameLayout edit = iconText(c, "✎", "编辑");
        edit.setOnClickListener(v -> home.toggleEdit());
        editEntry = edit;
        row.addView(edit);

        FrameLayout more = iconText(c, "⋯", "设置");
        more.setOnClickListener(v -> home.showSettingsMenu());
        row.addView(more);

        // 图标组与空调簇之间弹性留白（空调簇+指示器右对齐）
        View spacer = new View(c);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        hvacBar = new HvacQuickBar(c);
        LinearLayout.LayoutParams hvacLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(BAR_H));
        hvacLp.setMargins(Ui.px(16), 0, Ui.px(8), 0);
        row.addView(hvacBar, hvacLp);

        FrameLayout ac = iconText(c, "❄", "空调");
        ac.setOnClickListener(v -> home.showHvacPanel());
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(BAR_H));
        acLp.setMargins(Ui.px(8), 0, Ui.px(8), 0);
        row.addView(ac, acLp);

        indicator = new PageIndicator(c);
        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(BAR_H));
        indLp.setMargins(Ui.px(8), 0, Ui.px(4), 0);
        row.addView(indicator, indLp);

        com.janeluo.launcher.data.EventCenter.register(this);
    }

    /** 页指示器（Dock 内右侧，同步 Workspace 当前页） */
    public PageIndicator pageIndicator() { return indicator; }

    @Override public int[] getAcceptIds() {
        return new int[]{com.janeluo.launcher.data.EventConstant.EVENT_THEME_CHANGE,
                com.janeluo.launcher.data.EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(com.janeluo.launcher.data.EventCenter.Event event) {
        applyDockBg();
        for (TextView i : icons) i.setTextColor(Theme.textPrimary());
        for (TextView l : labels) l.setTextColor(Theme.textSecondary());
        if (indicator != null) indicator.refreshColors();
        applyDrivingLock();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyDrivingLock();
    }

    /** 行驶锁：编辑入口置灰（点击仍由 toggleEdit Toast 提示） */
    private void applyDrivingLock() {
        if (editEntry != null) {
            editEntry.setAlpha(com.janeluo.launcher.data.DataHub.get().drivingLocked() ? 0.38f : 1f);
        }
    }

    @Override protected void onDetachedFromWindow() {
        com.janeluo.launcher.data.EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }

    /** 图标+文字按钮容器（点击单元，热区 ≥72px） */
    private FrameLayout iconText(Context c, String icon, String label) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = Ui.px(4);
        box.setPadding(Ui.px(18), pad, Ui.px(18), pad);
        TextView i = new TextView(c);
        i.setText(icon);
        i.setTextSize(22 * Ui.scale);
        i.setTextColor(Theme.textPrimary());
        i.setGravity(Gravity.CENTER);
        i.setTypeface(Typeface.DEFAULT_BOLD);
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(Theme.T_SUB * Ui.scale);
        t.setTextColor(Theme.textSecondary());
        icons.add(i); labels.add(t);
        t.setGravity(Gravity.CENTER);
        box.addView(i); box.addView(t);
        FrameLayout click = new FrameLayout(c);
        click.setMinimumWidth(Ui.px(72));
        click.setMinimumHeight(Ui.px(72));
        click.addView(box, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return click;
    }

    /** Dock 底色（dockBg token，底部圆角不裁切） */
    private void applyDockBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Theme.dockBg());
        float r = Ui.px(24);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        setBackground(g);
    }

    public HvacQuickBar hvacBar() { return hvacBar; }

    private void sendVoiceClick() {
        try {
            getContext().sendBroadcast(new android.content.Intent("com.gwm.voice.action.DOCK_CLICK"));
            L.i("voice dock click sent");
        } catch (Throwable t) {
            L.e("voice click", t);
        }
    }
}
