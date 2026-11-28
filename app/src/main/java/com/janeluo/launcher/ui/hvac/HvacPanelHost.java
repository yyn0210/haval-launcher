package com.janeluo.launcher.ui.hvac;

import android.content.Context;

/**
 * 完整空调面板（{@link HvacPanelView}）的宿主。
 *
 * 面板同时被桌面浮层（HomeActivity）和底部上滑呼出的系统浮层使用，
 * 因此把「关闭 / Toast / 打开原车空调设置」从 Activity 上解耦出来。
 */
public interface HvacPanelHost {
    /** 构建面板视图与取字符串用的 Context（Activity 或常驻服务上下文）。 */
    Context context();

    /** 收起面板（桌内 = 关闭浮层；浮出态 = 只收面板、保留 Dock）。 */
    void onClosePanel();

    void onToast(String text);

    /** 打开原车空调设置（com.gwm.app.hvac）；由宿主负责先收起自身浮层。 */
    void onOpenHvacSettings();
}
