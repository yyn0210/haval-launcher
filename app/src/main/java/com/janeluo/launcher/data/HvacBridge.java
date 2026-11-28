package com.janeluo.launcher.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.data.adapter.AptivHvacClient;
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
    private final AptivHvacClient aptiv = AptivHvacClient.get();
    private final Handler main = new Handler(Looper.getMainLooper());
    protected volatile boolean demo;
    private volatile boolean started;

    // car.hvac.* 键（CTL-04 + §7.1）
    /** 空调系统总开关（功能 7；V3 语义即 car.hvac.power_mode / 事件 10007） */
    public static final String K_HVAC_ON = "car.hvac.hvac_on";
    /** A/C 压缩机开关（功能 2；只影响 A/C 按钮本身，不决定其余控件可用性） */
    public static final String K_POWER = "car.hvac.power_mode";
    /** 自动模式 AUTO（功能 3，按钮语义）：开着时风量/风向由 ECU 接管 */
    public static final String K_AUTO = "car.hvac.auto_mode";
    public static final String K_FAN = "car.hvac.fan_speed";
    public static final String K_DRIVER_TEMP = "car.hvac.driver_temperature_stepless";
    public static final String K_PASS_TEMP = "car.hvac.passenger_temperature";
    public static final String K_FRONT_DEFROST = "car.hvac.front_defrost";
    public static final String K_REAR_DEFROST = "car.hvac.rear_defrost";
    public static final String K_CYCLE = "car.hvac.cycle_mode";
    /** 风向/吹风模式（Aptiv 功能 19）：0=吹面 1=面+脚 2=吹脚 3=脚+霜 4=除霜 7=自动 */
    public static final String K_AIR_MODE = "car.hvac.air_distribution_mode";
    public static final String K_AQS = "car.hvac.aqs_enable";
    /** 双区同步（UI 概念）：1=同步（单区） 0=分区（双区） */
    public static final String K_DUAL = "car.hvac.dual_sync";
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
        // Aptiv 优先源：实车无 GwmAdapter 时由 AptivCarHvac 接管读写
        aptiv.attach(ctx);
        aptiv.setListener(this::onAptivSnapshot);
        aptiv.setAvailabilityListener(this::onAptivAvailable);
        aptiv.start();
        // adapter 保留为兜底源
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
        updateSupported();
        refresh();
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            DataHub.get().hvac.supported = true;
            pushAll();
        } else {
            updateSupported();
            refresh();
        }
    }

    public boolean realAvailable() {
        return aptiv.available() || GwmAdapterClient.getInstance().isServiceConnected();
    }

    /** 源可用性 → supported（UI 据此判断是否可操作） */
    private void updateSupported() {
        DataHub.get().hvac.supported = demo || aptiv.available() || client.isServiceConnected();
    }

    /** 主动刷新当前源（启动/源切换/写入后） */
    public void refresh() {
        if (aptiv.available()) {
            AptivHvacClient.Snapshot s = aptiv.lastSnapshot();
            if (s != null) applySnapshot(s);
            else aptiv.kick();
            return;
        }
        String[] values = client.getData(KEYS);
        if (values != null) {
            for (int i = 0; i < KEYS.length && i < values.length; i++) {
                if (values[i] != null) applyWrite(KEYS[i], values[i]);
            }
            pushAll();
        }
        updateSupported();
    }

    private void onAptivAvailable() {
        // 源可用性变化会影响 demoActive（演示→真实），统一走一次源重装配
        DataHub.get().applySourceMode();
        updateSupported();
        aptiv.kick();
    }

    private void onAptivSnapshot(AptivHvacClient.Snapshot s) {
        if (s == null || !s.valid) return;
        updateSupported();
        applySnapshot(s);
    }

    /** Aptiv 快照 → HvacState；pending 中的键不覆盖，避免写入期间被旧值闪回 */
    private void applySnapshot(AptivHvacClient.Snapshot s) {
        HvacState st = DataHub.get().hvac;
        String pending = st.pendingKey;
        boolean changed = false;
        if (s.hvacOnValid && !K_HVAC_ON.equals(pending) && st.hvacOn != s.hvacOn) {
            st.hvacOn = s.hvacOn;
            changed = true;
        }
        if (s.acOnValid && !K_POWER.equals(pending) && st.acOn != s.acOn) { st.acOn = s.acOn; changed = true; }
        if (s.autoValid && !K_AUTO.equals(pending) && st.autoMode != s.autoMode) {
            st.autoMode = s.autoMode;
            changed = true;
        }
        if (s.driverTempValid && !K_DRIVER_TEMP.equals(pending) && st.driverTemp != s.driverTemp) {
            st.driverTemp = s.driverTemp;
            changed = true;
        }
        if (s.passTempValid && !K_PASS_TEMP.equals(pending) && st.passTemp != s.passTemp) {
            st.passTemp = s.passTemp;
            changed = true;
        }
        if (s.fanValid && !K_FAN.equals(pending) && st.fanSpeed != s.fan) { st.fanSpeed = s.fan; changed = true; }
        if (s.cycleValid && !K_CYCLE.equals(pending) && st.cycle != s.cycle) { st.cycle = s.cycle; changed = true; }
        if (s.airModeValid && !K_AIR_MODE.equals(pending) && st.airMode != s.airMode) {
            st.airMode = s.airMode;
            changed = true;
        }
        if (s.frontDefrostValid && !K_FRONT_DEFROST.equals(pending) && st.frontDefrost != s.frontDefrost) {
            st.frontDefrost = s.frontDefrost;
            changed = true;
        }
        if (s.rearDefrostValid && !K_REAR_DEFROST.equals(pending) && st.rearDefrost != s.rearDefrost) {
            st.rearDefrost = s.rearDefrost;
            changed = true;
        }
        if (s.dualZoneValid && !K_DUAL.equals(pending) && st.dualSync != !s.dualZone) {
            st.dualSync = !s.dualZone;
            changed = true;
        }
        if (s.seatHeatDValid && !K_SEAT_HEAT_D.equals(pending) && st.seatHeatDriver != s.seatHeatD) {
            st.seatHeatDriver = s.seatHeatD;
            changed = true;
        }
        if (s.seatHeatPValid && !K_SEAT_HEAT_P.equals(pending) && st.seatHeatPass != s.seatHeatP) {
            st.seatHeatPass = s.seatHeatP;
            changed = true;
        }
        if (s.seatVentDValid && !K_SEAT_VENT_D.equals(pending) && st.seatVentDriver != s.seatVentD) {
            st.seatVentDriver = s.seatVentD;
            changed = true;
        }
        if (s.seatVentPValid && !K_SEAT_VENT_P.equals(pending) && st.seatVentPass != s.seatVentP) {
            st.seatVentPass = s.seatVentP;
            changed = true;
        }
        if (changed) pushAll();
    }

    // ================= 写入（读取-回读-确认闭环） =================

    /** 通用写入请求：进入 pending → setData → 轮询回读 → 确认/回弹 */
    public void request(String key, String writeValue, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        if (!st.supported) { toastUnavailable(); return; }
        st.pendingKey = key;
        st.pendingSinceMs = System.currentTimeMillis();
        pushAll(); // 立即推送，双层显示「写入中…」loading

        // 1) Aptiv 优先
        if (aptiv.available()) {
            final String expected = AptivHvacClient.expectedValue(key, writeValue);
            aptiv.write(key, writeValue, ok -> {
                if (!ok) {
                    if (client.isServiceConnected()) {
                        writeViaAdapter(key, writeValue, confirmed);
                    } else {
                        L.w("hvac write failed on aptiv, no adapter: " + key);
                        toastWriteFailed();
                        bounce(key);
                    }
                    return;
                }
                if (K_AUTO.equals(key)) {
                    // 自动模式：灵控球同款「乐观确认」。AUTO 是 ECU 按键（press+release，
                    // SDK 内部延时 release），4038 上功能 3 的回读可能是 -128 无效值，
                    // 用回读判定会把已经发出的按键误报成失败。这里先落到目标态，之后的
                    // 2s 轮询若拿到 0/1 真值会自然校正。
                    applyWrite(key, expected);
                    finishPending(key, confirmed);
                    return;
                }
                pollAptivConfirm(key, expected, confirmed, 0);
            });
            return;
        }

        // 2) 演示 / adapter 兜底
        if (demo) {
            pollConfirm(key, writeValue, confirmed, 0, st.pendingSinceMs);
            return;
        }
        if (!client.isServiceConnected()) {
            // 实车无任何可用源：不得按演示逻辑假确认（否则 UI 变了、车没变）
            L.w("hvac write skipped, no source: " + key);
            toastUnavailable();
            bounce(key);
            return;
        }
        writeViaAdapter(key, writeValue, confirmed);
    }

    /** adapter 兜底写入 → 200ms 轮询回读确认 */
    private void writeViaAdapter(String key, String writeValue, Runnable confirmed) {
        HvacState st = DataHub.get().hvac;
        boolean ok = client.setData(key, writeValue);
        if (!ok) {
            L.w("hvac adapter write rejected: " + key);
            toastWriteFailed();
            bounce(key);
            return;
        }
        pollConfirm(key, writeValue, confirmed, 0, st.pendingSinceMs);
    }

    /** Aptiv 写入后的回读确认（200ms × 8） */
    private void pollAptivConfirm(String key, String expected, Runnable confirmed, int attempt) {
        if (!key.equals(DataHub.get().hvac.pendingKey)) return; // 已被更新的写入取代
        if (attempt > 15) {
            L.w("aptiv hvac confirm timeout: " + key + " expected=" + expected);
            toastWriteFailed();
            bounce(key);
            return;
        }
        main.postDelayed(() -> aptiv.readNow(key, actual -> {
            if (expected.equals(actual)) {
                applyWrite(key, expected);
                finishPending(key, confirmed);
            } else {
                pollAptivConfirm(key, expected, confirmed, attempt + 1);
            }
        }), POLL_INTERVAL_MS);
    }

    private void toastUnavailable() {
        EventCenter.sendEvent(EventConstant.EVENT_TOAST,
                ctx.getString(com.janeluo.launcher.R.string.toast_car_service_unavailable));
    }

    private void toastWriteFailed() {
        EventCenter.sendEvent(EventConstant.EVENT_TOAST,
                ctx.getString(com.janeluo.launcher.R.string.toast_hvac_write_failed));
    }

    private void pollConfirm(final String key, final String expected, final Runnable confirmed, final int attempt, final long startMs) {
        if (!key.equals(DataHub.get().hvac.pendingKey)) return; // 已被更新的写入取代
        if (attempt > 15) { bounce(key); return; }
        main.postDelayed(() -> {
            // 演示路径：无真实回读，直接确认；真实路径必须回读一致
            if (demo) {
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
            if (aptiv.available()) {
                aptiv.readNow(key, v -> {
                    if (v != null) applyWrite(key, v);
                    pushAll();
                });
                return;
            }
            String read = client.getData(key);
            if (read != null) onReadBack(key, read);
            pushAll();
        }, MIN_PENDING_MS);
    }

    /** 将回读/确认值应用到状态模型 */
    private void applyWrite(String key, String v) {
        HvacState st = DataHub.get().hvac;
        switch (key) {
            case K_HVAC_ON: st.hvacOn = "1".equals(v); break;
            case K_POWER: st.acOn = "1".equals(v); break;
            case K_AUTO: st.autoMode = "1".equals(v); break;
            case K_FAN: st.fanSpeed = clampInt(v, 1, 7); break;
            case K_DRIVER_TEMP: st.driverTemp = clampTemp(v); break;
            case K_PASS_TEMP: st.passTemp = clampTemp(v); break;
            case K_FRONT_DEFROST: st.frontDefrost = "1".equals(v); if (st.frontDefrost) st.rearDefrost = false; break;
            case K_REAR_DEFROST: st.rearDefrost = "1".equals(v); if (st.rearDefrost) st.frontDefrost = false; break;
            case K_CYCLE: st.cycle = clampInt(v, 0, 2); break;
            case K_AIR_MODE: st.airMode = clampInt(v, 0, 7); break;
            case K_DUAL: st.dualSync = "1".equals(v); break;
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
        if (aptiv.available()) return; // Aptiv 优先，adapter 回调不覆盖
        applyWrite(key, value);
        if (DataHub.get().hvac.pendingKey == null) pushAll();
    }

    // ================= 便捷操作 API（Dock 条 + P7 面板共用） =================

    public void setAcOn(boolean on) { request(K_POWER, on ? "1" : "0", null); }
    /**
     * 自动模式（AUTO，功能 3）：灵控球里 open/close 两个入口最终都是同一次按键
     * （press+release，由 ECU 翻转），因此这里只关心目标态；功能 3 读值可用且已等于
     * 目标态时不会点按，避免翻反。空调关闭时先由功能通道按一次总开关。
     */
    public void setAuto(boolean on) {
        HvacState st = DataHub.get().hvac;
        if (st.autoMode == on && st.pendingKey == null) return;
        request(K_AUTO, on ? "1" : "0", null);
    }
    public void toggleAuto() { setAuto(!DataHub.get().hvac.autoMode); }
    /** 空调系统总开关（与灵控球 HvacPower 一致；普通 UI 不直接使用，写入前会自动上电） */
    public void setHvacOn(boolean on) { request(K_HVAC_ON, on ? "1" : "0", null); }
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
    public void toggleFrontDefrost() { boolean n = !DataHub.get().hvac.frontDefrost; request(K_FRONT_DEFROST, n ? "1" : "0", null); }
    /** 前除霜置位（Dock 风向长按直达除霜用；功能 10，不是功能 19 的值） */
    public void setFrontDefrost(boolean on) { request(K_FRONT_DEFROST, on ? "1" : "0", null); }
    public void toggleRearDefrost() { boolean n = !DataHub.get().hvac.rearDefrost; request(K_REAR_DEFROST, n ? "1" : "0", null); }
    public void setSeatHeat(int zone, int level) { request(zone == 0 ? K_SEAT_HEAT_D : K_SEAT_HEAT_P, String.valueOf(level), null); }
    public void setSeatVent(int zone, int level) { request(zone == 0 ? K_SEAT_VENT_D : K_SEAT_VENT_P, String.valueOf(level), null); }
    /** 内循环→外循环→自动 AQS 三态循环 */
    public void cycleToggle() { int n = (DataHub.get().hvac.cycle + 1) % 3; request(K_CYCLE, String.valueOf(n), null); }
    /**
     * 风向（功能 19）：只接受 0=吹面 1=面+脚 2=吹脚 3=脚+霜。
     * 4=除霜 / 7=自动 是回读态，SDK setter 会直接丢弃（value not valid），
     * 因此这里拒发；除霜请走 {@link #setFrontDefrost(boolean)}（功能 10）。
     */
    public void setAirMode(int mode) {
        if (!HvacState.isAirModeWritable(mode)) {
            L.w("hvac air mode " + mode + " not writable (function 19 accepts 0..3 only)");
            return;
        }
        if (DataHub.get().hvac.airMode == mode && DataHub.get().hvac.pendingKey == null) return;
        request(K_AIR_MODE, String.valueOf(mode), null);
    }
    /** 双区同步（写入功能通道 5：单区/双区） */
    public void setSync(boolean on) { request(K_DUAL, on ? "1" : "0", null); }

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
