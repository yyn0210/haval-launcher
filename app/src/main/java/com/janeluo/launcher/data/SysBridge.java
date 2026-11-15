package com.janeluo.launcher.data;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.janeluo.launcher.util.L;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 系统桥：时钟广播（CLK-01 TIME_TICK/TIME_SET/TIMEZONE_CHANGED）、12/24 小时制（CLK-02
 * time_12_24 ContentObserver）、安波福蓝牙电话入口。
 *
 * 2026-11-13：蓝牙连接态完全交给 {@link ConnectivityBridge}（HFP 电话链路）。
 * 原实现启动时用 A2DP 聚合态覆盖 VehicleState.bt_connected，会把「连了蓝牙音箱」
 * 误显示成手机已连接，已移除；车辆 adapter 的 car.basic.bt_connect_state 保持原语义。
 */
public class SysBridge {
    /** 安波福（Aptiv）为 GWM 做的蓝牙电话应用；系统设置里的「蓝牙」不是它。 */
    private static final String BT_PACKAGE = "com.gwmv3.bluetooth";
    private static final String BT_ACTIVITY = "com.gwmv3.bluetooth.screen.BtActivity";
    /** BtActivity 自带的配对/设备管理页 action（AndroidManifest intent-filter 已验证）。 */
    private static final String BT_ACTION_SETTINGS = "com.gwmv3.bluetooth.setting";

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean started;
    private final SimpleDateFormat fmt;

    public SysBridge(Context c) {
        ctx = c.getApplicationContext();
        fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    }

    public void start() {
        if (started) return;
        started = true;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        ctx.registerReceiver(mTimeReceiver, f);
        // 12/24h 设置监听
        try {
            ctx.getContentResolver().registerContentObserver(
                    Settings.System.getUriFor("time_12_24"), false, mFormatObserver);
        } catch (Throwable t) {
            L.e("register time_12_24 observer", t);
        }
    }

    private final BroadcastReceiver mTimeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_TIME_TICK.equals(a)) {
                EventCenter.sendEvent(EventConstant.SETTING_CHANGE_STATE, "time_tick");
            } else {
                EventCenter.sendEvent(EventConstant.SETTING_CHANGE_STATE, "time_set");
            }
        }
    };

    private final ContentObserver mFormatObserver = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) {
            EventCenter.sendEvent(EventConstant.SETTING_CHANGE_STATE, "time_format");
        }
    };

    /** 当前是否 24 小时制（time_12_24） */
    public boolean is24Hour() {
        try {
            return android.text.format.DateFormat.is24HourFormat(ctx);
        } catch (Throwable t) {
            return true;
        }
    }

    /** 按 12/24h 格式化当前时间 */
    public String nowText() {
        fmt.applyPattern(is24Hour() ? "HH:mm" : "h:mm a");
        return fmt.format(new Date());
    }

    public String dateText() {
        SimpleDateFormat f = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
        return f.format(new Date());
    }

    /**
     * 打开安波福蓝牙电话（com.gwmv3.bluetooth）。
     *
     * 之前这里发 Settings.ACTION_BLUETOOTH_SETTINGS，落地是安卓原生蓝牙设置页，
     * 和车机自带的蓝牙电话（配对/通讯录/通话记录/短信）完全是两套东西。
     * 现在显式指定 Aptiv BtActivity：未连接时用 setting action 直达配对页，
     * 已连接时进电话主页；只有应用被裁剪时才退回系统设置。
     */
    public boolean openBtPhonePage(android.app.Activity host) {
        return openBtPhonePage(host, false);
    }

    /** @param pairing true=直接进配对/设备管理页（组件未连接时） */
    public boolean openBtPhonePage(android.app.Activity host, boolean pairing) {
        if (host == null) return false;
        Intent it = new Intent(pairing ? BT_ACTION_SETTINGS : Intent.ACTION_MAIN);
        it.setComponent(new ComponentName(BT_PACKAGE, BT_ACTIVITY));
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if (startQuietly(host, it)) return true;

        // 组件被裁掉/改名时的兜底：按包名启动，仍然优先安波福应用。
        try {
            Intent launch = host.getPackageManager().getLaunchIntentForPackage(BT_PACKAGE);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (startQuietly(host, launch)) return true;
            }
        } catch (Throwable t) {
            L.w("bt launch intent: " + t.getMessage());
        }

        // 只有安波福蓝牙电话不存在（模拟器/非安波福车机）才退回系统蓝牙设置。
        try {
            Intent settings = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(settings);
            L.w("com.gwmv3.bluetooth missing, fallback to AOSP bluetooth settings");
            return true;
        } catch (Throwable t) {
            L.e("open bt page", t);
            return false;
        }
    }

    private static boolean startQuietly(android.app.Activity host, Intent it) {
        try {
            host.startActivity(it);
            return true;
        } catch (Throwable t) {
            L.w("start aptiv bluetooth: " + t.getMessage());
            return false;
        }
    }

    /** 跳系统时间设置（时钟组件点击） */
    public void openTimeSettings(android.app.Activity host) {
        try {
            host.startActivity(new Intent(Settings.ACTION_DATE_SETTINGS));
        } catch (Throwable t) {
            L.e("open time settings", t);
        }
    }

    public void stop() {
        try { ctx.unregisterReceiver(mTimeReceiver); } catch (Throwable ignored) {}
        try { ctx.getContentResolver().unregisterContentObserver(mFormatObserver); } catch (Throwable ignored) {}
        started = false;
    }
}
