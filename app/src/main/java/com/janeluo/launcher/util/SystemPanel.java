package com.janeluo.launcher.util;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;

import java.lang.reflect.Method;

/**
 * 系统通知栏（下拉面板）打开器。
 *
 * 原车 GwmSystemUI 的实现（2026-11-11 逆向 + 实车实测确认）：
 *  - IStatusBarService 的 expandNotificationsPanel / animateExpandNotificationsPanel 是空实现；
 *  - 唯一入口是 {@code GwmStatusBarWindow.onTouchEvent}：ACTION_DOWN 命中状态栏热区
 *    （实车日志证实 mStartX=960 / mStartY=40 命中，x≤520 与 x&le;100 均不命中）时调用
 *    StatusBarManager.addDropMenu() 拉起 GwmDropMenuWindow；
 *  - 因此只有「系统状态栏窗口上的手势」能打开原车通知栏。
 *
 * 本桌面的主题是 Theme.*.Fullscreen，状态栏窗口被 WindowManager 策略隐藏，
 * 直接注入事件会落回桌面自己身上。所以 GWM 路径改为：
 *  1) 临时清掉 FLAG_FULLSCREEN，让系统状态栏窗口真正可见（布局仍由 LAYOUT_FULLSCREEN 兜底，桌面不跳）；
 *  2) 等 WindowInsets 报告状态栏已可见后，在屏幕正中 (x=宽/2, y≈栏高/2) 注入一次短下滑；
 *  3) 注入完成后立即恢复 FLAG_FULLSCREEN（GwmDropMenuWindow 是独立的 TYPE_SCREENSHOT 窗口，不受影响）。
 * AOSP 类 SystemUI 仍走标准 expandNotificationsPanel()，不注入。
 */
public final class SystemPanel {
    private SystemPanel() {}

    public interface Callback { void onResult(boolean opened); }

    /** 状态栏从隐藏到可见的等待上限；超时仍注入一次，避免部分机型 insets 不刷新。 */
    private static final long READY_TIMEOUT_MS = 400;
    /** 状态栏可见后再等两帧，让 input dispatcher 完成窗口可见性同步。 */
    private static final long INPUT_SETTLE_MS = 80;
    /** DropMenu 在 DOWN 时已挂到独立窗口，UP 派发完成后一帧即可收回状态栏。 */
    private static final long RESTORE_DELAY_MS = 16;
    /** 原车 GwmDropMenuWindow 打开动画约 200~300ms，之后 open_drop_menu 才会写 1；
     *  留足余量，避免动画/主线程繁忙时把「已打开」误判为 0 而多余重试。 */
    private static final long VERIFY_DELAY_MS = 1200;
    /** 首次只触发异步 inflate 时，稍后自动再注入一次（此时才会 attach 面板）。 */
    private static final long RETRY_DELAY_MS = 120;

    /** 同一时间只允许一次打开流程：注入若落到桌面自己身上，会再次触发 openTopPanel。 */
    private static boolean sInFlight;
    private static long sInFlightAt;
    /** 尝试代号：上一次尝试的延迟恢复在全屏/重试后必须作废，否则会把下一次的状态栏关掉。 */
    private static int sAttemptGen;
    /** 遮挡窗不挂在 Activity 的 decor 上，用主线程 Handler 兜底清理，避免残留快照条。 */
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View sCoverView;

    /** 系统状态栏高度（px）：优先 GWM SystemUI 的 gwm_status_bar_height，其次框架 status_bar_height。 */
    public static int statusBarHeight(Context c) {
        try {
            android.content.res.Resources r =
                    c.getPackageManager().getResourcesForApplication("com.android.systemui");
            int id = r.getIdentifier("gwm_status_bar_height", "dimen", "com.android.systemui");
            if (id > 0) return r.getDimensionPixelSize(id);
        } catch (Throwable ignored) {}
        try {
            int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return c.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {}
        return 0;
    }

    /** 是否 GWM 定制 SystemUI（资源里有 gwm_status_bar_height）。 */
    public static boolean isGwmSystemUi(Context c) {
        try {
            android.content.res.Resources r =
                    c.getPackageManager().getResourcesForApplication("com.android.systemui");
            return r.getIdentifier("gwm_status_bar_height", "dimen", "com.android.systemui") > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 异步打开系统通知栏；回调在主线程，opened=false 表示两条通道都不可用。 */
    public static void open(final Activity activity, final Callback cb) {
        if (activity == null || activity.isFinishing()) return;
        if (sInFlight && SystemClock.uptimeMillis() - sInFlightAt > 6000) sInFlight = false;
        if (sInFlight) return;

        // AOSP 类 SystemUI：标准 expand API 即可，不注入手势。
        if (!isGwmSystemUi(activity)) {
            new Thread(() -> {
                final boolean expanded = expandNotificationsPanel(activity);
                L.i("system panel: aosp expanded=" + expanded);
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing()) cb.onResult(expanded);
                });
            }, "system-panel").start();
            return;
        }

        sInFlight = true;
        sInFlightAt = SystemClock.uptimeMillis();
        openGwmDropMenu(activity, cb);
    }

    /** GWM：短暂放出系统状态栏 → 注入原车手势 → 立刻收回全屏。全程主线程调度。 */
    private static void openGwmDropMenu(final Activity activity, final Callback cb) {
        attemptGwm(activity, cb, 0);
    }

    /**
     * 单次尝试。原车 GwmDropMenuWindow 只有在 SystemUI 启动时 Setting 服务已连接
     * （createAndAddWindows → isSettingConnected）才会预 inflate；否则第一次 DOWN 只会
     * 触发 AsyncLayoutInflater，面板不挂窗，必须第二次 DOWN 才会 attach。
     * 所以 attempt 0 的 open_drop_menu 仍为 0 时，自动再注入一次。
     */
    private static void attemptGwm(final Activity activity, final Callback cb, final int attempt) {
        if (activity.isFinishing()) {
            sInFlight = false;
            return;
        }
        final Window window = activity.getWindow();
        final View decor = window.getDecorView();
        final WindowManager.LayoutParams attrs = window.getAttributes();
        final boolean wasFullscreen = (attrs.flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0;
        final int barHeight = statusBarHeight(activity);
        final int defW = activity.getResources().getDisplayMetrics().widthPixels;
        final int gen = ++sAttemptGen;

        // 热区（2026-11-11 实车实测）：状态栏窗口 content frame 从 x=100 开始（整机 100px
        // overscan），左侧 0..100 的注入根本进不了窗口；且原车 GwmStatusBarWindow 只在
        // x>520 且 y<80 时调 startAddDropMenu（实车日志 mStartX=960 命中，x=12/120/520 均不命中）。
        // 因此取屏幕正中、原车 pull_icon 所在位置（925..995dp），y 取栏高一半：1920×720/80px
        // 栏 → (960,40)，既在热区内又是视觉把手本身。
        final int x = defW > 0 ? defW / 2 : 960;
        final int y0 = Math.max(6, Math.min(60, (barHeight > 0 ? barHeight : 24) / 2));
        final int y1 = y0 + Math.max(140, barHeight);
        L.i("system panel: attempt=" + attempt + " bar=" + barHeight + " inject=(" + x + "," + y0
                + ")->" + y1 + " fullscreen=" + wasFullscreen);

        final boolean[] restored = {false};
        final boolean[] injected = {false};
        final boolean[] injectOk = {false};
        final int preOpen = readOpenDropMenu(activity) ? 1 : 0;

        // 状态栏可见的那几十毫秒会被原车状态栏内容盖到桌面状态栏上。压一层
        // TYPE_STATUS_BAR_PANEL 快照窗（不接触摸），把闪烁完全藏住；加不上就退化为裸切换。
        final View cover = barHeight > 0
                ? showCover(activity, Math.min(barHeight, 64)) : null;
        final Runnable removeCover = () -> removeCover(activity, cover);

        final Runnable restoreFullscreen = () -> {
            if (restored[0] || gen != sAttemptGen) return;
            restored[0] = true;
            if (wasFullscreen && !activity.isFinishing()) {
                try {
                    window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                } catch (Throwable t) {
                    L.w("system panel: restore fullscreen failed: " + t);
                }
            }
            // 状态栏收回后再撤遮挡，避免快照窗下面露出原车状态栏。
            MAIN.postDelayed(removeCover, 48);
            MAIN.postDelayed(removeCover, 1500); // 硬超时兜底
        };

        final Runnable verify = () -> {
            boolean settingOpen = preOpen == 1 || readOpenDropMenu(activity);
            L.i("system panel: attempt=" + attempt + " injectOk=" + injectOk[0]
                    + " open_drop_menu=" + settingOpen);
            // 首次多半只完成了异步 inflate；面板已 inflate 后第二次 DOWN 才会 attach。
            if (injectOk[0] && !settingOpen && attempt == 0) {
                L.i("system panel: retry for drop menu inflate");
                decor.postDelayed(() -> attemptGwm(activity, cb, 1), RETRY_DELAY_MS);
                return;
            }
            sInFlight = false;
            if (!activity.isFinishing()) cb.onResult(settingOpen);
        };

        final Runnable inject = () -> {
            if (injected[0]) return;
            injected[0] = true;
            if (activity.isFinishing()) {
                restoreFullscreen.run();
                sInFlight = false;
                return;
            }
            new Thread(() -> {
                final boolean ok = injectPullDown(x, y0, y1);
                L.i("system panel: inject result=" + ok);
                activity.runOnUiThread(() -> {
                    injectOk[0] = ok;
                    // DropMenu 已在 DOWN 时挂到独立窗口上，这里尽快收回状态栏，缩短可见时间。
                    // 注入失败（无 INJECT_EVENTS 等）则立即收回，不等动画超时。
                    decor.postDelayed(restoreFullscreen, ok ? RESTORE_DELAY_MS : 0);
                    decor.postDelayed(verify, VERIFY_DELAY_MS);
                });
            }, "system-panel-inject").start();
        };

        // 先撤下全屏 flag；LAYOUT_FULLSCREEN 保持不变，桌面内容不会重新排版。
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } catch (Throwable t) {
            L.w("system panel: clear fullscreen failed: " + t);
            removeCover.run();
            sInFlight = false;
            cb.onResult(false);
            return;
        }
        // 硬兜底：无论注入线程/insets 回调出什么问题，1.5s 内一定回到全屏。
        decor.postDelayed(restoreFullscreen, 1500);

        // 等状态栏真正可见（WindowInsets.systemWindowInsetTop > 0）后再注入。
        final long deadline = SystemClock.uptimeMillis() + READY_TIMEOUT_MS;
        waitBarVisibleThen(activity, decor, deadline, () -> {
            L.i("system panel: bar visible");
            decor.postDelayed(inject, INPUT_SETTLE_MS);
        }, () -> {
            L.w("system panel: status bar visibility timeout, inject anyway");
            decor.postDelayed(inject, INPUT_SETTLE_MS);
            // 超时也兜底恢复，避免万一注入线程异常时桌面一直非全屏。
            decor.postDelayed(restoreFullscreen, INPUT_SETTLE_MS + 600);
        });
    }

    /** 轮询状态栏可见性；不可见窗口的 inset 为 0，可见后变为栏高。 */
    private static void waitBarVisibleThen(final Activity activity, final View decor,
                                           final long deadline, final Runnable ready,
                                           final Runnable timeout) {
        if (activity.isFinishing() || !decor.isAttachedToWindow()) {
            timeout.run();
            return;
        }
        if (systemBarVisible(decor)) {
            ready.run();
            return;
        }
        if (SystemClock.uptimeMillis() >= deadline) {
            timeout.run();
            return;
        }
        decor.postDelayed(() -> waitBarVisibleThen(activity, decor, deadline, ready, timeout), 16);
    }

    private static boolean systemBarVisible(View decor) {
        try {
            WindowInsets insets = decor.getRootWindowInsets();
            if (insets != null && insets.getSystemWindowInsetTop() > 0) return true;
        } catch (Throwable ignored) {}
        // 兜底：部分窗口拿不到 insets 时，可见显示区顶部会被状态栏顶下来。
        try {
            Rect r = new Rect();
            decor.getWindowVisibleDisplayFrame(r);
            return r.top > 0;
        } catch (Throwable ignored) {}
        return false;
    }

    /** 注入「按下 → 小幅下滑 → 抬起」；起点落在实车验证过的状态栏热区 (屏幕正中, y≈40)。 */
    private static boolean injectPullDown(int x, int y0, int y1) {
        try {
            Instrumentation inst = new Instrumentation();
            long t = SystemClock.uptimeMillis();
            send(inst, MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y0, 0));
            for (int i = 1; i <= 4; i++) {
                send(inst, MotionEvent.obtain(t, t + i * 20L, MotionEvent.ACTION_MOVE,
                        x, y0 + (y1 - y0) * i / 4f, 0));
            }
            send(inst, MotionEvent.obtain(t, t + 92L, MotionEvent.ACTION_UP, x, y1, 0));
            return true;
        } catch (Throwable t) {
            L.w("system panel: inject failed: " + t);
            return false;
        }
    }

    private static void send(Instrumentation inst, MotionEvent e) {
        try {
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inst.sendPointerSync(e);
        } finally {
            e.recycle();
        }
    }

    /**
     * 在状态栏上方压一层「桌面顶部快照」，遮住系统状态栏短暂可见的那几十毫秒。
     * 优先 TYPE_SCREENSHOT(2024)：与 GwmDropMenuWindow 同层、确定在状态栏之上，且先于 DropMenu
     * 添加，所以面板仍在遮挡窗之上；被拒再退 TYPE_STATUS_BAR_PANEL。窗口 NOT_TOUCHABLE，
     * 注入事件会穿透到下面的系统状态栏。platform 签名可拿到权限；车机若两种类型都拒绝，
     * 返回 null，功能继续，只是会看到一次短暂闪烁。
     */
    private static View showCover(Activity activity, int height) {
        if (height <= 0) return null;
        removeStaleCover(activity);
        try {
            int w = activity.getResources().getDisplayMetrics().widthPixels;
            Bitmap bmp = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888);
            activity.getWindow().getDecorView().draw(new Canvas(bmp));
            Context app = activity.getApplicationContext();
            ImageView iv = new ImageView(app);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            // 优先 SCREENSHOT(2024)：与 GwmDropMenuWindow 同层，确定在系统状态栏之上；
            // 遮挡窗先加、DropMenu 后加，所以 DropMenu 仍在遮挡窗之上。被拒再退 STATUS_BAR_PANEL；
            // 都失败就退化为无遮挡。
            int[] types = {2024 /* TYPE_SCREENSHOT，@hide */,
                    WindowManager.LayoutParams.TYPE_STATUS_BAR_PANEL};
            for (int type : types) {
                try {
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.MATCH_PARENT, height, type,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                            PixelFormat.TRANSLUCENT);
                    lp.gravity = Gravity.TOP | Gravity.LEFT;
                    lp.setTitle("H6StatusCover");
                    wm.addView(iv, lp);
                    sCoverView = iv;
                    L.i("system panel: cover added type=" + type + " " + w + "x" + height);
                    return iv;
                } catch (Throwable t) {
                    L.w("system panel: cover type=" + type + " denied: " + t);
                }
            }
            return null;
        } catch (Throwable t) {
            L.w("system panel: cover unavailable: " + t);
            return null;
        }
    }

    /** 清掉上一次流程可能残留的快照窗（Activity 重建/流程中断时的兜底）。 */
    private static void removeStaleCover(Activity activity) {
        View v = sCoverView;
        sCoverView = null;
        if (v == null) return;
        try {
            WindowManager wm = (WindowManager)
                    activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            wm.removeViewImmediate(v);
            L.i("system panel: stale cover removed");
        } catch (Throwable ignored) {}
    }

    private static void removeCover(Activity activity, View cover) {
        if (cover == null) return;
        if (sCoverView == cover) sCoverView = null;
        try {
            WindowManager wm = (WindowManager)
                    activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            wm.removeViewImmediate(cover);
            L.i("system panel: cover removed");
        } catch (Throwable ignored) {}
    }

    /** 原车 GwmDropMenuWindow 打开完成后会把 Settings.System.open_drop_menu 写 1。 */
    private static boolean readOpenDropMenu(Context c) {
        try {
            return android.provider.Settings.System.getInt(c.getContentResolver(),
                    "open_drop_menu", 0) == 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** AOSP 类 SystemUI：标准展开 API（EXPAND_STATUS_BAR 为 normal 权限）。 */
    private static boolean expandNotificationsPanel(Context c) {
        try {
            Object sbm = c.getSystemService("statusbar");
            if (sbm == null) return false;
            Method m = sbm.getClass().getMethod("expandNotificationsPanel");
            m.invoke(sbm);
            return true;
        } catch (Throwable t) {
            L.w("system panel: expand failed: " + t);
            return false;
        }
    }
}
