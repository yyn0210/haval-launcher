package com.janeluo.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.util.L;

/**
 * 空调桥：收敛 car.hvac.* 写入与 V3 事件 10053-10066 回读（§7.1）。
 * 所有写入走「读取-回读-确认」闭环：setData 后进入 pending（≥300ms loading），
 * 仅当订阅回读值生效才变更 UI 状态并推送 V3 事件；超时/失败回弹。
 * 空调为行车核心功能，不受驾驶锁限制。
 */
public class HvacBridge {
    private final Context ctx;
    private final GwmAdapterClient client = GwmAdapterClient.getInstance();
    private final Handler main = new Handler(Looper.getMainLooper());
    protected volatile boolean demo;
    private volatile boolean started;

    // car.hvac.* 键（CTL-04 + §7.1）
    public static final String K_POWER = "car.hvac.power_mode";
    public static final String K_FAN = "car.hvac.fan_speed";
    public static final String K_DRIVER_TEMP = "car.hvac.driver_temperature_stepless";
    public static final String K_PASS_TEMP = "car.hvac.passenger_temperature";
    public static final String K_FRONT_DEFROST = "car.hvac.front_defrost";
    public static final String K_REAR_DEFROST = "car.hvac.rear_defrost";
    public static final String K_CYCLE = "car.hvac.cycle_mode";
    public static final String K_AQS = "car.hvac.aqs_enable";
    public static final String K_SEAT_HEAT_D = "car.comfort_setting.driver_seat_heat_level";
    public static final String K_SEAT_HEAT_P = "car.comfort_setting.passenger_seat_heat_level";
    public static final String K_SEAT_VENT_D = "car.comfort_setting.driver_seat_ventilation_level";
    public static final String K_SEAT_VENT_P = "car.comfort_setting.passenger_seat_ventilation_level";

    private static final String[] KEYS = {
            K_POWER, K_FAN, K_DRIVER_TEMP, K_PASS_TEMP, K_FRONT_DEFROST, K_REAR_DEFROST,
            K_CYCLE, K_AQS, K_SEAT_HEAT_D, K_SEAT_HEAT_P, K_SEAT_VENT_D, K_SEAT_VENT_P,
    };
    private static final long CONFIRM_TIMEOUT_MS = 1500;
    private static final long POLL_INTERVAL_MS = 200;
    private static final long MIN_PENDING_MS = 300;

    public HvacBridge(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (started) return;
        started = true;
        client.registerDataChangeListener(KEYS, new GwmAdapterClient.DataChangeListener() {
            @Override public void onChanged(String key, String value) { onReadBack(key, value); }
            @Override public void onChanged(String key, String value, android.os.Bundle b) { onReadBack(key, value); }
        });
        String[] values = client.getData(KEYS);
        if (values != null) {
            for (int i = 0; i < KEYS.length && i < values.length; i++) {
                if (values[i] != null) onReadBack(KEYS[i], values[i]);
            }
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            DataHub.get().hvac.supported = true;
            pushAll();
        }
    }

    public boolean realAvailable() {
        return GwmAdapterClient.getInstance().isServiceConnected();
    }

    // ================= 写入（读取-回读-确认闭环） =================

    /** 通用写入请求：进入 pending → setData → 轮询回读 → 确认/回弹 */
    public void request(String key, String writeValue, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        if (!st.supported) return;
        // A/C 关闭时仅允许 A/C 总开关（设置入口在 UI 层深链，不经此通道）
        if (!K_POWER.equals(key) && !st.acOn) return;
        st.pendingKey = key;
        st.pendingSinceMs = System.currentTimeMillis();
        pushAll(); // 立即推送，双层显示「写入中…」loading
        boolean ok;
        if (demo || !client.isServiceConnected()) {
            // 演示路径：模拟回读（≥300ms 后确认），闭环节奏一致
            ok = true;
        } else {
            ok = client.setData(key, writeValue);
        }
        if (!ok) { bounce(key); return; }
        final long start = st.pendingSinceMs;
        final String v = writeValue;
        pollConfirm(key, v, confirmed, 0, start);
    }

    private void pollConfirm(final String key, final String expected, final Runnable confirmed, final int attempt, final long startMs) {
        if (attempt > 8) { bounce(key); return; }
        main.postDelayed(() -> {
            // 演示路径：无真实回读，直接确认
            if (demo || !client.isServiceConnected()) {
                applyWrite(key, expected);
                finishPending(key, confirmed);
                return;
            }
            String read = client.getData(key);
            if (expected.equals(read)) {
                applyWrite(key, expected);
                finishPending(key, confirmed);
            } else {
                pollConfirm(key, expected, confirmed, attempt + 1, startMs);
            }
        }, Math.max(POLL_INTERVAL_MS, 0));
    }

    private void finishPending(String key, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        long remain = MIN_PENDING_MS - (System.currentTimeMillis() - st.pendingSinceMs);
        main.postDelayed(() -> {
            st.pendingKey = null;
            pushAll();
            if (confirmed != null) confirmed.run();
        }, Math.max(0, remain));
    }

    /** 超时/失败回弹：状态回读刷新，pending 清除，UI 恢复 */
    private void bounce(String key) {
        L.w("hvac write bounce: " + key);
        HvacState st = DataHub.get().hvac;
        main.postDelayed(() -> {
            st.pendingKey = null;
            String read = client.getData(key);
            if (read != null) onReadBack(key, read);
            pushAll();
        }, MIN_PENDING_MS);
    }

    /** 将回读/确认值应用到状态模型 */
    private void applyWrite(String key, String v) {
        HvacState st = DataHub.get().hvac;
        switch (key) {
            case K_POWER: st.acOn = "1".equals(v); break;
            case K_FAN: st.fanSpeed = clampInt(v, 1, 7); break;
            case K_DRIVER_TEMP: st.driverTemp = clampTemp(v); break;
            case K_PASS_TEMP: st.passTemp = clampTemp(v); break;
            case K_FRONT_DEFROST: st.frontDefrost = "1".equals(v); if (st.frontDefrost) st.rearDefrost = false; break;
            case K_REAR_DEFROST: st.rearDefrost = "1".equals(v); if (st.rearDefrost) st.frontDefrost = false; break;
            case K_CYCLE: st.cycle = clampInt(v, 0, 2); break;
            case K_SEAT_HEAT_D: st.seatHeatDriver = clampInt(v, 0, 3); break;
            case K_SEAT_HEAT_P: st.seatHeatPass = clampInt(v, 0, 3); break;
            case K_SEAT_VENT_D: st.seatVentDriver = clampInt(v, 0, 3); break;
            case K_SEAT_VENT_P: st.seatVentPass = clampInt(v, 0, 3); break;
            default: break;
        }
    }

    /** 订阅回读：真实键值推送（任何来源的变更都同步到双层） */
    protected void onReadBack(String key, String value) {
        if (key == null || value == null) return;
        applyWrite(key, value);
        if (DataHub.get().hvac.pendingKey == null) pushAll();
    }

    // ================= 便捷操作 API（Dock 条 + P7 面板共用） =================

    public void setAcOn(boolean on) { request(K_POWER, on ? "1" : "0", null); }
    public void setDriverTemp(float t) {
        t = Math.max(HvacState.TEMP_MIN, Math.min(HvacState.TEMP_MAX, t));
        request(K_DRIVER_TEMP, formatTemp(t), null);
    }
    public void setPassTemp(float t) {
        t = Math.max(HvacState.TEMP_MIN, Math.min(HvacState.TEMP_MAX, t));
        request(K_PASS_TEMP, formatTemp(t), null);
    }
    /** 双区同步：调整一侧时若开启同步则另一侧跟随 */
    public void stepDriverTemp(float delta) {
        float nt = roundHalf(DataHub.get().hvac.driverTemp + delta);
        setDriverTemp(nt);
        if (DataHub.get().hvac.dualSync) setPassTemp(nt);
    }
    public void stepPassTemp(float delta) {
        float nt = roundHalf(DataHub.get().hvac.passTemp + delta);
        setPassTemp(nt);
        if (DataHub.get().hvac.dualSync) setDriverTemp(nt);
    }
    public void stepFan(int delta) { int n = DataHub.get().hvac.fanSpeed + delta; n = Math.max(1, Math.min(7, n)); request(K_FAN, String.valueOf(n), null); }
    public void toggleFrontDefrost() { boolean n = !DataHub.get().hvac.frontDefrost; request(K_FRONT_DEFROST, n ? "1" : "0", null); if (n) request(K_REAR_DEFROST, "0", null); }
    public void toggleRearDefrost() { boolean n = !DataHub.get().hvac.rearDefrost; request(K_REAR_DEFROST, n ? "1" : "0", null); if (n) request(K_FRONT_DEFROST, "0", null); }
    public void setSeatHeat(int zone, int level) { request(zone == 0 ? K_SEAT_HEAT_D : K_SEAT_HEAT_P, String.valueOf(level), null); }
    public void setSeatVent(int zone, int level) { request(zone == 0 ? K_SEAT_VENT_D : K_SEAT_VENT_P, String.valueOf(level), null); }
    /** 内循环→外循环→自动 AQS 三态循环 */
    public void cycleToggle() { int n = (DataHub.get().hvac.cycle + 1) % 3; request(K_CYCLE, String.valueOf(n), null); }
    public void setSync(boolean on) { DataHub.get().hvac.dualSync = on; pushAll(); }

    private void pushAll() {
        EventCenter.sendEvent(EventConstant.V3_HVAC_POWER, DataHub.get().hvac);
    }

    private static float roundHalf(float v) { return Math.round(v * 2f) / 2f; }
    private static String formatTemp(float t) { return (t == Math.floor(t)) ? String.valueOf((int) t) : String.valueOf(t); }
    private static int clampInt(String v, int min, int max) {
        try { return Math.max(min, Math.min(max, (int) Float.parseFloat(v.trim()))); } catch (Throwable t) { return min; }
    }
    private static float clampTemp(String v) {
        try { return Math.max(HvacState.TEMP_MIN, Math.min(HvacState.TEMP_MAX, roundHalf(Float.parseFloat(v.trim())))); }
        catch (Throwable t) { return 24f; }
    }
}
