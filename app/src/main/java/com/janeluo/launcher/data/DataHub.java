package com.janeluo.launcher.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.janeluo.launcher.data.adapter.AmapMapClient;
import com.janeluo.launcher.data.adapter.AptivFunctionClient;
import com.janeluo.launcher.data.adapter.AptivHvacClient;
import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.util.L;

/**
 * 数据中枢：持有全部状态模型与桥接实例，管理车机可用性 / 演示模式 / 驾驶锁判定。
 * 演示数据源仅当「车机服务不可用 ∧ 用户在 P6 打开演示模式（默认关）」时生效；
 * 任一真实服务恢复连接即以真实数据为准。
 */
public final class DataHub {
    private static final DataHub sHub = new DataHub();
    public static DataHub get() { return sHub; }

    public final MediaState media = new MediaState();
    public final NaviState navi = new NaviState();
    public final WeatherState weather = new WeatherState();
    public final VehicleState vehicle = new VehicleState();
    public final OffroadState offroad = new OffroadState();
    public final HvacState hvac = new HvacState();
    public final ConnectivityState connectivity = new ConnectivityState();
    public final VehicleSettingState vehicleSetting = new VehicleSettingState();

    private Context mApp;
    private SharedPreferences mSp;
    private MediaBridge mMediaBridge;
    private NaviBridge mNaviBridge;
    private WeatherBridge mWeatherBridge;
    private VehicleBridge mVehicleBridge;
    private OffroadBridge mOffroadBridge;
    private HvacBridge mHvacBridge;
    private SysBridge mSysBridge;
    private ConnectivityBridge mConnectivityBridge;
    private VehicleSettingBridge mVehicleSettingBridge;
    private volatile boolean mAdapterConnected;
    private Boolean mLastDemoActive;

    public void init(Context app) {
        if (mApp != null) return;
        mApp = app.getApplicationContext();
        mSp = mApp.getSharedPreferences("h6_launcher_settings", Context.MODE_PRIVATE);

        GwmAdapterClient client = GwmAdapterClient.getInstance();
        client.init(mApp);
        client.registerServiceStateListener(new GwmAdapterClient.ServiceStateListener() {
            @Override public void onServiceConnected() {
                mAdapterConnected = true;
                L.i("adapter connected — real data path");
                applySourceMode();
                EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
            }
            @Override public void onServiceDisconnected() {
                mAdapterConnected = false;
                L.w("adapter disconnected");
                applySourceMode();
            }
        });
        client.connectServer(null, null);

        mVehicleBridge = new VehicleBridge(mApp);
        mOffroadBridge = new OffroadBridge(mApp);
        mHvacBridge = new HvacBridge(mApp);
        mSysBridge = new SysBridge(mApp);
        mMediaBridge = new MediaBridge(mApp);
        mWeatherBridge = new WeatherBridge(mApp);
        mNaviBridge = new NaviBridge(mApp);
        mConnectivityBridge = new ConnectivityBridge(mApp);
        mVehicleSettingBridge = new VehicleSettingBridge(mApp);

        AptivFunctionClient.get().attach(mApp);
        AptivFunctionClient.get().setAvailabilityListener(this::applySourceMode);
        AmapMapClient.get().attach(mApp);
        mVehicleBridge.start();
        mOffroadBridge.start();
        mHvacBridge.start();
        mSysBridge.start();
        mMediaBridge.start();
        mWeatherBridge.start();
        mNaviBridge.start();
        mConnectivityBridge.start();
        mVehicleSettingBridge.start();
        applySourceMode();
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }

    /** 车机服务可用性（adapter 连接态；Aptiv function 通路也算真实数据可用） */
    public boolean carAvailable() {
        return mMediaBridge.realAvailable() || mVehicleBridge.realAvailable()
                || GwmAdapterClient.getInstance().isServiceConnected()
                || AptivFunctionClient.get().available()
                || AptivHvacClient.get().available();
    }

    public boolean demoMode() { return mSp != null && mSp.getBoolean("demo_mode", false); }

    public void setDemoMode(boolean on) {
        if (mSp != null) mSp.edit().putBoolean("demo_mode", on).apply();
        applySourceMode();
    }

    /** 顶部下拉面板：true=系统通知栏（默认），false=桌面控制中心。 */
    public boolean pullSystemPanel() { return mSp == null || mSp.getBoolean("pull_system_panel", true); }

    public void setPullSystemPanel(boolean on) {
        if (mSp != null) mSp.edit().putBoolean("pull_system_panel", on).apply();
    }

    /** 演示数据当前是否生效 */
    public boolean demoActive() { return demoMode() && !carAvailable(); }

    /** 演示模式开关变化后重新装配数据源 */
    public void applySourceMode() {
        boolean demo = demoActive();
        boolean leavingDemo = Boolean.TRUE.equals(mLastDemoActive) && !demo;
        mLastDemoActive = demo;
        if (leavingDemo) {
            // 仅在「演示 → 真实」切换时清空演示残留；首次启动/adapter 重连不清真实初值
            media.reset();
            navi.reset();
            weather.reset();
            vehicle.reset();
            offroad.reset();
            hvac.reset();
            vehicleSetting.reset();
            EventCenter.sendEvent(EventConstant.MEDIA_INFO);
            EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE);
            EventCenter.sendEvent(EventConstant.WEATHER_INFO);
            EventCenter.sendEvent(EventConstant.VEHICLE_CAR_STATE);
            EventCenter.sendEvent(EventConstant.EVENT_OFFROAD_STATE, offroad);
            EventCenter.sendEvent(EventConstant.EVENT_VEHICLE_SETTING, vehicleSetting);
        }
        mVehicleBridge.setDemo(demo);
        mOffroadBridge.setDemo(demo);
        mHvacBridge.setDemo(demo);
        mMediaBridge.setDemo(demo);
        mWeatherBridge.setDemo(demo);
        mNaviBridge.setDemo(demo);
        mVehicleSettingBridge.setDemo(demo);
        if (!demo) {
            // 真实源：主动补拉初值（adapter 重连不补初值；Aptiv 只在变化时回调）
            mVehicleBridge.refresh();
            mHvacBridge.refresh();
        }
        // 源状态确定后统一刷新空调 UI（supported 已由 setDemo/refresh 更新）
        EventCenter.sendEvent(EventConstant.V3_HVAC_POWER, hvac);
        EventCenter.sendEvent(EventConstant.SETTING_CHANGE_STATE);
    }

    // ---- 桥接访问 ----
    public MediaBridge media() { return mMediaBridge; }
    public NaviBridge navi() { return mNaviBridge; }
    public WeatherBridge weather() { return mWeatherBridge; }
    public VehicleBridge vehicle() { return mVehicleBridge; }
    public OffroadBridge offroad() { return mOffroadBridge; }
    public HvacBridge hvac() { return mHvacBridge; }
    public SysBridge sys() { return mSysBridge; }
    public ConnectivityBridge connectivity() { return mConnectivityBridge; }
    public VehicleSettingBridge vehicleSetting() { return mVehicleSettingBridge; }
    public Context appContext() { return mApp; }

    /** 驾驶安全锁：车速 > 5km/h（无车机数据时由演示数据或 0 判定） */
    public boolean drivingLocked() { return vehicle().currentSpeed() > 5; }

    /** 首次启动（引导默认桌面对话框只出现一次） */
    public boolean firstBootDone() { return mSp != null && mSp.getBoolean("first_boot_done", false); }
    public void markFirstBootDone() { if (mSp != null) mSp.edit().putBoolean("first_boot_done", true).apply(); }

    private DataHub() {}
}
