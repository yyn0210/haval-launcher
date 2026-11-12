package com.janeluo.launcher.data;

/**
 * 连接态模型（2026-11-10 顶栏重构）：Wi-Fi / 蓝牙 / 移动网络。
 *
 * 与 VehicleState.bt_connected 的区别：后者来自整车 adapter（车机蓝牙电话链路），
 * 这里描述的是「这台车机自己的系统连接」，用于顶栏信号区。
 * level = -1 表示「有网络但读不到强度」（权限/机型限制），UI 只显示制式，不画假格数。
 */
public class ConnectivityState {
    /** 4 格信号：0=无服务 1..4=有信号；-1=强度未知 */
    public static final int LEVEL_UNKNOWN = -1;

    public boolean wifiEnabled, wifiConnected;
    public int wifiLevel;                       // 0..4

    public boolean btEnabled, btConnected;

    public boolean mobileAvailable;             // 设备具备蜂窝能力
    public boolean mobileRegistered;            // 已注册网络（有服务）
    public int mobileLevel = LEVEL_UNKNOWN;     // -1 未知 / 0..4
    public String mobileType = "";              // "5G" / "4G+" / "4G" / "3G" / "2G"

    public void reset() {
        wifiEnabled = false;
        wifiConnected = false;
        wifiLevel = 0;
        btEnabled = false;
        btConnected = false;
        mobileAvailable = false;
        mobileRegistered = false;
        mobileLevel = LEVEL_UNKNOWN;
        mobileType = "";
    }
}
