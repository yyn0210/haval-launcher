package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.ui.hvac.HvacQuickBar;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 底部 Dock（2026-11-06 重构）：两个悬浮玻璃岛，而不是一条通栏任务栏。
 *
 * 左岛 = 桌面操作（主页/导航/音乐/应用/设置 + 页码），右岛 = 车辆控制
 * （主副驾温度/风量/循环/风向/空调）。语音入口按用户要求移除，仍可由方向盘/系统语音唤起。
 * 中间留出壁纸，视觉上把「内容」和「车控」分开；岛高 80、底部 12、左右 50 与网格同轴。
 */
public class Dock extends FrameLayout implements EventCenter.EventInterface {
    public static final int HEIGHT = 96, ISLAND_H = 80;

    private final HvacQuickBar hvacBar;
    private final PageIndicator indicator;
    private View voiceItem;
    private final java.util.List<IconView> icons = new java.util.ArrayList<>();
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();

    public Dock(Context c, HomeActivity home) {
        super(c);
        setClipChildren(false);

        LinearLayout appIsland = new LinearLayout(c);
        appIsland.setOrientation(LinearLayout.HORIZONTAL);
        appIsland.setGravity(Gravity.CENTER_VERTICAL);
        appIsland.setPadding(Ui.px(10), 0, Ui.px(8), 0);
        appIsland.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(28)));
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(ISLAND_H), Gravity.BOTTOM | Gravity.START);
        alp.leftMargin = Ui.px(50);
        alp.bottomMargin = Ui.px(12);
        addView(appIsland, alp);

        // 主流座舱底部固定核心入口：语音 / 主页 / 导航 / 音乐 / 应用 / 设置。
        // 语音入口可在「语音助手设置 → 屏幕入口」关闭（只隐藏入口，不影响方向盘与语音唤醒）。
        voiceItem = item(c, Icons.MIC, "语音", "dock_voice",
                v -> com.janeluo.launcher.voice.VoiceAssistant.get().wakeFromScreen());
        appIsland.addView(voiceItem);
        appIsland.addView(item(c, Icons.HOME, "主页", "dock_home", v -> home.goHome()));
        appIsland.addView(item(c, Icons.NAV, "导航", "dock_nav", v -> home.openNavi()));
        appIsland.addView(item(c, Icons.MUSIC, "音乐", "dock_music", v -> home.openMusic()));
        appIsland.addView(item(c, Icons.APPS, "应用", "dock_apps", v -> home.showAllApps()));
        appIsland.addView(item(c, Icons.SETTINGS, "设置", "dock_settings", v -> home.showSettingsMenu()));

        indicator = new PageIndicator(c);
        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(72));
        indLp.leftMargin = Ui.px(8);
        appIsland.addView(indicator, indLp);

        LinearLayout climateIsland = new LinearLayout(c);
        climateIsland.setOrientation(LinearLayout.HORIZONTAL);
        climateIsland.setGravity(Gravity.CENTER_VERTICAL);
        climateIsland.setPadding(Ui.px(8), 0, Ui.px(10), 0);
        climateIsland.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(28)));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(ISLAND_H), Gravity.BOTTOM | Gravity.END);
        clp.rightMargin = Ui.px(50);
        clp.bottomMargin = Ui.px(12);
        addView(climateIsland, clp);

        hvacBar = new HvacQuickBar(c);
        climateIsland.addView(hvacBar, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(72)));

        EventCenter.register(this);
    }

    /** 页指示器（Dock 左岛，同步 Workspace 当前页） */
    public PageIndicator pageIndicator() { return indicator; }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.EVENT_THEME_CHANGE, EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(EventCenter.Event event) {
        // 岛屿表面与图标颜色随主题（两个岛都是本 View 的子树）
        refreshSurfaces(this);
        for (IconView i : icons) i.color(Theme.ink());
        for (TextView l : labels) l.setTextColor(Theme.inkSecondary());
        if (indicator != null) indicator.refreshColors();
    }

    private void refreshSurfaces(View v) {
        if (v.getBackground() instanceof SurfaceDrawable) {
            v.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(28)));
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) refreshSurfaces(g.getChildAt(i));
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }

    /** 图标 + 文字按钮（84×72，热区≥72）。 */
    private FrameLayout item(Context c, String icon, String label, String statsKey, OnClickListener l) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        IconView i = new IconView(c);
        i.icon(icon).stroke(1.7f).color(Theme.ink());
        box.addView(i, new LinearLayout.LayoutParams(Ui.px(28), Ui.px(28)));
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, Design.T_LABEL, Theme.inkSecondary());
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.px(5);
        box.addView(t, tlp);
        icons.add(i);
        labels.add(t);

        FrameLayout click = new FrameLayout(c);
        click.setMinimumWidth(Ui.dp(48));
        click.setMinimumHeight(Ui.dp(48));
        click.addView(box, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        click.setOnClickListener(v -> {
            Design.tick(v);
            LocalStats.bump(getContext(), statsKey);
            l.onClick(v);
        });
        Design.press(click, 0.94f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(84), Ui.px(80));
        click.setLayoutParams(lp);
        return click;
    }

    public HvacQuickBar hvacBar() { return hvacBar; }

    /** 屏幕入口开关变化后刷新语音按钮可见性（设置页/回前台时调用）。 */
    public void refreshVoiceEntry() {
        if (voiceItem == null) return;
        boolean on = new com.janeluo.launcher.voice.VoiceConfig(getContext()).screenEntry();
        voiceItem.setVisibility(on ? VISIBLE : GONE);
    }
}
