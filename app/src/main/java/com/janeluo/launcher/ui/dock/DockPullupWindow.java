package com.janeluo.launcher.ui.dock;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.ui.hvac.HvacPanelHost;
import com.janeluo.launcher.ui.hvac.HvacPanelView;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.Ui;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 底部上滑呼出 Dock（2026-11-28，h6-dock-pullup）。
 *
 * 由常驻 {@link com.janeluo.launcher.service.LauncherService} 持有，三类系统级窗口：
 * 1) 热区窗口：高 24 设计像素的透明条，贴屏幕底部，只识别「上滑 ≥48 且竖向为主」；
 * 2) Dock 窗口：高 96 设计像素，滑入 {@link DockBarView}（与桌内同一组件）；
 * 3) 空调面板窗口：底栏以上区域，复用 {@link HvacPanelView}，只在点「空调」时添加。
 *
 * 生效条件与悬浮球一致：总开关开 + 亮屏 + 本桌面不在前台；回桌面、熄屏、关开关立即撤销。
 * 浮出后按设置时长空闲计时，Dock 内任意触控重置，按住期间不隐藏。
 *
 * 几何：应用区原点可能不是 (0,0)（实车左侧 systemui 侧栏使 WMS 把 overlay 帧整体平移），
 * 窗口统一按「请求坐标 = 屏幕坐标 − 原点」定位，并在添加后实测校准；Dock 内容再让出
 * 原点宽度，避免盖到左侧系统栏。
 */
public final class DockPullupWindow implements EventCenter.EventInterface {
    private static final int[] TYPES = {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
    };
    /** 热区高度（设计像素）：屏幕最底部一条，只用于识别上滑。 */
    private static final float STRIP_H = 24f;
    /** 触发阈值：竖向位移 ≥48 设计像素且大于横向位移。 */
    private static final float SWIPE_MIN = 48f;
    private static final long SHOW_MS = 220L;
    private static final long HIDE_MS = 180L;
    private static final long POLL_MS = 500L;

    private final Context app;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean started;
    private boolean screenOn = true;
    private boolean homeForeground = true;
    private boolean privileged;
    private boolean polling;

    private int realW, realH;
    private int originX, originY;

    // 热区
    private View stripView;
    private WindowManager.LayoutParams stripLp;
    private boolean stripAttached;
    private float downRawX, downRawY;
    private boolean swipeTriggered;

    // 浮出 Dock
    private TouchRoot dockRoot;
    private DockBarView dockBar;
    private WindowManager.LayoutParams dockLp;
    private boolean dockAttached;
    private boolean dockVisible;
    private boolean hiding;

    // 空调面板
    private TouchRoot panelRoot;
    private HvacPanelView panelView;
    private WindowManager.LayoutParams panelLp;
    private boolean panelAttached;
    private boolean panelVisible;

    // 空闲计时
    private boolean idlePending;
    private boolean touchDown;

    private String lastTopPkg;
    private Set<String> homeComponents;
    // 原点校准：同一请求坐标下连续 3 次读数一致才采纳；请求坐标一变立即丢弃旧帧读数
    private int calibReqX = Integer.MIN_VALUE, calibReqY = Integer.MIN_VALUE;
    private int pendingDx, pendingDy, pendingCount;

    private final Runnable idleRunnable = () -> {
        idlePending = false;
        L.i("dockPullup idle -> hide");
        hideDock(true);
    };

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (!started || !DataHub.get().dockPullupEnabled() || !screenOn) {
                polling = false;
                return;
            }
            if (privileged) {
                Boolean hf = topHomeState();
                if (hf != null) homeForeground = hf;
            }
            // 全屏应用会隐藏左侧系统栏，应用区原点动态变化：轮询期间持续校准热区窗口
            if (stripAttached && stripView != null) sampleOrigin(stripView);
            updateWindows();
            main.postDelayed(this, POLL_MS);
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) screenOn = false;
            else if (Intent.ACTION_SCREEN_ON.equals(action)) screenOn = true;
            else return;
            if (screenOn) startPolling();
            if (!screenOn) hideEverythingNow();
            else updateWindows();
        }
    };

    public DockPullupWindow(Context c) {
        app = c.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        privileged = android.os.Process.myUid() == 1000;
        loadRealSize();
    }

    /** 底部贴物理屏幕边缘：应用区高度可能小于真实屏高，不能只用 DisplayMetrics。 */
    private void loadRealSize() {
        try {
            android.graphics.Point p = new android.graphics.Point();
            wm.getDefaultDisplay().getRealSize(p);
            realW = p.x;
            realH = p.y;
        } catch (Throwable t) {
            L.w("dockPullup realSize: " + t);
        }
        if (realW <= 0 || realH <= 0) {
            android.util.DisplayMetrics dm = app.getResources().getDisplayMetrics();
            realW = dm.widthPixels;
            realH = dm.heightPixels;
        }
    }

    // ---------------- 生命周期 ----------------

    public void attach() {
        if (started) return;
        started = true;
        screenOn = isScreenOn();
        EventCenter.register(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        try {
            app.registerReceiver(screenReceiver, f);
        } catch (Throwable t) {
            L.e("dockPullup register screen receiver", t);
        }
        if (privileged) {
            Boolean hf = topHomeState();
            if (hf != null) homeForeground = hf;
        }
        startPolling();
        updateWindows();
        L.i("DockPullupWindow attached privileged=" + privileged
                + " real=" + realW + "x" + realH + " screenOn=" + screenOn
                + " home=" + homeForeground + " enabled=" + DataHub.get().dockPullupEnabled());
    }

    public void detach() {
        started = false;
        polling = false;
        cancelIdle();
        EventCenter.unregister(this);
        main.removeCallbacksAndMessages(null);
        try {
            app.unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {}
        removeStrip();
        removeDock();
        removePanel();
        dropViews();
        L.i("DockPullupWindow detached");
    }

    private void startPolling() {
        if (!started || polling) return;
        polling = true;
        main.post(pollRunnable);
    }

    // ---------------- 事件 ----------------

    @Override public int[] getAcceptIds() {
        return new int[]{
                EventConstant.EVENT_HOME_FOREGROUND,
                EventConstant.EVENT_DOCK_PULLUP_SETTINGS,
                EventConstant.EVENT_THEME_CHANGE
        };
    }

    @Override public void onReceive(EventCenter.Event e) {
        if (e.id == EventConstant.EVENT_HOME_FOREGROUND) {
            homeForeground = Boolean.TRUE.equals(e.data);
            if (!homeForeground) startPolling();
            updateWindows();
            return;
        }
        if (e.id == EventConstant.EVENT_DOCK_PULLUP_SETTINGS) {
            if (!DataHub.get().dockPullupEnabled()) {
                hideEverythingNow();
            } else {
                startPolling();
                updateWindows();
            }
            return;
        }
        if (e.id == EventConstant.EVENT_THEME_CHANGE) {
            if (dockBar != null) dockBar.refreshTheme();
            if (panelVisible) {
                removePanel();
                showPanel();
            }
        }
    }

    // ---------------- 显示判定 ----------------

    private boolean canOffer() {
        return started && DataHub.get().dockPullupEnabled()
                && screenOn && !homeForeground;
    }

    private void updateWindows() {
        if (!canOffer()) {
            removeStrip();
            if (panelVisible) closePanel(false);
            if (dockVisible || hiding) hideDock(false);
            return;
        }
        // Dock 显示/收起动画期间不重复布防热区，收起完成后由 updateWindows 重新布防
        if (dockVisible || hiding) return;
        ensureStrip();
    }

    /** 立即撤销全部浮层（回桌面/熄屏/关闭开关）。 */
    private void hideEverythingNow() {
        removeStrip();
        closePanel(false);
        hideDock(false);
    }

    /**
     * 顶层应用是本桌面或任一 HOME 桌面时返回 true；无法获取（非 system uid）返回 null。
     * 注意按顶层 Activity 组件匹配 HOME，而不是按包名（Settings 包内的 FallbackHome
     * 也声明了 HOME，按包名会把普通设置页误判成桌面）。
     */
    private Boolean topHomeState() {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) return null;
            ComponentName top = tasks.get(0).topActivity;
            if (top == null) return null;
            String pkg = top.getPackageName();
            if (!pkg.equals(lastTopPkg)) {
                lastTopPkg = pkg;
                L.i("dockPullup topPkg=" + top.flattenToShortString());
            }
            if (app.getPackageName().equals(pkg)) return true;
            return homeComponents().contains(top.flattenToString());
        } catch (Throwable t) {
            return null;
        }
    }

    private Set<String> homeComponents() {
        if (homeComponents != null) return homeComponents;
        Set<String> out = new HashSet<>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = app.getPackageManager().queryIntentActivities(home, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri != null && ri.activityInfo != null) {
                        out.add(new ComponentName(ri.activityInfo.packageName,
                                ri.activityInfo.name).flattenToString());
                    }
                }
            }
        } catch (Throwable ignored) {}
        homeComponents = out;
        return out;
    }

    private boolean isScreenOn() {
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    // ---------------- 热区 ----------------

    private void ensureStrip() {
        if (stripAttached || !canOffer()) return;
        if (stripView == null) {
            stripView = new View(app);
            stripView.setBackgroundColor(Color.TRANSPARENT);
            stripView.setOnTouchListener(this::onStripTouch);
        }
        int h = Math.max(1, Ui.px(STRIP_H));
        for (int type : TYPES) {
            WindowManager.LayoutParams p = baseParams(realW, h, type, false, "H6DockStrip");
            p.x = -originX;
            p.y = realH - h - originY;
            try {
                wm.addView(stripView, p);
                stripLp = p;
                stripAttached = true;
                startCalibration(stripView);
                L.i("dockPullup strip added type=" + type + " y=" + p.y);
                return;
            } catch (Throwable t) {
                L.w("dockPullup strip type=" + type + " rejected: " + t);
            }
        }
    }

    private void removeStrip() {
        if (!stripAttached || stripView == null) {
            stripAttached = false;
            return;
        }
        try {
            wm.removeViewImmediate(stripView);
        } catch (Throwable t) {
            L.w("dockPullup strip remove: " + t);
        }
        stripAttached = false;
    }

    private boolean onStripTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = e.getRawX();
                downRawY = e.getRawY();
                swipeTriggered = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!swipeTriggered) {
                    float dy = downRawY - e.getRawY(); // 向上为正
                    float dx = Math.abs(e.getRawX() - downRawX);
                    if (dy >= Ui.px(SWIPE_MIN) && dy > dx) {
                        swipeTriggered = true;
                        showDock();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // 手势结束才撤热区：中途移除窗口可能把余下事件交给下方应用造成误点
                if (dockVisible) removeStrip();
                swipeTriggered = false;
                return true;
            default:
                return false;
        }
    }

    // ---------------- 浮出 Dock ----------------

    private void showDock() {
        if (!started || dockVisible || hiding || !canOffer()) return;
        if (!ensureDockView()) return;
        if (!attachDockWindow()) return;
        dockVisible = true;
        dockBar.refreshVoiceEntry();
        dockBar.refreshTheme();
        dockRoot.setAlpha(0f);
        dockRoot.setTranslationY(Ui.px(40));
        dockRoot.animate().cancel();
        dockRoot.animate().alpha(1f).translationY(0f)
                .setDuration(SHOW_MS).setInterpolator(Design.easeOut()).start();
        armIdle();
        L.i("dockPullup show");
    }

    private boolean ensureDockView() {
        if (dockRoot != null) return true;
        dockRoot = new TouchRoot(app);
        dockRoot.setTouchListener(this::onOverlayTouch);
        dockBar = new DockBarView(app, barHost);
        dockRoot.addView(dockBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return true;
    }

    private boolean attachDockWindow() {
        if (dockAttached) return true;
        int h = Ui.px(DockBarView.HEIGHT);
        for (int type : TYPES) {
            WindowManager.LayoutParams p = baseParams(realW, h, type, false, "H6DockPullup");
            p.x = -originX;
            p.y = realH - h - originY;
            try {
                dockRoot.setPadding(originX, 0, 0, 0);
                wm.addView(dockRoot, p);
                dockLp = p;
                dockAttached = true;
                startCalibration(dockRoot);
                L.i("dockPullup dock added type=" + type + " origin=" + originX + "," + originY);
                return true;
            } catch (Throwable t) {
                L.w("dockPullup dock type=" + type + " rejected: " + t);
            }
        }
        return false;
    }

    private void hideDock(boolean animated) {
        cancelIdle();
        dockVisible = false;
        if (panelVisible) closePanel(false);
        if (!dockAttached || dockRoot == null) {
            hiding = false;
            updateWindows();
            return;
        }
        if (!animated) {
            removeDock();
            updateWindows();
            return;
        }
        hiding = true;
        dockRoot.animate().cancel();
        dockRoot.animate().alpha(0f).translationY(Ui.px(40))
                .setDuration(HIDE_MS)
                .withEndAction(() -> {
                    hiding = false;
                    removeDock();
                    updateWindows();
                }).start();
    }

    private void removeDock() {
        hiding = false;
        if (!dockAttached || dockRoot == null) {
            dockAttached = false;
            return;
        }
        try {
            dockRoot.animate().cancel();
            wm.removeViewImmediate(dockRoot);
        } catch (Throwable t) {
            L.w("dockPullup dock remove: " + t);
        }
        dockAttached = false;
    }

    /** 丢弃视图引用（服务销毁时清理；下次 ensure 重新创建）。 */
    private void dropViews() {
        stripView = null;
        stripLp = null;
        dockRoot = null;
        dockBar = null;
        dockLp = null;
        panelRoot = null;
        panelView = null;
        panelLp = null;
    }

    // ---------------- 空调面板 ----------------

    private void showPanel() {
        if (!dockVisible || panelVisible || panelAttached) return;
        if (panelRoot == null) {
            panelView = new HvacPanelView(app, panelHost);
            panelRoot = new TouchRoot(app);
            panelRoot.setTouchListener(this::onOverlayTouch);
            panelRoot.setBackAction(() -> closePanel(true));
            panelRoot.addView(panelView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        int h = realH - Ui.px(DockBarView.HEIGHT);
        for (int type : TYPES) {
            WindowManager.LayoutParams p = baseParams(realW, h, type, true, "H6DockHvacPanel");
            p.x = -originX;
            p.y = -originY;
            try {
                wm.addView(panelRoot, p);
                panelLp = p;
                panelAttached = true;
                panelVisible = true;
                panelRoot.setFocusableInTouchMode(true);
                panelRoot.requestFocus();
                startCalibration(panelRoot);
                armIdle();
                L.i("dockPullup hvac panel open h=" + h);
                return;
            } catch (Throwable t) {
                L.w("dockPullup panel type=" + type + " rejected: " + t);
            }
        }
    }

    private void closePanel(boolean fromUser) {
        if (panelVisible) L.i("dockPullup hvac panel close fromUser=" + fromUser);
        panelVisible = false;
        removePanel();
        if (dockVisible) armIdle();
    }

    private void removePanel() {
        panelVisible = false;
        if (!panelAttached || panelRoot == null) {
            panelAttached = false;
            return;
        }
        try {
            wm.removeViewImmediate(panelRoot);
        } catch (Throwable t) {
            L.w("dockPullup panel remove: " + t);
        }
        panelAttached = false;
        panelRoot = null;
        panelView = null;
    }

    // ---------------- 空闲计时 ----------------

    private void armIdle() {
        cancelIdle();
        if (!dockVisible || touchDown) return;
        idlePending = true;
        main.postDelayed(idleRunnable, DataHub.get().dockPullupTimeoutSec() * 1000L);
    }

    private void cancelIdle() {
        idlePending = false;
        main.removeCallbacks(idleRunnable);
    }

    /** Dock/面板内任意触控：按下取消计时，抬起重新开始；按住期间不隐藏。 */
    private void onOverlayTouch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDown = true;
                cancelIdle();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touchDown = false;
                armIdle();
                break;
            default:
                break;
        }
    }

    // ---------------- 窗口参数与几何 ----------------

    private WindowManager.LayoutParams baseParams(int w, int h, int type, boolean focusable,
                                                 String title) {
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (!focusable) flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                w, h, type, flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.setTitle(title);
        return p;
    }

    /**
     * 应用区原点校准：添加窗口后实测「屏幕坐标 − 请求坐标」。首帧可能仍是请求坐标（读到 0），
     * 之后 WMS 才应用平移；因此偏移只允许增大不回退（与悬浮球同一规则），避免把已生效的
     * 侧栏偏移重置为 0 后窗口被推出/盖住系统栏。
     */
    private void startCalibration(View root) {
        for (long d : new long[]{0L, 120L, 350L, 700L}) {
            main.postDelayed(() -> sampleOrigin(root), d);
        }
    }

    /** 窗口根视图的 parent 为空（WindowManager 直接持有），按添加标记判断是否仍在屏。 */
    private boolean isWindowAttached(View root) {
        if (root == null) return false;
        if (root == stripView) return stripAttached;
        if (root == dockRoot) return dockAttached;
        if (root == panelRoot) return panelAttached;
        return false;
    }

    private void sampleOrigin(View root) {
        if (root == null || !isWindowAttached(root)) return;
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        int reqX, reqY;
        if (root == stripView && stripLp != null) {
            reqX = stripLp.x;
            reqY = stripLp.y;
        } else if (root == dockRoot && dockLp != null) {
            reqX = dockLp.x;
            reqY = dockLp.y;
        } else if (root == panelRoot && panelLp != null) {
            reqX = panelLp.x;
            reqY = panelLp.y;
        } else {
            return;
        }
        int dx = loc[0] - reqX;
        int dy = loc[1] - Math.round(root.getTranslationY()) - reqY;
        // lp 刚变化时 getLocationOnScreen 可能仍是上一帧的坐标（旧帧 − 新请求会得到膨胀值），
        // 因此请求坐标一变就重开累计，且只采纳连续 3 次一致的读数。
        if (reqX != calibReqX || reqY != calibReqY) {
            calibReqX = reqX;
            calibReqY = reqY;
            pendingCount = 0;
            return;
        }
        if (dx == pendingDx && dy == pendingDy) {
            pendingCount++;
        } else {
            pendingDx = dx;
            pendingDy = dy;
            pendingCount = 1;
        }
        if (pendingCount >= 3 && (dx != originX || dy != originY)) {
            originX = dx;
            originY = dy;
            L.i("dockPullup origin=" + originX + "," + originY);
            relayoutAll();
        }
    }

    /**
     * 三个窗口都是全宽：请求 x=-原点，帧恒为 [0, 屏宽]；Dock 内容再让出原点宽度，
     * 避免盖住左侧系统栏。全屏应用隐藏系统栏时原点变 0，内边距随之归零，
     * 内容仍从屏幕左沿开始。
     */
    private void relayoutAll() {
        if (dockRoot != null) dockRoot.setPadding(originX, 0, 0, 0);
        if (stripAttached && stripLp != null) {
            stripLp.x = -originX;
            stripLp.y = realH - stripLp.height - originY;
            try {
                wm.updateViewLayout(stripView, stripLp);
            } catch (Throwable ignored) {}
        }
        if (dockAttached && dockLp != null) {
            dockLp.x = -originX;
            dockLp.y = realH - dockLp.height - originY;
            try {
                wm.updateViewLayout(dockRoot, dockLp);
            } catch (Throwable ignored) {}
        }
        if (panelAttached && panelLp != null) {
            panelLp.x = -originX;
            panelLp.y = -originY;
            try {
                wm.updateViewLayout(panelRoot, panelLp);
            } catch (Throwable ignored) {}
        }
    }

    // ---------------- 宿主动作 ----------------

    private final DockBarView.Host barHost = new DockBarView.Host() {
        @Override public void onVoice() {
            hideDock(false);
            try {
                com.janeluo.launcher.voice.VoiceAssistant.get().wakeFromScreen();
            } catch (Throwable t) {
                L.w("dockPullup voice: " + t);
            }
        }

        @Override public void onHome() {
            hideDock(false);
            openLauncher(HomeActivity.OPEN_HOME);
        }

        @Override public void onNavi() {
            hideDock(false);
            if (!DataHub.get().navi().wakeMap()) toast("地图服务不可用");
        }

        @Override public void onMusic() {
            hideDock(false);
            DataHub.get().media().startMediaApp(app);
        }

        @Override public void onApps() {
            hideDock(false);
            openLauncher(HomeActivity.OPEN_APPS);
        }

        @Override public void onSettings() {
            hideDock(false);
            openLauncher(HomeActivity.OPEN_SETTINGS);
        }

        @Override public void onHvacPanel() { showPanel(); }
    };

    private final HvacPanelHost panelHost = new HvacPanelHost() {
        @Override public Context context() { return app; }

        @Override public void onClosePanel() { closePanel(true); }

        @Override public void onToast(String text) { toast(text); }

        @Override public void onOpenHvacSettings() {
            hideEverythingNow();
            if (!HvacPanelView.launchHvacSettings(app)) toast("空调设置不可用");
        }
    };

    private void openLauncher(String mode) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(app, HomeActivity.class.getName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra(HomeActivity.EXTRA_OPEN, mode);
            app.startActivity(i);
            L.i("dockPullup open launcher mode=" + mode);
        } catch (Throwable t) {
            L.e("dockPullup open launcher", t);
        }
    }

    private void toast(String text) {
        try {
            Toast.makeText(app, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    // ---------------- 触摸根 ----------------

    /**
     * 窗口根视图：把每个触摸事件交给空闲计时（ViewGroup 的 OnTouchListener 在子视图
     * 消费时不一定触发），并在面板窗口里接收 BACK。
     */
    private static final class TouchRoot extends FrameLayout {
        interface TouchListener { void onTouch(MotionEvent e); }

        private TouchListener touchListener;
        private Runnable backAction;

        TouchRoot(Context c) { super(c); }

        void setTouchListener(TouchListener l) { touchListener = l; }

        void setBackAction(Runnable r) { backAction = r; }

        @Override public boolean dispatchTouchEvent(MotionEvent ev) {
            if (touchListener != null) {
                try {
                    touchListener.onTouch(ev);
                } catch (Throwable ignored) {}
            }
            return super.dispatchTouchEvent(ev);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP && backAction != null) backAction.run();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
    }

}
