package com.janeluo.launcher.data;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;

import com.janeluo.launcher.util.L;

/**
 * 首页空调组件登记 / 原车空调面板屏蔽（2026-11-11 首版，2026-11-15 架构修正）。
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
 * 为什么普通 APK 写不了：AOSP 9 SettingsProvider 的
 * enforceRestrictedSystemSettingsMutationForCallingPackage 对未知 System 键：
 *  system/shell/root/priv-app 放行；其他应用 targetSdk>22 直接抛
 *  IllegalArgumentException("You cannot keep your settings in the secure settings.")
 * （platform 签名 + WRITE_SECURE_SETTINGS 也不例外，主桌面 targetSdk=28 就是这一条）。
 *
 * 结构性方案：随主 APK 安装一个 targetSdk=22 的极小守护 APK（hvacguard，platform 签名）。
 * 它持有 WRITE_SECURE_SETTINGS，且 targetSdk<=22 时 SettingsProvider 只告警不抛错，
 * 因此能代写这个键。本类在**每次车控写入前**（AptivHvacClient.writeKey）和前台每 3s
 * 断言一次 2，保证最后写入者是我们；即使库存/灵控球刚写了 1 也会在写入 ECU 前被纠正。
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

    private static HandlerThread thread;
    private static Handler handler;
    private static Context appCtx;
    private static volatile boolean watching;
    private static volatile int lastValue = Integer.MIN_VALUE;
    private static volatile String lastPath = "none";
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
        int v = getValue(c);
        if (v == VALUE_CREATED) {
            lastValue = v;
            lastPath = "already";
            notifiedMissing = false;
            return true;
        }

        // 1) 直接写：priv-app / sharedUserId=system / 未来 ROM 放行时生效
        //    已知 direct 不通时跳过，避免每次车控都先撞一次 SecurityException
        if (!"guard".equals(strategy)) {
            putDirect(c, VALUE_CREATED);
            v = getValue(c);
            if (v == VALUE_CREATED) {
                strategy = "direct";
                mark(v, "direct");
                return true;
            }
        }

        // 2) hvacguard 代写：targetSdk=22 + platform 签名的 WRITE_SECURE_SETTINGS
        Integer gv = callGuard(c, "assert");
        v = gv != null ? gv : getValue(c);
        if (v == VALUE_CREATED) {
            strategy = "guard";
            mark(v, "guard");
            return true;
        }

        strategy = "unknown";
        lastValue = v;
        lastPath = "failed";
        L.w("hvac guard failed, " + KEY_CREATE + "=" + v
                + " (install " + GUARD_PACKAGE + " or priv-app)");
        if (!notifiedMissing) {
            notifiedMissing = true;
            EventCenter.sendEvent(EventConstant.EVENT_TOAST,
                    "原车空调面板屏蔽未生效：请安装 hvacguard 组件");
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
        if (thread == null || !thread.isAlive()) {
            thread = new HandlerThread("hvac-guard");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        watching = true;
        handler.removeCallbacks(watchdog);
        handler.post(watchdog);
    }

    public static void stopWatchdog() {
        watching = false;
        if (handler != null) handler.removeCallbacks(watchdog);
    }

    public static int lastValue() { return lastValue; }
    public static String lastPath() { return lastPath; }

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
                if (getValue(appCtx) != VALUE_CREATED) ok = ensureBlocked(appCtx);
                else ok = true;
            } catch (Throwable t) {
                ok = false;
                L.w("hvac guard watchdog: " + t);
            }
            if (handler != null && watching) {
                handler.postDelayed(this, ok ? WATCH_OK_MS : WATCH_FAIL_MS);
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

    /** 调用 hvacguard 的 ContentProvider；未安装/权限不足返回 null。 */
    private static Integer callGuard(Context c, String method) {
        try {
            Bundle b = c.getContentResolver().call(GUARD_URI, method, null, null);
            if (b != null && b.containsKey("value")) return b.getInt("value");
        } catch (Throwable t) {
            L.w("hvac guard call " + method + " failed: " + t);
        }
        return null;
    }
}
