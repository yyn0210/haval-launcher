package com.janeluo.launcher.ui;

import android.content.Context;
import android.widget.LinearLayout;

import com.janeluo.launcher.ui.dock.DockBarView;
import com.janeluo.launcher.util.Ui;

/**
 * 底部 Dock（2026-11-06 重构；2026-11-28 抽取为 {@link DockBarView}）。
 *
 * 左岛 = 桌面操作（主页/导航/音乐/应用/设置 + 页码），右岛 = 车辆控制
 * （主副驾温度/风量/循环/风向/空调）。语音入口按用户要求移除，仍可由方向盘/系统语音唤起。
 * 中间留出壁纸，视觉上把「内容」和「车控」分开；岛高 80、底部 12、左右 50 与网格同轴。
 *
 * 浮出 Dock（系统级上滑呼出）使用同一个 {@link DockBarView}，本类只负责桌内行为
 * 与页码指示器。
 */
public class Dock extends DockBarView {
    private final PageIndicator indicator;

    public Dock(Context c, HomeActivity home) {
        super(c, new Host() {
            @Override public void onVoice() {
                com.janeluo.launcher.voice.VoiceAssistant.get().wakeFromScreen();
            }
            @Override public void onHome() { home.goHome(); }
            @Override public void onNavi() { home.openNavi(); }
            @Override public void onMusic() { home.openMusic(); }
            @Override public void onApps() { home.showAllApps(); }
            @Override public void onSettings() { home.showSettingsMenu(); }
            @Override public void onHvacPanel() { home.showHvacPanel(); }
        });

        indicator = new PageIndicator(c);
        LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(72));
        indLp.leftMargin = Ui.px(8);
        addTrailing(indicator, indLp);
    }

    /** 页指示器（Dock 左岛，同步 Workspace 当前页） */
    public PageIndicator pageIndicator() { return indicator; }

    @Override protected void onThemeRefreshed() {
        if (indicator != null) indicator.refreshColors();
    }
}
