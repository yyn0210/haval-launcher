package com.janeluo.launcher.data;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.janeluo.launcher.data.adapter.AptivFunctionClient;
import com.janeluo.launcher.util.L;

import org.json.JSONObject;

/**
 * 越野数据桥（2026-11-10 重构）。
 *
 * 数据源：
 *  - 姿态/方位：高德车机广播 AUTONAVI_STANDARD_BROADCAST_SEND
 *    KEY_TYPE=10066 → slopeValid/slopeValue/rollValue；KEY_TYPE=10065 → bearing；
 *    无效时回落 Settings.System slope_value/roll_value（原桌面 OffRoadPresenter 同语义）。
 *  - 海拔/气压/驾驶模式：AptivCarSettingFunction 轮询（整车不主动回调）。
 *  - 扭矩：4WD 轴扭矩（function 193/194）优先；本车不可用时改用发动机净扭矩
 *    （VHAL EMS_NET_ENGINE_TRQ），最后是估算扭矩（BCM_ESTIMATED_TORQUE）。
 *  - 差速锁：实车 187/188/189/190/191/197/198 全部 NOT_EXIST，已彻底移除。
 *
 * 无效值语义（探针实测）：-128 字节哨兵、65535 胎压哨兵、state≠64 不可用；
 * 一律置 valid=false 由 UI 显示「—」，不伪造 0。
 */
public class OffroadBridge {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AptivFunctionClient aptiv = AptivFunctionClient.get();
    private volatile boolean demo;
    private volatile boolean started;
    private boolean pushScheduled;

    private static final int[] FUNCTION_IDS = {
            AptivFunctionClient.F_DRIVING_MODE_DIS,
            AptivFunctionClient.F_DRIVING_MODE_OPTION,
            AptivFunctionClient.F_BAROMETER,
            AptivFunctionClient.F_ALTITUDE,
            // 轴扭矩：仅 4WD 车型（大狗/坦克）可用；本车 state=16，UI 自动隐藏
            AptivFunctionClient.F_FRONT_AXLE_TORQUE,
            AptivFunctionClient.F_REAR_AXLE_TORQUE,
    };

    private final Runnable pushRunnable = () -> {
        pushScheduled = false;
        EventCenter.sendEvent(EventConstant.EVENT_OFFROAD_STATE, DataHub.get().offroad);
    };

    private final AptivFunctionClient.Listener functionListener = this::onFunction;
    private final AptivFunctionClient.PowertrainListener powertrainListener = this::onPowertrain;

    // ---- GPS 高程（原车 OffRoadVehicleWidget 的海拔来源是 NMEA/GPS，而不是 function 196） ----
    private LocationManager locationManager;
    private LocationListener altitudeListener;
    private boolean altitudeRetryScheduled;
    /** 上次海拔定位注册失败原因（permission/provider），避免每分钟重复刷日志。 */
    private String altitudeFailure;

    public OffroadBridge(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (started) return;
        started = true;
        try {
            ctx.registerReceiver(amapReceiver, new IntentFilter("AUTONAVI_STANDARD_BROADCAST_SEND"));
        } catch (Throwable t) {
            L.e("offroad register amap", t);
        }
        readAttitudeSettings();
        startAltitudeUpdates();
        aptiv.attach(ctx);
        aptiv.register(FUNCTION_IDS);
        aptiv.addListener(functionListener);
        aptiv.setPowertrainListener(powertrainListener);
        DataHub.get().offroad.available = aptiv.available();
    }

    public void stop() {
        if (!started) return;
        started = false;
        aptiv.removeListener(functionListener);
        aptiv.setPowertrainListener(null);
        stopAltitudeUpdates();
        main.removeCallbacks(altitudeRetry);
        altitudeRetryScheduled = false;
        try { ctx.unregisterReceiver(amapReceiver); } catch (Throwable ignored) {}
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            fillDemo();
        } else {
            // reset 后 Aptiv 只在值变化时回调；补发最近一次真实值，避免演示残留被清空后不恢复
            aptiv.replay();
            aptiv.replayPowertrain();
            // reset 会清掉 altitudeValid；静止时下一次 GPS 回调可能很久才来，先吃 lastKnown
            startAltitudeUpdates();
            applyLastKnownAltitude();
        }
    }

    public boolean realAvailable() { return aptiv.available(); }

    // ---------------- Aptiv function ----------------

    private void onFunction(int id, int value, int statePacked) {
        OffroadState s = DataHub.get().offroad;
        s.available = true;
        int st = AptivFunctionClient.state(statePacked);
        boolean normal = statePacked < 0 || st == AptivFunctionClient.STATE_NORMAL;
        boolean rawValid = normal
                && value != Integer.MIN_VALUE
                && value != AptivFunctionClient.VALUE_BYTE_INVALID
                && value != AptivFunctionClient.VALUE_U16_INVALID;
        boolean changed = false;
        switch (id) {
            case AptivFunctionClient.F_DRIVING_MODE_DIS: {
                boolean ok = rawValid && value >= 0 && value <= 45;
                if (s.drivingModeValid != ok || (ok && s.drivingMode != value)) {
                    s.drivingModeValid = ok;
                    s.drivingMode = value;
                    changed = true;
                }
                break;
            }
            case AptivFunctionClient.F_DRIVING_MODE_OPTION:
                if (rawValid && value >= 0 && s.drivingModeOption != value) {
                    s.drivingModeOption = value;
                    changed = true;
                }
                break;
            case AptivFunctionClient.F_BAROMETER: {
                // 原始 0..254 映射 0.59kPa/LSB → hPa（171 → 1009 hPa）
                boolean ok = rawValid && value >= 0 && value <= 254;
                int hpa = ok ? Math.round(value * 0.59f * 10f) : 0;
                if (s.baroValid != ok || (ok && s.baroHpa != hpa)) {
                    s.baroValid = ok;
                    s.baroHpa = hpa;
                    changed = true;
                }
                break;
            }
            case AptivFunctionClient.F_ALTITUDE: {
                boolean ok = rawValid && value >= -500 && value <= 9000;
                if (s.altitudeValid != ok || (ok && s.altitude != value)) {
                    s.altitudeValid = ok;
                    s.altitude = value;
                    changed = true;
                }
                break;
            }
            case AptivFunctionClient.F_FRONT_AXLE_TORQUE: {
                boolean ok = rawValid && value >= 0 && value <= 100;
                if (s.frontAxleTorqueValid != ok || (ok && s.frontAxleTorque != value)) {
                    s.frontAxleTorqueValid = ok;
                    s.frontAxleTorque = ok ? value : 0;
                    recomputeTorque(s);
                    changed = true;
                }
                break;
            }
            case AptivFunctionClient.F_REAR_AXLE_TORQUE: {
                boolean ok = rawValid && value >= 0 && value <= 100;
                if (s.rearAxleTorqueValid != ok || (ok && s.rearAxleTorque != value)) {
                    s.rearAxleTorqueValid = ok;
                    s.rearAxleTorque = ok ? value : 0;
                    recomputeTorque(s);
                    changed = true;
                }
                break;
            }
            default:
                return;
        }
        if (changed) {
            s.hasData = true;
            schedulePush();
        }
    }

    // ---------------- 动力变量（VHAL） ----------------

    private void onPowertrain(float torqueNm, float torquePct, int rpm) {
        OffroadState s = DataHub.get().offroad;
        // 量纲兜底：部分 VHAL 实现把 Nm 放大 10 倍（0.1Nm/LSB）。H6 最大扭矩 ~325Nm，
        // 绝对值 1500-15000 之间几乎只可能是 0.1Nm 量纲，归一化后再判有效。
        if (finite(torqueNm) && Math.abs(torqueNm) > 1500f && Math.abs(torqueNm) < 15000f) {
            torqueNm /= 10f;
        }
        boolean nmOk = finite(torqueNm) && torqueNm > -500f && torqueNm < 1500f;
        boolean pctOk = finite(torquePct) && torquePct >= 0f && torquePct <= 100f;
        boolean rpmOk = rpm >= 0 && rpm <= 12000;
        boolean changed = s.engineTorqueValid != nmOk
                || s.estimatedTorqueValid != pctOk
                || s.engineRpmValid != rpmOk
                || (nmOk && Math.abs(s.engineTorqueNm - torqueNm) >= 0.5f)
                || (pctOk && Math.abs(s.estimatedTorquePct - torquePct) >= 0.5f)
                || (rpmOk && s.engineRpm != rpm);
        if (!changed) return;
        s.engineTorqueValid = nmOk;
        s.engineTorqueNm = nmOk ? torqueNm : 0;
        s.estimatedTorqueValid = pctOk;
        s.estimatedTorquePct = pctOk ? torquePct : 0;
        s.engineRpmValid = rpmOk;
        s.engineRpm = rpmOk ? rpm : 0;
        recomputeTorque(s);
        s.hasData = true;
        schedulePush();
    }

    /** 统一扭矩展示值：4WD 轴扭矩优先（与四轮扭矩环一致），其次发动机净扭矩，最后估算扭矩。 */
    private static void recomputeTorque(OffroadState s) {
        s.torqueValid = false;
        s.torqueSource = OffroadState.TORQUE_NONE;
        s.torqueUnit = "Nm";
        s.torqueValue = 0;
        s.torqueFraction = 0;
        if (s.frontAxleTorqueValid || s.rearAxleTorqueValid) {
            int max = Math.max(s.frontAxleTorqueValid ? s.frontAxleTorque : 0,
                    s.rearAxleTorqueValid ? s.rearAxleTorque : 0);
            s.torqueValid = true;
            s.torqueSource = OffroadState.TORQUE_AXLE;
            s.torqueUnit = "%";
            s.torqueValue = max;
            s.torqueFraction = clamp01(max / 100f);
        } else if (s.engineTorqueValid) {
            s.torqueValid = true;
            s.torqueSource = OffroadState.TORQUE_ENGINE;
            s.torqueUnit = "Nm";
            s.torqueValue = s.engineTorqueNm;
            s.torqueFraction = clamp01(s.engineTorqueNm / 400f);
        } else if (s.estimatedTorqueValid) {
            s.torqueValid = true;
            s.torqueSource = OffroadState.TORQUE_ESTIMATED;
            s.torqueUnit = "%";
            s.torqueValue = s.estimatedTorquePct;
            s.torqueFraction = clamp01(s.estimatedTorquePct / 100f);
        }
    }

    private static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    // ---------------- 高德广播（姿态/方位） ----------------

    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                int type = intent.getIntExtra("KEY_TYPE", -1);
                String loc = intent.getStringExtra("EXTRA_LOCATION_INFO");
                if (loc == null) return;
                JSONObject o = new JSONObject(loc);
                OffroadState s = DataHub.get().offroad;
                boolean changed = false;
                if (type == 10066 || o.has("slopeValue")) {
                    boolean slopeValid = o.optBoolean("slopeValid", true);
                    double slope = o.optDouble("slopeValue", Double.NaN);
                    double roll = o.optDouble("rollValue", Double.NaN);
                    if (slopeValid && !Double.isNaN(slope) && !Double.isNaN(roll)
                            && slope > -9999 && roll > -9999) {
                        s.slopeValid = true;
                        s.rollValid = true;
                        s.slope = (float) slope;
                        s.roll = (float) roll;
                    } else {
                        readAttitudeSettings();
                    }
                    changed = true;
                }
                if (type == 10065 || o.has("bearing")) {
                    double b = o.optDouble("bearing", Double.NaN);
                    if (!Double.isNaN(b)) {
                        s.bearingValid = true;
                        s.bearing = (float) ((b % 360 + 360) % 360);
                        changed = true;
                    }
                }
                if (changed) {
                    s.hasData = true;
                    schedulePush();
                }
            } catch (Throwable t) {
                L.e("offroad amap parse", t);
            }
        }
    };

    // ---------------- GPS 高程 ----------------

    /**
     * 实车 2026-11-12 探针：function 196 恒 -128（state=NORMAL 但值无效），
     * 而原车越野卡的海拔来自 GPS（OffRoadVehicleWidget 解析 RMC/GGA）。
     * 这里订阅 GPS/PASSIVE 定位，取 Location.getAltitude()（WGS84 米，海拔无需 GCJ 转换）。
     * 权限可能晚于启动授予，未注册成功时每 60s 重试。
     */
    private void startAltitudeUpdates() {
        if (!started || altitudeListener != null) return;
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            if (!"permission".equals(altitudeFailure)) {
                altitudeFailure = "permission";
                L.i("offroad altitude: no location permission, retry every 60s");
            }
            scheduleAltitudeRetry();
            return;
        }
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { scheduleAltitudeRetry(); return; }
        locationManager = lm;
        altitudeListener = new LocationListener() {
            @Override public void onLocationChanged(Location location) { applyAltitude(location); }
            @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        // 先吃一次最近 fix，卡片不必等下一次定位回调
        applyLastKnownAltitude();
        boolean requested = false;
        String[] providers = {LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER};
        for (String p : providers) {
            try {
                if (!lm.isProviderEnabled(p)) continue;
                lm.requestLocationUpdates(p, 10_000L, 20f, altitudeListener, main.getLooper());
                requested = true;
            } catch (Throwable t) {
                L.w("offroad altitude: request " + p + " failed " + t.getMessage());
            }
        }
        if (requested) {
            altitudeFailure = null;
            L.i("offroad altitude: gps updates requested");
        } else {
            if (!"provider".equals(altitudeFailure)) {
                altitudeFailure = "provider";
                L.i("offroad altitude: no provider requestable, retry every 60s");
            }
            stopAltitudeUpdates();
            scheduleAltitudeRetry();
        }
    }

    private final Runnable altitudeRetry = () -> {
        altitudeRetryScheduled = false;
        startAltitudeUpdates();
    };

    private void scheduleAltitudeRetry() {
        if (!started || altitudeRetryScheduled) return;
        altitudeRetryScheduled = true;
        main.postDelayed(altitudeRetry, 60_000L);
    }

    private void stopAltitudeUpdates() {
        if (locationManager != null && altitudeListener != null) {
            try { locationManager.removeUpdates(altitudeListener); } catch (Throwable ignored) {}
        }
        altitudeListener = null;
        locationManager = null;
    }

    /** 读最近一次 GPS fix 的海拔（启动/退出演示后立即恢复，不必等下一次回调）。 */
    private void applyLastKnownAltitude() {
        try {
            LocationManager lm = locationManager;
            if (lm == null) lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            // 超过 2h 的缓存可能是上一次出行的海拔，宁可不显示等新 fix
            if (last != null && last.getTime() > 0
                    && System.currentTimeMillis() - last.getTime() < 2 * 60 * 60 * 1000L) {
                applyAltitude(last);
            }
        } catch (Throwable ignored) {}
    }

    private void applyAltitude(Location l) {
        if (l == null || !l.hasAltitude()) return;
        double alt = l.getAltitude();
        if (Double.isNaN(alt) || alt < -500d || alt > 9000d) return;
        int m = (int) Math.round(alt);
        OffroadState s = DataHub.get().offroad;
        if (s.altitudeValid && s.altitude == m) return;
        s.altitudeValid = true;
        s.altitude = m;
        s.hasData = true;
        schedulePush();
    }

    /** Settings.System 姿态/方位兜底（原桌面 OffRoadPresenter 语义，-9999 = 无效） */
    private void readAttitudeSettings() {
        try {
            int roll = Settings.System.getInt(ctx.getContentResolver(), "roll_value", -9999);
            int slope = Settings.System.getInt(ctx.getContentResolver(), "slope_value", -9999);
            OffroadState s = DataHub.get().offroad;
            if (roll != -9999 && slope != -9999) {
                s.rollValid = true;
                s.slopeValid = true;
                s.roll = roll;
                s.slope = slope;
                s.hasData = true;
            }
            // 原桌面 OffRoadPresenter 同源：bearing_angle 为 float，无广播时兜底
            try {
                float b = Settings.System.getFloat(ctx.getContentResolver(), "bearing_angle", -9999f);
                if (b > -9999f) {
                    s.bearingValid = true;
                    s.bearing = (b % 360f + 360f) % 360f;
                    s.hasData = true;
                }
            } catch (Throwable ignored) {}
            if (s.hasData) schedulePush();
        } catch (Throwable t) {
            L.e("offroad settings attitude", t);
        }
    }

    private void schedulePush() {
        if (pushScheduled) return;
        pushScheduled = true;
        main.postDelayed(pushRunnable, 120); // 一轮轮询多 function 合并为一次刷新
    }

    /** 演示数据：与探针实车量纲一致（hPa/m/度/Nm）；轴扭矩故意留空，演示真实能力边界。 */
    private void fillDemo() {
        OffroadState s = DataHub.get().offroad;
        s.hasData = true;
        s.available = true;
        s.slopeValid = true; s.slope = 12f;
        s.rollValid = true; s.roll = -3f;
        s.bearingValid = true; s.bearing = 269f;
        s.altitudeValid = true; s.altitude = 1280;
        s.baroValid = true; s.baroHpa = 1009;
        s.drivingModeValid = true; s.drivingMode = 10; // 越野
        s.drivingModeOption = 8;
        s.engineTorqueValid = true; s.engineTorqueNm = 240f;
        s.estimatedTorqueValid = false; s.estimatedTorquePct = 0;
        s.engineRpmValid = true; s.engineRpm = 1800;
        s.frontAxleTorqueValid = false; s.frontAxleTorque = 0;
        s.rearAxleTorqueValid = false; s.rearAxleTorque = 0;
        recomputeTorque(s);
        EventCenter.sendEvent(EventConstant.EVENT_OFFROAD_STATE, s);
    }
}
