package com.janeluo.launcher.ui.dock;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.ui.hvac.HvacQuickBar;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.LocalStats;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 底部控制栏（2026-11-28，h6-dock-pullup 抽取）：两个悬浮玻璃岛，而不是一条通栏任务栏。
 *
 * 左岛 = 桌面操作（语音/主页/导航/音乐/应用/设置，尾随槽位可放桌面的页码指示器），
 * 右岛 = 车辆控制（主副驾温度/风量/循环/风向/自动/空调）。桌内 Dock 与系统级
 * 上滑呼出的浮出 Dock 共用本视图，保证两处视觉与点击行为完全一致。
 *
 * 岛高 80、底部 12、左右 50 与网格同轴；窗口高 96。
 */
public class DockBarView extends FrameLayout implements EventCenter.EventInterface {
    public static final int HEIGHT = 96, ISLAND_H = 80;

    /** 宿主动作：桌内转 HomeActivity，浮出态转系统浮层控制器。 */
    public interface Host {
        void onVoice();
        void onHome();
        void onNavi();
        void onMusic();
        void onApps();
        void onSettings();
        void onHvacPanel();
    }

    private final Host host;
    private final LinearLayout appIsland;
    private final HvacQuickBar hvacBar;
    private View voiceItem;
    private final List<IconView> icons = new ArrayList<>();
    private final List<TextView> labels = new ArrayList<>();

    public DockBarView(Context c, Host host) {
        super(c);
        this.host = host;
        setClipChildren(false);

        appIsland = new LinearLayout(c);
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
        voiceItem = item(c, Icons.MIC, "语音", "dock_voice", v -> host.onVoice());
        appIsland.addView(voiceItem);
        appIsland.addView(item(c, Icons.HOME, "主页", "dock_home", v -> host.onHome()));
        appIsland.addView(item(c, Icons.NAV, "导航", "dock_nav", v -> host.onNavi()));
        appIsland.addView(item(c, Icons.MUSIC, "音乐", "dock_music", v -> host.onMusic()));
        appIsland.addView(item(c, Icons.APPS, "应用", "dock_apps", v -> host.onApps()));
        appIsland.addView(item(c, Icons.SETTINGS, "设置", "dock_settings", v -> host.onSettings()));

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
        hvacBar.setPanelOpener(host::onHvacPanel);
        climateIsland.addView(hvacBar, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(72)));
    }

    /** 在左岛末尾追加桌内专用元素（页码指示器）；浮出态不调用。 */
    public void addTrailing(View v, LinearLayout.LayoutParams lp) {
        appIsland.addView(v, lp);
    }

    public HvacQuickBar hvacBar() { return hvacBar; }

    /** 屏幕入口开关变化后刷新语音按钮可见性（设置页/回前台时调用）。 */
    public void refreshVoiceEntry() {
        if (voiceItem == null) return;
        boolean on = new com.janeluo.launcher.voice.VoiceConfig(getContext()).screenEntry();
        voiceItem.setVisibility(on ? VISIBLE : GONE);
    }

    /** 主题刷新：岛屿表面与图标/文字颜色；子类可追加自己的元素（页码等）。 */
    protected void onThemeRefreshed() {}

    public final void refreshTheme() {
        refreshSurfaces(this);
        for (IconView i : icons) i.color(Theme.ink());
        for (TextView l : labels) l.setTextColor(Theme.inkSecondary());
        onThemeRefreshed();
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

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.EVENT_THEME_CHANGE, EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(EventCenter.Event event) { refreshTheme(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        refreshVoiceEntry();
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
}
