package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.WindowManager;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 系统级语音悬浮窗控制器（2026-11-21）。
 *
 * 由常驻 {@link com.janeluo.launcher.service.LauncherService} 创建，窗口类型按
 * TYPE_APPLICATION_OVERLAY → TYPE_PHONE → TYPE_SYSTEM_ALERT 回退；卡片态全屏可聚焦，
 * 胶囊态缩成顶部 WRAP_CONTENT 小窗，避免整屏吞触摸。
 *
 * 视图本身不再订阅 EventCenter；控制器是唯一入口，保证窗口形态与状态一致。
 */
public final class VoiceOverlayWindow implements EventCenter.EventInterface {
    private static final int[] TYPES = {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
    };

    private final Context app;
    private final WindowManager wm;
    private VoiceOverlay view;
    private boolean attached;
    private boolean visible;
    private boolean cardMode;
    private boolean fading;
    private int visibilityGen;
    private int windowType;
    /** 创建视图时的主题；VoicePalette 在构造时取色，主题变了要重建视图。 */
    private int themeMode = Integer.MIN_VALUE;

    public VoiceOverlayWindow(Context c) {
        app = c.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    public void attach() {
        EventCenter.register(this);
        VoiceProbe.log("悬浮窗", "控制器已注册（等待唤醒）");
    }

    public void detach() {
        EventCenter.unregister(this);
        removeWindow();
    }

    public boolean isAttached() { return attached; }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.VOICE_STATE, EventConstant.VOICE_LEVEL, EventConstant.VOICE_VISIBLE};
    }

    @Override public void onReceive(EventCenter.Event e) {
        VoiceAssistant va = VoiceAssistant.get();
        if (e.id == EventConstant.VOICE_LEVEL) {
            if (view != null && e.data instanceof Float) view.setLevel((Float) e.data);
            return;
        }
        if (e.id == EventConstant.VOICE_VISIBLE) {
            boolean show = Boolean.TRUE.equals(e.data);
            visible = show;
            if (show) {
                visibilityGen++;
                fading = false;
                showCard();
            } else if (view == null || !attached) {
                removeWindow();
            } else {
                final int gen = ++visibilityGen;
                fading = true;
                if (cardMode) {
                    view.animateCardOut(() -> {
                        if (gen != visibilityGen) return;
                        fading = false;
                        if (va.state().capsuleHold) showCapsule();
                        else removeWindow();
                    });
                } else {
                    view.animateCapsuleOut(() -> {
                        if (gen != visibilityGen) return;
                        fading = false;
                        removeWindow();
                    });
                }
            }
            return;
        }
        if (e.id == EventConstant.VOICE_STATE) {
            // 主题切换后重建视图：TextView 的颜色/背景在构造时固化，不重建会保留旧主题
            if (view != null && themeMode != Theme.mode()) {
                boolean wasVisible = visible;
                boolean wasCard = cardMode;
                removeWindow();
                view = null;
                if (wasVisible) {
                    if (wasCard) showCard();
                    else showCapsule();
                } else if (va.state().capsuleHold) {
                    showCapsule();
                }
                return;
            }
            if (view != null) view.render(va.state());
            if (!visible && !fading) {
                if (va.state().capsuleHold) showCapsule();
                else if (attached) removeWindow();
            }
        }
    }

    /** 卡片态：全屏透明、可聚焦、卡外点击关闭。 */
    private void showCard() {
        if (!ensureAttached(true)) return;
        cardMode = true;
        view.setVisibility(android.view.View.VISIBLE);
        view.enterCardMode();
        view.render(VoiceAssistant.get().state());
        VoiceProbe.log("悬浮窗", "卡片展开 type=" + windowType);
    }

    /** 胶囊态：顶部小窗、不抢焦点、不拦截其他区域。 */
    private void showCapsule() {
        if (!ensureAttached(false)) return;
        cardMode = false;
        view.setVisibility(android.view.View.VISIBLE);
        view.enterCapsuleMode();
        view.render(VoiceAssistant.get().state());
    }

    private boolean ensureAttached(boolean wantCard) {
        if (wm == null) {
            VoiceProbe.log("悬浮窗", "WindowManager 不可用");
            return false;
        }
        if (view != null && themeMode != Theme.mode()) {
            removeWindow();
            view = null;
        }
        if (attached && cardMode == wantCard) return true;
        if (attached) removeWindow();

        if (view == null) {
            view = new VoiceOverlay(app);
            themeMode = Theme.mode();
        }
        // 每次切换形态都重新添加窗口：移除后下方应用能拿回焦点，胶囊态也不会残留全屏焦点
        for (int type : TYPES) {
            WindowManager.LayoutParams lp = params(type, wantCard);
            try {
                wm.addView(view, lp);
                attached = true;
                windowType = type;
                cardMode = wantCard;
                if (wantCard) {
                    view.setFocusableInTouchMode(true);
                    view.requestFocus();
                }
                VoiceProbe.log("悬浮窗", "窗口添加 type=" + type + " card=" + wantCard);
                return true;
            } catch (Throwable t) {
                VoiceProbe.log("悬浮窗", "type=" + type + " 被拒绝: " + t);
            }
        }
        attached = false;
        VoiceProbe.log("悬浮窗", "所有窗口类型均不可用（需要 SYSTEM_ALERT_WINDOW/INTERNAL_SYSTEM_WINDOW）");
        return false;
    }

    private WindowManager.LayoutParams params(int type, boolean card) {
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (!card) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                card ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
                card ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
                type, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = card ? (Gravity.TOP | Gravity.START)
                : (Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        if (!card) {
            // TYPE_APPLICATION_OVERLAY 在系统状态栏之下：部分应用状态栏不透明，
            // 胶囊留在 y=10 会被整条盖住。胶囊态下移到状态栏下方，保证跨应用可见。
            lp.y = Math.max(com.janeluo.launcher.util.SystemPanel.statusBarHeight(app),
                    com.janeluo.launcher.util.Ui.px(40));
        }
        lp.setTitle("H6VoiceOverlay");
        return lp;
    }

    private void removeWindow() {
        if (!attached || view == null) {
            attached = false;
            return;
        }
        fading = false;
        view.cardView().animate().cancel();
        view.capsuleView().animate().cancel();
        try {
            wm.removeViewImmediate(view);
            VoiceProbe.log("悬浮窗", "窗口已移除");
        } catch (Throwable t) {
            VoiceProbe.log("悬浮窗", "移除失败: " + t);
        }
        attached = false;
    }
}
