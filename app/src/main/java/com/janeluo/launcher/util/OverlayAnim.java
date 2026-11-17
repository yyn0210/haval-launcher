package com.janeluo.launcher.util;

import android.view.View;

/**
 * 浮层进出场动效（2026-11-09 交互打磨）：
 * 抽屉/画廊/控制中心统一 260ms 上滑淡入、180ms 下沉淡出；
 * 设置菜单等小面板只用淡入，避免整块遮罩跟着位移。
 */
public final class OverlayAnim {
    /** 浮层自定义退场（控制中心等需要「面板上滑 + 遮罩淡出」而非整体位移）。 */
    public interface Transition {
        void animateOut(Runnable end);
    }

    public static void in(View v) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationY(Ui.px(26));
        v.animate().alpha(1f).translationY(0f)
                .setDuration(Design.DUR_BASE)
                .setInterpolator(Design.easeOut())
                .start();
    }

    public static void out(View v) {
        out(v, null);
    }

    public static void out(View v, Runnable end) {
        if (v == null) { if (end != null) end.run(); return; }
        v.animate().alpha(0f).translationY(Ui.px(18))
                .setDuration(180)
                .setInterpolator(Design.easeOut())
                .withEndAction(() -> {
                    v.setTranslationY(0f);
                    v.setAlpha(1f);
                    if (end != null) end.run();
                })
                .start();
    }

    public static void fadeIn(View v) {
        if (v == null) return;
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(220).setInterpolator(Design.easeOut()).start();
    }

    public static void fadeOut(View v, Runnable end) {
        if (v == null) { if (end != null) end.run(); return; }
        v.animate().alpha(0f).setDuration(160).setInterpolator(Design.easeOut())
                .withEndAction(() -> {
                    v.setAlpha(1f);
                    if (end != null) end.run();
                })
                .start();
    }

    private OverlayAnim() {}
}
