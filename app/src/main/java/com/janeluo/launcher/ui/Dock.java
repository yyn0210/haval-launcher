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
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 底部 Dock（2026-11-06 重构）：两个悬浮玻璃岛，而不是一条通栏任务栏。
 *
 * 左岛 = 桌面操作（应用/语音/编辑/设置 + 页码），右岛 = 车辆控制（主副驾温度/风量/循环/空调）。
 * 中间留出壁纸，视觉上把「内容」和「车控」分开；岛屿圆角 28、72 高内容、底部 6px 悬浮。
 */
public class Dock extends FrameLayout implements EventCenter.EventInterface {
    public static final int HEIGHT = 96, ISLAND_H = 84;

    private final HvacQuickBar hvacBar;
    private final PageIndicator indicator;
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
        alp.leftMargin = Ui.px(40);
        alp.bottomMargin = Ui.px(6);
        addView(appIsland, alp);

        // 主流座舱底部固定核心入口：主页 / 导航 / 音乐 / 应用；编辑收进长按与设置菜单
        appIsland.addView(item(c, Icons.HOME, "主页", v -> home.goHome()));
        appIsland.addView(item(c, Icons.NAV, "导航", v -> home.openNavi()));
        appIsland.addView(item(c, Icons.MUSIC, "音乐", v -> home.openMusic()));
        appIsland.addView(item(c, Icons.APPS, "应用", v -> home.showAllApps()));
        appIsland.addView(item(c, Icons.MIC, "语音", v -> sendVoiceClick()));
        appIsland.addView(item(c, Icons.SETTINGS, "设置", v -> home.showSettingsMenu()));

        indicator = new PageIndicator(c);
        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(64));
        indLp.leftMargin = Ui.px(4);
        appIsland.addView(indicator, indLp);

        LinearLayout climateIsland = new LinearLayout(c);
        climateIsland.setOrientation(LinearLayout.HORIZONTAL);
        climateIsland.setGravity(Gravity.CENTER_VERTICAL);
        climateIsland.setPadding(Ui.px(8), 0, Ui.px(10), 0);
        climateIsland.setBackground(new SurfaceDrawable(Theme.LEVEL_DOCK, Ui.px(28)));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(ISLAND_H), Gravity.BOTTOM | Gravity.END);
        clp.rightMargin = Ui.px(40);
        clp.bottomMargin = Ui.px(6);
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
    private FrameLayout item(Context c, String icon, String label, OnClickListener l) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        IconView i = new IconView(c);
        i.icon(icon).stroke(1.7f).color(Theme.ink());
        box.addView(i, new LinearLayout.LayoutParams(Ui.px(26), Ui.px(26)));
        TextView t = new TextView(c);
        t.setText(label);
        Design.label(t, 14f, Theme.inkSecondary());
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.px(5);
        box.addView(t, tlp);
        icons.add(i);
        labels.add(t);

        FrameLayout click = new FrameLayout(c);
        click.setMinimumWidth(Ui.px(72));
        click.setMinimumHeight(Ui.px(72));
        click.addView(box, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        click.setOnClickListener(l);
        Design.press(click, 0.92f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(84), Ui.px(72));
        click.setLayoutParams(lp);
        return click;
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
