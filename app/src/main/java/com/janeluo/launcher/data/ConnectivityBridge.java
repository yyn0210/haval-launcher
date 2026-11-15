package com.janeluo.launcher.data;

import android.Manifest;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import java.util.Set;

import com.janeluo.launcher.util.L;

/**
 * 连接态桥（2026-11-10 顶栏重构）：Wi-Fi / 蓝牙 / 移动网络。
 *
 * 为什么自建而不是只读 VehicleState.bt_connected：
 * 原 adapter 只有「蓝牙电话链路」一个布尔值，Wi-Fi 与蜂窝信号完全缺失；
 * 顶栏要像手机状态栏一样一眼读全连接状态，必须直接读系统服务并订阅变化。
 *
 * 三条数据通道：
 * - Wi-Fi：WIFI_STATE / NETWORK_STATE / RSSI_CHANGED → 开关 + 连接 + 4 格强度；
 * - 蓝牙：ADAPTER_STATE + HFP/A2DP 连接广播 + 已配对设备逐台查连接态 → 开关 + 电话链路 + 手机名；
 *   蓝牙组件与顶栏的「已连接」以 HFP 为准，A2DP 音箱不算手机已连接；
 * - 移动网络：PhoneStateListener(LISTEN_SIGNAL_STRENGTHS) 实时格数；
 *   无 READ_PHONE_STATE 时降级为「制式 + 服务状态」，level 置 -1，UI 不画假格。
 *
 * 所有回调在主线程；仅状态真的变化时才发事件，避免 RSSI 抖动刷屏。
 */
public class ConnectivityBridge {
    private static final long POLL_MS = 60_000L;

    private final Context ctx;
    private final ConnectivityState s = DataHub.get().connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());

    private WifiManager wifi;
    private ConnectivityManager cm;
    private TelephonyManager telephony;
    private BluetoothManager bm;
    private BluetoothAdapter bt;
    private boolean started;
    private boolean signalDenied;
    private PhoneStateListener phoneListener;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            main.postDelayed(this, POLL_MS);
        }
    };

    public ConnectivityBridge(Context c) {
        ctx = c.getApplicationContext();
        wifi = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        telephony = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        bt = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
    }

    public void start() {
        if (started) return;
        started = true;
        IntentFilter f = new IntentFilter();
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.RSSI_CHANGED_ACTION);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        // 电话链路以 HFP 为准：只连 A2DP 音箱不能算「蓝牙电话已连接」。
        f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        try {
            ctx.registerReceiver(receiver, f);
        } catch (Throwable t) {
            L.e("register connectivity receiver", t);
        }
        listenSignal();
        refresh();
        main.removeCallbacks(poll);
        main.postDelayed(poll, POLL_MS);
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(a)
                    || WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(a)
                    || WifiManager.RSSI_CHANGED_ACTION.equals(a)
                    || ConnectivityManager.CONNECTIVITY_ACTION.equals(a)) {
                String before = signature();
                readWifi();
                readMobile();
                emitIfChanged(before, EventConstant.SETTING_WLAN_STATE);
            } else {
                String before = signature();
                readBt();
                emitIfChanged(before, EventConstant.SETTING_BT_STATE);
            }
        }
    };

    /**
     * 信号格实时回调；无权限时不注册，退回 60s 轮询的制式/服务状态。
     * 实车 2026-11-12 探针：启动时还没 READ_PHONE_STATE（之后才 grant），
     * 原实现只在 start() 试一次，之后永远不再注册 → 顶栏信号格恒 unknown。
     * 因此 refresh() 每 60s 会重试，权限到位即接管。
     */
    private void listenSignal() {
        if (telephony == null || phoneListener != null) return;
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            if (!signalDenied) {
                signalDenied = true;
                L.i("connectivity: no READ_PHONE_STATE, signal level falls back to unknown");
            }
            return;
        }
        signalDenied = false;
        try {
            phoneListener = new PhoneStateListener() {
                @Override public void onSignalStrengthsChanged(SignalStrength ss) {
                    updateMobile(ss);
                }
            };
            telephony.listen(phoneListener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS);
            L.i("connectivity: signal listener registered");
        } catch (Throwable t) {
            signalDenied = true;
            L.w("connectivity: listen signal failed: " + t);
        }
    }

    public void stop() {
        main.removeCallbacks(poll);
        try { ctx.unregisterReceiver(receiver); } catch (Throwable ignored) {}
        if (telephony != null && phoneListener != null) {
            try { telephony.listen(phoneListener, PhoneStateListener.LISTEN_NONE); } catch (Throwable ignored) {}
        }
        phoneListener = null;
        started = false;
    }

    /** 全量刷新（启动 / 轮询 / 外部请求）。 */
    public void refresh() {
        // 权限后授予补偿：监听器未注册时每次轮询重试（listenSignal 内部有权限门禁）
        if (phoneListener == null) listenSignal();
        String before = signature();
        readWifi();
        readBt();
        readMobile();
        emitIfChanged(before, EventConstant.SETTING_CHANGE_STATE);
    }

    // ---------------- Wi-Fi ----------------

    private void readWifi() {
        if (wifi == null) {
            s.wifiEnabled = false;
            s.wifiConnected = false;
            s.wifiLevel = 0;
            return;
        }
        try {
            int st = wifi.getWifiState();
            s.wifiEnabled = st == WifiManager.WIFI_STATE_ENABLED
                    || st == WifiManager.WIFI_STATE_ENABLING;
            NetworkInfo ni = cm == null ? null : cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
            boolean connected = ni != null && ni.isConnected();
            int rssi = 0;
            if (connected) {
                WifiInfo info = wifi.getConnectionInfo();
                if (info != null && info.getNetworkId() != -1) rssi = info.getRssi();
            }
            s.wifiConnected = connected;
            s.wifiLevel = connected ? rssiToLevel(rssi) : 0;
        } catch (Throwable t) {
            L.w("connectivity wifi: " + t.getMessage());
        }
    }

    /** RSSI → 4 格（手机状态栏同款阈值，-55/-67/-78/-88 dBm）。 */
    private static int rssiToLevel(int rssi) {
        if (rssi >= -55) return 4;
        if (rssi >= -67) return 3;
        if (rssi >= -78) return 2;
        if (rssi >= -88) return 1;
        return 0;
    }

    // ---------------- 蓝牙 ----------------

    /**
     * 一次读全：开关、HFP 电话链路、已连手机名、音频链路。
     *
     * 2026-11-13 蓝牙组件重构：此前只看 A2DP/HEADSET 的聚合连接态，
     * 连上蓝牙音箱也会被当成「手机已连接」；而安卓设置页与安波福蓝牙电话
     * （com.gwmv3.bluetooth）都以 HFP 电话链路为准。这里改为遍历已配对设备、
     * 用 BluetoothManager 精确查 HFP 连接态，并把手机名直接带进状态模型，
     * 组件不再依赖 car.basic.bt_device_name 才能显示设备名。
     */
    private void readBt() {
        if (bt == null) {
            s.btEnabled = false;
            s.btConnected = false;
            s.btPhoneConnected = false;
            s.btDeviceName = "";
            return;
        }
        try {
            s.btEnabled = bt.isEnabled();
            if (!s.btEnabled) {
                s.btConnected = false;
                s.btPhoneConnected = false;
                s.btDeviceName = "";
                return;
            }
            BluetoothDevice phone = firstConnected(BluetoothProfile.HEADSET);
            s.btPhoneConnected = phone != null;
            s.btDeviceName = phone == null ? "" : deviceName(phone);
            // 顶栏的「蓝牙已连接」仍包含音频设备；蓝牙组件只认 btPhoneConnected。
            s.btConnected = s.btPhoneConnected
                    || profileConnected(BluetoothProfile.A2DP)
                    || profileConnected(BluetoothProfile.HEADSET);
        } catch (Throwable t) {
            L.w("connectivity bt: " + t.getMessage());
        }
    }

    /** 已配对设备中第一个处于指定 profile 连接态的设备（HFP 连接必然已配对）。 */
    private BluetoothDevice firstConnected(int profile) {
        try {
            Set<BluetoothDevice> bonded = bt.getBondedDevices();
            if (bonded == null) return null;
            for (BluetoothDevice d : bonded) {
                if (d != null && connectionState(d, profile) == BluetoothProfile.STATE_CONNECTED) {
                    return d;
                }
            }
        } catch (Throwable t) {
            L.w("connectivity bt bonded: " + t.getMessage());
        }
        return null;
    }

    private int connectionState(BluetoothDevice d, int profile) {
        try {
            if (bm != null) return bm.getConnectionState(d, profile);
            return bt.getProfileConnectionState(profile);
        } catch (Throwable t) {
            return BluetoothProfile.STATE_DISCONNECTED;
        }
    }

    private static String deviceName(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null ? "" : n.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean profileConnected(int id) {
        try {
            return bt.getProfileConnectionState(id) == BluetoothProfile.STATE_CONNECTED;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- 移动网络 ----------------

    private void readMobile() {
        if (telephony == null) {
            s.mobileAvailable = false;
            s.mobileRegistered = false;
            s.mobileLevel = ConnectivityState.LEVEL_UNKNOWN;
            s.mobileType = "";
            return;
        }
        try {
            s.mobileAvailable = telephony.getPhoneType() != TelephonyManager.PHONE_TYPE_NONE;
            if (!s.mobileAvailable) return;
            s.mobileType = typeLabel(telephony.getNetworkType());
            boolean registered = false;
            if (!signalDenied) {
                try {
                    ServiceState ss = telephony.getServiceState();
                    registered = ss != null && ss.getState() == ServiceState.STATE_IN_SERVICE;
                } catch (Throwable ignored) {}
            }
            s.mobileRegistered = registered;
            if (signalDenied) {
                s.mobileLevel = ConnectivityState.LEVEL_UNKNOWN;
            } else {
                readSignalLevel();
            }
        } catch (Throwable t) {
            L.w("connectivity mobile: " + t.getMessage());
        }
    }

    /**
     * 直接读当前 SignalStrength（API 28 起公开）。
     * 不能只依赖 PhoneStateListener：部分车机/模拟器的 telephony.registry 不向
     * 普通应用派发 LISTEN_SIGNAL_STRENGTHS，轮询兜底才能保证顶栏有首帧格数。
     */
    private void readSignalLevel() {
        try {
            SignalStrength ss = telephony.getSignalStrength();
            if (ss == null) return;
            int level = ss.getLevel();
            if (level >= 0) s.mobileLevel = Math.max(0, Math.min(4, level));
        } catch (SecurityException se) {
            signalDenied = true;
            s.mobileLevel = ConnectivityState.LEVEL_UNKNOWN;
            L.w("connectivity: signal denied: " + se.getMessage());
        } catch (Throwable ignored) {}
    }

    /** PhoneStateListener 回调：只更新格数（服务状态由轮询兜底）。 */
    private void updateMobile(SignalStrength ss) {
        if (telephony == null || ss == null) return;
        String before = signature();
        int level;
        try {
            level = ss.getLevel();
        } catch (Throwable t) {
            level = ConnectivityState.LEVEL_UNKNOWN;
        }
        s.mobileAvailable = true;
        if (s.mobileType.isEmpty()) s.mobileType = typeLabel(telephony.getNetworkType());
        s.mobileLevel = Math.max(0, Math.min(4, level));
        if (s.mobileLevel > 0) s.mobileRegistered = true;
        emitIfChanged(before, EventConstant.SETTING_CHANGE_STATE);
    }

    /** 制式标签（compileSdk 28 无 NETWORK_TYPE_NR 常量，20 直接按 5G 处理）。 */
    private static String typeLabel(int type) {
        switch (type) {
            case 20: return "5G";   // NETWORK_TYPE_NR
            case 19: return "4G+";  // NETWORK_TYPE_LTE_CA
            case 13: return "4G";   // LTE
            case 15: case 10: case 9: case 8: case 3: return "3G"; // HSPAP/HSPA/HSDPA/HSUPA/UMTS
            case 2: case 1: case 16: return "2G";                  // EDGE/GPRS/GSM
            default: return "";
        }
    }

    // ---------------- 变化检测 ----------------

    private String signature() {
        return (s.wifiEnabled ? 1 : 0) + "/" + (s.wifiConnected ? 1 : 0) + "/" + s.wifiLevel
                + "/" + (s.btEnabled ? 1 : 0) + "/" + (s.btConnected ? 1 : 0)
                + "/" + (s.btPhoneConnected ? 1 : 0) + "/" + (s.btDeviceName == null ? "" : s.btDeviceName)
                + "/" + (s.mobileAvailable ? 1 : 0) + "/" + (s.mobileRegistered ? 1 : 0)
                + "/" + s.mobileLevel + "/" + s.mobileType;
    }

    private void emitIfChanged(String before, int eventId) {
        if (!signature().equals(before)) EventCenter.sendEvent(eventId);
    }
}
