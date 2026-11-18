package com.janeluo.launcher.data;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;

import com.janeluo.launcher.util.L;

/**
 * 首页空调组件登记 / 原车空调面板屏蔽（2026-11-11 首版，2026-11-15 架构修正，
 * 2026-11-18 改走 system uid）。
 *
 * 实车触发链（1920×720 / 4038，adb 日志实证）：
 *  桌面组件写空调 → ECU 把 FUNCTION_HVAC_HMI_DISPLAY 置 2 →
 *  GwmVehicle 的值回调读 Settings.System.home_widget_hvac_create：
 *    !=2 → enterHvacByEnginePowerState → 拉起 com.gwmv3.vehicle HvacActivity；
 *    ==2 且非息屏/TOD/状态栏展开 → 不拉面板。
 *
 * 为什么不能只写一次：这个键是**动态信号**，不是静态能力位。库存 GwmLauncher 的
 * HvacWidget.onPause/onStop 和 updateHvacShowingState() 会在它自己的空调组件不可见时
 * 写 1/0；灵控球 SceneManagerV3V3E.closeHvacWindow() 也写 1。它们随时会把 2 覆盖掉，
 * 一次 adb 预置无法长期生效。
 *
 * 为什么现在能直接写（2026-11-18）：AOSP 9 SettingsProvider 的 restricted System 键
 * 检查顺序是 system/root/shell uid → priv-app → targetSdk<=22 → 否则抛
 * IllegalArgumentException。库存灵控球（com.gwm.dynamiclauncher，targetSdk=28）就是
 * 靠 manifest 的 android:sharedUserId="android.uid.system" 以 uid 1000 直接
 * Settings.System.putInt。本工程已采用同一做法，因此 ensureBlocked 的 direct 写入
 * 是主路径；hvacguard（targetSdk=22 代写 APK）仅作为非 system-uid 开发构建的兜底。
 *
 * 断言策略：每次车控写入前（AptivHvacClient.writeKey）+ 写入后 120/350/800/1600ms
 * 脉冲 + 前台每 3s 看门狗，保证 ECU 回调读键时最后写入者是 2。
 *
 * 绝不能写 1：只有 switchBackToLingkongqiu 显式 release() 才写 1。
 */
public final class HvacWidgetBridge {
    /** 原车 Settings.System 键：首页空调组件是否已创建（2=已创建，1=关闭）。 */
    public static final String KEY_CREATE = "home_widget_hvac_create";
    /** GwmVehicle 判定「首页空调组件已创建」的值。 */
    private static final int VALUE_CREATED = 2;
    /** 撤销登记（切回灵控球时）的值。 */
    private static final int VALUE_CLOSED = 1;

    public static final String GUARD_PACKAGE = "com.janeluo.launcher.hvacguard";
    private static final Uri GUARD_URI = Uri.parse("content://" + GUARD_PACKAGE);

    private static final long WATCH_OK_MS = 3000;
    private static final long WATCH_FAIL_MS = 15000;
    /**
     * 车控写入后的断言脉冲：ECU 收到 HVAC 写入 → 置 HMI_DISPLAY=2 → GwmVehicle 回调
     * 读 home_widget_hvac_create 有几百毫秒延迟。库存桌面/灵控球会在这个窗口里把键
     * 写回 1，只靠写入前一次断言 + 3s 看门狗会漏。写入后按下面节奏再压几次 2。
     */
    private static final long[] WRITE_BURST_MS = {120, 350, 800, 1600};

    private static HandlerThread thread;
    private static Handler handler;
    private static Context appCtx;
    private static volatile boolean watching;
    private static volatile int lastValue = Integer.MIN_VALUE;
    private static volatile String lastPath = "none";
    private static volatile boolean lastOk;
    private static volatile boolean notifiedMissing;
    /** 已验证可用的写入通道：unknown / direct / guard；避免每次都先撞一次必然失败的直写 */
    private static volatile String strategy = "unknown";

    private HvacWidgetBridge() {}

    // ---------------- 对外 API ----------------

    /**
     * 断言 home_widget_hvac_create=2。返回值只表示本次是否成功；
     * 调用点：HomeActivity.onResume/watchdog、AptivHvacClient.writeKey（每次车控写入前）。
     */
    public static boolean ensureBlocked(Context c) {
        if (c == null) return false;
        if (appCtx == null) appCtx = c.getApplicationContext();
        int v = getValue(c);
        if (v == VALUE_CREATED) {
            lastValue = v;
            lastPath = "already";
            lastOk = true;
            notifiedMissing = false;
            return true;
        }

        // 1) 直接写：主路径（sharedUserId=android.uid.system → uid 1000，SettingsProvider 放行）
        //    已知 direct 不通时跳过，避免每次车控都先撞一次 SecurityException
        if (!"guard".equals(strategy)) {
            putDirect(c, VALUE_CREATED);
            v = getValue(c);
            if (v == VALUE_CREATED) {
                strategy = "direct";
                mark(v, "direct");
                lastOk = true;
                return true;
            }
        }

        // 2) hvacguard 代写：仅非 system-uid 开发构建（模拟器/testkey）的兜底
        Integer gv = callGuard(c, "assert");
        v = gv != null ? gv : getValue(c);
        if (v == VALUE_CREATED) {
            strategy = "guard";
            mark(v, "guard");
            lastOk = true;
            return true;
        }

        strategy = "unknown";
        lastValue = v;
        lastPath = "failed";
        lastOk = false;
        boolean installed = guardInstalled(c);
        L.w("hvac guard failed, " + KEY_CREATE + "=" + v
                + " installed=" + installed + " (install " + GUARD_PACKAGE + " or priv-app)");
        if (!notifiedMissing) {
            notifiedMissing = true;
            EventCenter.sendEvent(EventConstant.EVENT_TOAST, installed
                    ? "原车空调面板屏蔽未生效：hvacguard 调用失败（签名/权限），见设置·探针"
                    : "原车空调面板屏蔽未生效：请安装 hvacguard 组件");
        }
        return false;
    }

    /** 显式撤销：切回灵控球时写 1。其他地方绝不能调用。 */
    public static void release(Context c) {
        if (c == null) return;
        putDirect(c, VALUE_CLOSED);
        if (getValue(c) != VALUE_CLOSED) callGuard(c, "release");
        lastValue = getValue(c);
        lastPath = "released";
        L.i("hvac widget create=" + lastValue + " (released to lingkongqiu)");
    }

    /** 兼容旧调用：active=true 断言 2，false 释放为 1。 */
    public static void setHomeWidgetActive(Context c, boolean active) {
        if (active) ensureBlocked(c);
        else release(c);
    }

    /** 前台看门狗：每 3s（失败 15s）检查一次，防止库存/灵控球把值翻回 1。 */
    public static void startWatchdog(Context c) {
        if (c == null) return;
        appCtx = c.getApplicationContext();
        Handler h = ensureHandler();
        watching = true;
        h.removeCallbacks(watchdog);
        h.post(watchdog);
    }

    /**
     * 车控写入后的断言脉冲（120/350/800/1600ms）。
     * ECU 的 HMI_DISPLAY 回调相对 CAN 写入有延迟；库存桌面/灵控球在这个窗口里写 1
     * 时，写入前那一次断言抓不住。这里在写入后连续压几次 2，覆盖回调读取窗口。
     */
    public static void assertBurst() {
        if (appCtx == null) return;
        Handler h = ensureHandler();
        if (h == null) return;
        h.removeCallbacks(burst);
        for (long delay : WRITE_BURST_MS) h.postDelayed(burst, delay);
    }

    private static Handler ensureHandler() {
        if (thread == null || !thread.isAlive()) {
            thread = new HandlerThread("hvac-guard");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        return handler;
    }

    public static void stopWatchdog() {
        watching = false;
        if (handler != null) handler.removeCallbacks(watchdog);
    }

    public static int lastValue() { return lastValue; }
    public static String lastPath() { return lastPath; }
    public static boolean lastOk() { return lastOk; }

    public static boolean guardInstalled(Context c) {
        if (c == null) return false;
        try {
            c.getPackageManager().getPackageInfo(GUARD_PACKAGE, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------- 内部 ----------------

    private static final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!watching || appCtx == null) return;
            boolean ok;
            try {
                int v = getValue(appCtx);
                if (v != VALUE_CREATED) {
                    L.i("hvac widget create=" + v + " (watchdog re-assert)");
                    ok = ensureBlocked(appCtx);
                } else {
                    ok = true;
                }
            } catch (Throwable t) {
                ok = false;
                L.w("hvac guard watchdog: " + t);
            }
            if (handler != null && watching) {
                handler.postDelayed(this, ok ? WATCH_OK_MS : WATCH_FAIL_MS);
            }
        }
    };

    /** 写入后脉冲：值被别人翻走才补写，避免无谓的 ContentResolver.call。 */
    private static final Runnable burst = new Runnable() {
        @Override public void run() {
            Context c = appCtx;
            if (c == null) return;
            try {
                int v = getValue(c);
                if (v != VALUE_CREATED) {
                    L.i("hvac widget create=" + v + " (post-write burst re-assert)");
                    ensureBlocked(c);
                }
            } catch (Throwable t) {
                L.w("hvac guard burst: " + t);
            }
        }
    };

    private static void mark(int value, String path) {
        boolean changed = lastValue != value || !path.equals(lastPath);
        lastValue = value;
        lastPath = path;
        if (changed) L.i("hvac widget create=" + value + " (" + path + ")");
    }

    private static int getValue(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), KEY_CREATE, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void putDirect(Context c, int value) {
        try {
            Settings.System.putInt(c.getContentResolver(), KEY_CREATE, value);
        } catch (Throwable t) {
            // 预期内：普通 targetSdk=28 应用写未知 System 键会被 SettingsProvider 拒绝
            L.w("hvac direct write " + value + " failed: " + t);
        }
    }

    /** 调用 hvacguard 的 ContentProvider；未安装/权限不足/调用方被拒返回 null。 */
    private static Integer callGuard(Context c, String method) {
        try {
            Bundle b = c.getContentResolver().call(GUARD_URI, method, null, null);
            if (b == null) return null;
            if (b.getBoolean("denied", false)) {
                L.w("hvac guard denied caller (package/signature mismatch)");
                return null;
            }
            if (b.containsKey("value")) return b.getInt("value");
        } catch (Throwable t) {
            L.w("hvac guard call " + method + " failed: " + t);
        }
        return null;
    }
}
