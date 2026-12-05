package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.WindowManager;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.voice.VoiceAssistant;
import com.janeluo.launcher.voice.VoiceProbe;

/**
 * 系统级语音悬浮窗控制器（2026-12-05：三形态）。
 *
 * 由常驻 {@link com.janeluo.launcher.service.LauncherService} 创建，窗口类型按
 * TYPE_APPLICATION_OVERLAY → TYPE_PHONE → TYPE_SYSTEM_ALERT 回退。
 * 窗口尺寸随 {@link VoiceState#form} 切换：
 *  - 全屏：MATCH_PARENT，可聚焦（BACK 收起到卡片）；
 *  - 卡片：MATCH_PARENT 透明窗口（卡外点击关闭），卡片视图自身定位到右侧；
 *  - 胶囊：顶部 WRAP_CONTENT 小窗，不抢焦点、不拦截其他区域。
 *
 * 视图本身不订阅 EventCenter；控制器是唯一入口，保证窗口形态与状态一致。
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
    private int form = VoiceState.FORM_CARD;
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
        return new int[]{EventConstant.VOICE_STATE, EventConstant.VOICE_LEVEL,
                EventConstant.VOICE_VISIBLE, EventConstant.VOICE_MOTION};
    }

    @Override public void onReceive(EventCenter.Event e) {
        VoiceAssistant va = VoiceAssistant.get();
        if (e.id == EventConstant.VOICE_MOTION) {
            if (view != null) view.refreshMotionPrefs();
            return;
        }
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
                showForm(va.state().form);
            } else if (view == null || !attached) {
                removeWindow();
            } else {
                final int gen = ++visibilityGen;
                fading = true;
                if (form == VoiceState.FORM_FULL) {
                    view.animateFullOut(() -> {
                        if (gen != visibilityGen) return;
                        fading = false;
                        if (va.state().capsuleHold) showForm(VoiceState.FORM_CAPSULE);
                        else removeWindow();
                    });
                } else if (form == VoiceState.FORM_CARD) {
                    view.animateCardOut(() -> {
                        if (gen != visibilityGen) return;
                        fading = false;
                        if (va.state().capsuleHold) showForm(VoiceState.FORM_CAPSULE);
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
                int wasForm = form;
                boolean wasVisible = visible;
                removeWindow();
                view = null;
                if (wasVisible) showForm(wasForm);
                else if (va.state().capsuleHold) showForm(VoiceState.FORM_CAPSULE);
                return;
            }
            int want = normalizeForm(va.state().form);
            if (want != form) {
                showForm(want);
                return;
            }
            if (view != null) view.render(va.state());
            if (!visible && !fading) {
                if (va.state().capsuleHold) showForm(VoiceState.FORM_CAPSULE);
                else if (attached) removeWindow();
            }
        }
    }

    private static int normalizeForm(int f) {
        return f == VoiceState.FORM_FULL || f == VoiceState.FORM_CAPSULE
                ? f : VoiceState.FORM_CARD;
    }

    /** 按形态挂窗并触发布局动画。 */
    private void showForm(int wantForm) {
        int f = normalizeForm(wantForm);
        if (!ensureAttached(f)) return;
        form = f;
        if (view == null) return;
        view.setVisibility(android.view.View.VISIBLE);
        switch (f) {
            case VoiceState.FORM_CAPSULE:
                view.enterCapsuleMode();
                break;
            case VoiceState.FORM_FULL:
                view.enterFullMode();
                break;
            default:
                view.enterCardMode();
                break;
        }
        view.render(VoiceAssistant.get().state());
        VoiceProbe.log("悬浮窗", "形态=" + f + " type=" + windowType);
    }

    private boolean ensureAttached(int wantForm) {
        if (wm == null) {
            VoiceProbe.log("悬浮窗", "WindowManager 不可用");
            return false;
        }
        if (view != null && themeMode != Theme.mode()) {
            removeWindow();
            view = null;
        }
        if (attached && form == wantForm) return true;
        if (attached) removeWindow();

        if (view == null) {
            view = new VoiceOverlay(app);
            themeMode = Theme.mode();
        }
        // 每次切换形态都重新添加窗口：移除后下方应用能拿回焦点，胶囊态也不会残留全屏焦点
        for (int type : TYPES) {
            WindowManager.LayoutParams lp = params(type, wantForm);
            try {
                wm.addView(view, lp);
                attached = true;
                windowType = type;
                form = wantForm;
                if (wantForm != VoiceState.FORM_CAPSULE) {
                    view.setFocusableInTouchMode(true);
                    view.requestFocus();
                }
                VoiceProbe.log("悬浮窗", "窗口添加 type=" + type + " form=" + wantForm);
                return true;
            } catch (Throwable t) {
                VoiceProbe.log("悬浮窗", "type=" + type + " 被拒绝: " + t);
            }
        }
        attached = false;
        VoiceProbe.log("悬浮窗", "所有窗口类型均不可用（需要 SYSTEM_ALERT_WINDOW/INTERNAL_SYSTEM_WINDOW）");
        return false;
    }

    private WindowManager.LayoutParams params(int type, int f) {
        boolean capsule = f == VoiceState.FORM_CAPSULE;
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (capsule) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                capsule ? WindowManager.LayoutParams.WRAP_CONTENT : WindowManager.LayoutParams.MATCH_PARENT,
                capsule ? WindowManager.LayoutParams.WRAP_CONTENT : WindowManager.LayoutParams.MATCH_PARENT,
                type, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = capsule ? (Gravity.TOP | Gravity.CENTER_HORIZONTAL)
                : (Gravity.TOP | Gravity.START);
        if (capsule) {
            // 部分应用状态栏不透明，胶囊留在 y=52 会被盖住；与真实状态栏取大。
            lp.y = Math.max(com.janeluo.launcher.util.SystemPanel.statusBarHeight(app),
                    Ui.px(VoiceTokens.CAPSULE_TOP));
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
        view.panelView().animate().cancel();
        view.capsuleView().animate().cancel();
        view.fullView().stop();
        try {
            wm.removeViewImmediate(view);
            VoiceProbe.log("悬浮窗", "窗口已移除");
        } catch (Throwable t) {
            VoiceProbe.log("悬浮窗", "移除失败: " + t);
        }
        attached = false;
    }
}
