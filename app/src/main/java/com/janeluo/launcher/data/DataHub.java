package com.janeluo.launcher.data;

import android.content.Context;
import android.content.SharedPreferences;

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
    public final HvacState hvac = new HvacState();

    private Context mApp;
    private SharedPreferences mSp;
    private MediaBridge mMediaBridge;
    private NaviBridge mNaviBridge;
    private WeatherBridge mWeatherBridge;
    private VehicleBridge mVehicleBridge;
    private HvacBridge mHvacBridge;
    private SysBridge mSysBridge;
    private volatile boolean mAdapterConnected;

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
        mHvacBridge = new HvacBridge(mApp);
        mSysBridge = new SysBridge(mApp);
        mMediaBridge = new MediaBridge(mApp);
        mWeatherBridge = new WeatherBridge(mApp);
        mNaviBridge = new NaviBridge(mApp);

        mVehicleBridge.start();
        mHvacBridge.start();
        mSysBridge.start();
        mMediaBridge.start();
        mWeatherBridge.start();
        mNaviBridge.start();
        applySourceMode();
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }

    /** 车机服务可用性（adapter 连接态） */
    public boolean carAvailable() {
        return mMediaBridge.realAvailable() || mVehicleBridge.realAvailable()
                || GwmAdapterClient.getInstance().isServiceConnected();
    }

    public boolean demoMode() { return mSp != null && mSp.getBoolean("demo_mode", false); }

    public void setDemoMode(boolean on) {
        if (mSp != null) mSp.edit().putBoolean("demo_mode", on).apply();
        applySourceMode();
    }

    /** 演示数据当前是否生效 */
    public boolean demoActive() { return demoMode() && !carAvailable(); }

    /** 演示模式开关变化后重新装配数据源 */
    public void applySourceMode() {
        boolean demo = demoActive();
        if (!demo) {
            // 演示关闭且车机不可用：清空演示数据（避免残留假数据），组件回到空态
            media.reset();
            navi.reset();
            weather.reset();
            vehicle.reset();
            EventCenter.sendEvent(EventConstant.MEDIA_INFO);
            EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE);
            EventCenter.sendEvent(EventConstant.WEATHER_INFO);
            EventCenter.sendEvent(EventConstant.VEHICLE_CAR_STATE);
        }
        mVehicleBridge.setDemo(demo);
        mHvacBridge.setDemo(demo);
        mMediaBridge.setDemo(demo);
        mWeatherBridge.setDemo(demo);
        mNaviBridge.setDemo(demo);
        EventCenter.sendEvent(EventConstant.SETTING_CHANGE_STATE);
    }

    // ---- 桥接访问 ----
    public MediaBridge media() { return mMediaBridge; }
    public NaviBridge navi() { return mNaviBridge; }
    public WeatherBridge weather() { return mWeatherBridge; }
    public VehicleBridge vehicle() { return mVehicleBridge; }
    public HvacBridge hvac() { return mHvacBridge; }
    public SysBridge sys() { return mSysBridge; }
    public Context appContext() { return mApp; }

    /** 驾驶安全锁：车速 > 5km/h（无车机数据时由演示数据或 0 判定） */
    public boolean drivingLocked() { return vehicle().currentSpeed() > 5; }

    /** 首次启动（引导默认桌面对话框只出现一次） */
    public boolean firstBootDone() { return mSp != null && mSp.getBoolean("first_boot_done", false); }
    public void markFirstBootDone() { if (mSp != null) mSp.edit().putBoolean("first_boot_done", true).apply(); }

    private DataHub() {}
}
