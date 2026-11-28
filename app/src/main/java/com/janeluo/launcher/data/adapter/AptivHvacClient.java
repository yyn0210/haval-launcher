package com.janeluo.launcher.data.adapter;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.util.L;

/**
 * AptivCarHvac 读写客户端（实车无 GwmAdapter 时的首选空调源）。
 *
 * 探针/字节码结论（aptiv.core.jar，2023-03-10 版）：
 *  - 构造器会同时抓取 CarPropertyManager + CarHvacManager；两者都必须已连接，
 *    否则 null manager 会被固化（与 AptivFunctionClient 的竞态同构）。
 *  - 温度读取：raw * 0.5 + 16（℃）；raw=33 特判为 0（LO/无效哨兵）。
 *    写入用 int 重载 setDriverTemp_Stepless(raw)：raw = (℃ - 16) / 0.5，
 *    避免 float 重载内部的 (temp - 15.5) / 0.5 与读取相差 0.5℃。
 *  - 风量 getFanSpeed/setFanSpeed_Stepless 均为 0..7 原始档位。
 *  - 循环：getAirRecirculationState() 原始 int（0/1）+ getAqsState() 布尔；
 *    映射到 UI 三态 0=内 / 1=外 / 2=自动 AQS。
 *  - 后除霜 get/set 为 byte（0/1）；座椅加热/通风 0..3。
 *
 * 2026-11-09 实车反馈后改为 **功能通道优先**（{@link AptivHvacFunctionChannel}）：
 * 原桌面用 AptivCarHvacFunction 控制空调，按钮类开关必须 press+release；原始属性通道
 * 只对部分写入生效（实车表现为除霜能开不能关 / A/C、AQS、循环无效 / 温度回读失败）。
 * 本类保留原始属性通道作为兜底：功能通道未就绪时行为与旧版一致，功能通道就绪后
 * 读取/写入均走功能通道，座椅仍走原始属性。
 *
 * 无 aptiv.core 环境（模拟器）由 LinkageError 一次性降级，available() 恒 false。
 */
public final class AptivHvacClient {
    public static final boolean ENABLED = true;

    public interface Listener { void onSnapshot(Snapshot s); }
    public interface AvailabilityListener { void onAvailable(); }
    public interface WriteCallback { void onResult(boolean ok); }
    public interface ReadCallback { void onResult(String value); }

    /** 一次轮询的空调快照；每项独立 validity，读失败不用 0 伪造。 */
    public static final class Snapshot {
        public boolean valid;
        /** 空调系统总开关：功能 7 / 原车 car.hvac.power_mode（灵控球 HvacPower 同源） */
        public boolean hvacOnValid, hvacOn;
        public boolean acOnValid, acOn;
        /** 自动模式（AUTO，功能 3）：开启后风量/风向由 ECU 接管 */
        public boolean autoValid, autoMode;
        public boolean driverTempValid; public float driverTemp;
        public boolean passTempValid; public float passTemp;
        public boolean fanValid; public int fan;
        public boolean cycleValid; public int cycle;
        /** 风向（功能 19）：0=吹面 1=面+脚 2=吹脚 3=脚+霜 4=除霜 7=自动 */
        public boolean airModeValid; public int airMode;
        public boolean frontDefrostValid, frontDefrost;
        public boolean rearDefrostValid, rearDefrost;
        /** 双温区：true=分区（独立），false=单区（同步） */
        public boolean dualZoneValid, dualZone;
        public boolean seatHeatDValid; public int seatHeatD;
        public boolean seatHeatPValid; public int seatHeatP;
        public boolean seatVentDValid; public int seatVentD;
        public boolean seatVentPValid; public int seatVentP;

        String signature() {
            StringBuilder b = new StringBuilder();
            b.append(hvacOnValid ? (hvacOn ? "H1" : "H0") : "H?");
            b.append(acOnValid ? (acOn ? "P1" : "P0") : "P?");
            b.append(autoValid ? (autoMode ? "A1" : "A0") : "A?");
            b.append(driverTempValid ? "T" + driverTemp : "T?");
            b.append(passTempValid ? "t" + passTemp : "t?");
            b.append(fanValid ? "F" + fan : "F?");
            b.append(cycleValid ? "C" + cycle : "C?");
            b.append(airModeValid ? "M" + airMode : "M?");
            b.append(frontDefrostValid ? (frontDefrost ? "D1" : "D0") : "D?");
            b.append(rearDefrostValid ? (rearDefrost ? "R1" : "R0") : "R?");
            b.append(dualZoneValid ? (dualZone ? "Z1" : "Z0") : "Z?");
            b.append(seatHeatDValid ? "h" + seatHeatD : "h?");
            b.append(seatHeatPValid ? "H" + seatHeatP : "H?");
            b.append(seatVentDValid ? "v" + seatVentD : "v?");
            b.append(seatVentPValid ? "V" + seatVentP : "V?");
            return b.toString();
        }
    }

    private static final long POLL_MS = 2000;
    private static final long RETRY_MS = 1000;
    private static final long REBUILD_AFTER_FAILS = 3;
    private static final float TEMP_MIN = 16f;   // raw 0
    private static final float TEMP_MAX = 32f;   // raw 32；raw 33 是 LO/无效哨兵

    private static final AptivHvacClient sInstance = new AptivHvacClient();
    public static AptivHvacClient get() { return sInstance; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Context ctx;
    private Object hvac;           // 隔离 aptiv 类型引用，避免类加载期链接失败
    private AptivHvacFunctionChannel channel; // 功能通道（原桌面同源控制路径）
    private AptivSeatFunctionChannel seatChannel; // 座椅加热/通风（库存 VehicleV3ActorSetting 同源）
    private boolean channelLoadFailed;
    private boolean seatChannelLoadFailed;
    private HandlerThread workerThread;
    private Handler worker;
    private volatile boolean available;
    private volatile boolean linkageFailed;
    private volatile boolean polling;
    private volatile boolean inFlight;
    private volatile boolean waitLogged;
    private volatile Listener listener;
    private volatile AvailabilityListener availabilityListener;
    private volatile Snapshot lastSnapshot;
    private String lastSig = "";
    private int readFailures;
    private String lastRawCycle = "";
    private String lastRawFunctionCycle = "";

    private AptivHvacClient() {}

    public void attach(Context c) { ctx = c.getApplicationContext(); }
    public void setListener(Listener l) { listener = l; }
    public void setAvailabilityListener(AvailabilityListener l) { availabilityListener = l; }
    public boolean available() { return available; }
    public boolean linkageFailed() { return linkageFailed; }
    public Snapshot lastSnapshot() { return lastSnapshot; }

    public void start() {
        if (!ENABLED || polling || linkageFailed) return;
        polling = true;
        if (workerThread == null) {
            workerThread = new HandlerThread("aptiv-hvac-poll");
            workerThread.start();
            worker = new Handler(workerThread.getLooper());
        }
        worker.post(pollOnce);
    }

    /** 立即刷新一次（写入后/源切换后）；若已有轮询在途则跳过，避免双链轮询 */
    public void kick() {
        Handler w = worker;
        if (w == null || inFlight) return;
        w.removeCallbacks(pollOnce);
        w.post(pollOnce);
    }

    // ---------------- 读取 ----------------

    private final Runnable pollOnce = new Runnable() {
        @Override public void run() {
            inFlight = true;
            if (!ensureReady()) {
                inFlight = false;
                if (!linkageFailed && worker != null) worker.postDelayed(this, RETRY_MS);
                return;
            }
            Snapshot s = readSnapshot();
            if (s == null) {
                readFailures++;
                if (readFailures >= REBUILD_AFTER_FAILS) {
                    readFailures = 0;
                    hvac = null;
                    AptivHvacFunctionChannel ch = channel();
                    if (ch == null || !ch.ready()) available = false;
                    L.w("AptivCarHvac read failed " + REBUILD_AFTER_FAILS + "x, rebuild on retry");
                }
                if (worker != null) worker.postDelayed(this, RETRY_MS);
                inFlight = false;
                return;
            }
            readFailures = 0;
            String sig = s.signature();
            if (!sig.equals(lastSig)) {
                lastSig = sig;
                lastSnapshot = s;
                L.i("aptiv hvac " + sig);
                final Snapshot snap = s;
                main.post(() -> {
                    Listener l = listener;
                    if (l != null) l.onSnapshot(snap);
                });
            }
            if (worker != null) worker.postDelayed(this, POLL_MS);
            inFlight = false;
        }
    };

    private Snapshot readSnapshot() {
        AptivHvacFunctionChannel ch = channel();
        if (ch != null && ch.ready()) {
            Snapshot s = readFunctionSnapshot(ch);
            if (s == null) return readLegacySnapshot();
            // 功能通道个别项不可读（function state 非 NORMAL）时用原始属性补齐，避免 UI 停在旧值
            Snapshot legacy = readLegacySnapshot();
            if (legacy != null) mergeMissing(s, legacy);
            return s;
        }
        return readLegacySnapshot();
    }

    /** 仅补齐功能通道标记为 invalid 的项 */
    private static void mergeMissing(Snapshot f, Snapshot l) {
        if (!f.hvacOnValid && l.hvacOnValid) { f.hvacOn = l.hvacOn; f.hvacOnValid = true; }
        if (!f.acOnValid && l.acOnValid) { f.acOn = l.acOn; f.acOnValid = true; }
        if (!f.autoValid && l.autoValid) { f.autoMode = l.autoMode; f.autoValid = true; }
        if (!f.driverTempValid && l.driverTempValid) { f.driverTemp = l.driverTemp; f.driverTempValid = true; }
        if (!f.passTempValid && l.passTempValid) { f.passTemp = l.passTemp; f.passTempValid = true; }
        if (!f.fanValid && l.fanValid) { f.fan = l.fan; f.fanValid = true; }
        if (!f.cycleValid && l.cycleValid) { f.cycle = l.cycle; f.cycleValid = true; }
        if (!f.airModeValid && l.airModeValid) { f.airMode = l.airMode; f.airModeValid = true; }
        if (!f.frontDefrostValid && l.frontDefrostValid) { f.frontDefrost = l.frontDefrost; f.frontDefrostValid = true; }
        if (!f.rearDefrostValid && l.rearDefrostValid) { f.rearDefrost = l.rearDefrost; f.rearDefrostValid = true; }
        if (!f.dualZoneValid && l.dualZoneValid) { f.dualZone = l.dualZone; f.dualZoneValid = true; }
    }

    /**
     * 功能通道快照：与原桌面 VehicleV3ActorHVAC 读法一致。
     * 温度功能值 = temp*10（160..320）；风量 0..7；循环 0=内/1=外，AQS 独立且优先。
     */
    private Snapshot readFunctionSnapshot(AptivHvacFunctionChannel ch) {
        Snapshot s = new Snapshot();
        int ok = 0;

        // 空调总开关（功能 7）：与 A/C（功能 2）分开读，UI 的「是否开启」只看这一项
        int hvac = ch.get(AptivHvacFunctionChannel.F_HVAC_ONOFF);
        if (hvac == 0 || hvac == 1) { s.hvacOn = hvac == 1; s.hvacOnValid = true; ok++; }

        int v = ch.get(AptivHvacFunctionChannel.F_AC_ONOFF);
        if (v == 0 || v == 1) { s.acOn = v == 1; s.acOnValid = true; ok++; }

        v = ch.autoMode();
        if (v != AptivHvacFunctionChannel.INVALID) { s.autoMode = v == 1; s.autoValid = true; ok++; }

        v = ch.get(AptivHvacFunctionChannel.F_DRIVER_TEMP);
        if (isTempRaw(v)) { s.driverTemp = roundHalf(v / 10f); s.driverTempValid = true; ok++; }

        v = ch.get(AptivHvacFunctionChannel.F_PASS_TEMP);
        if (isTempRaw(v)) { s.passTemp = roundHalf(v / 10f); s.passTempValid = true; ok++; }

        v = ch.get(AptivHvacFunctionChannel.F_FAN_SPEED);
        if (v >= 0 && v <= 7) { s.fan = v; s.fanValid = true; ok++; }

        v = ch.airMode();
        if (v != AptivHvacFunctionChannel.INVALID) { s.airMode = v; s.airModeValid = true; ok++; }

        int aqs = ch.get(AptivHvacFunctionChannel.F_AQS_ONOFF);
        int loop = ch.get(AptivHvacFunctionChannel.F_LOOP_MODE);
        // 功能 4 原始值语义（库存桌面 HvacCycleModeYoungStateModel）：
        // 0=外循环 fresh、1=内循环 recirculation、2=自动；AQS 开启时 UI 归为「自动」
        if (aqs == 1) {
            s.cycle = 2;
            s.cycleValid = true;
            ok++;
        } else if (loop >= 0 && loop <= 2) {
            // 库存 updateHvacCycleModeEnable：0→fresh(外)，1/2→recirculation(内)。
            // 2 在库存 UI 也按内循环显示；「自动」只由 AQS 开（功能 8）表达。
            s.cycle = loop == 0 ? 1 : 0;
            s.cycleValid = true;
            ok++;
        }
        String rawCycle = "aqs=" + aqs + " loop=" + loop;
        if (!rawCycle.equals(lastRawFunctionCycle)) {
            lastRawFunctionCycle = rawCycle;
            L.i("aptiv hvac cycle raw " + rawCycle);
        }

        v = ch.get(AptivHvacFunctionChannel.F_FRONT_DEFROST);
        if (v == 0 || v == 1) { s.frontDefrost = v == 1; s.frontDefrostValid = true; ok++; }

        v = ch.get(AptivHvacFunctionChannel.F_REAR_DEFROST);
        if (v == 0 || v == 1) { s.rearDefrost = v == 1; s.rearDefrostValid = true; ok++; }

        v = ch.get(AptivHvacFunctionChannel.F_ZONE_MODE);
        if (v >= 0 && v <= 2) { s.dualZone = v != 0; s.dualZoneValid = true; ok++; }

        ok += readSeats(s);
        s.valid = ok > 0;
        return s.valid ? s : null;
    }

    private Snapshot readLegacySnapshot() {
        Object h = hvac;
        if (h == null) return null;
        aptiv.support.car.AptivCarHvac f = (aptiv.support.car.AptivCarHvac) h;
        Snapshot s = new Snapshot();
        int ok = 0;

        try {
            s.hvacOn = f.getHvacPowerState();
            s.hvacOnValid = true;
            ok++;
        } catch (Throwable ignored) {}

        try {
            s.acOn = f.getAcState();
            s.acOnValid = true;
            ok++;
        } catch (Throwable ignored) {}

        try {
            s.autoMode = f.getAutoState();
            s.autoValid = true;
            ok++;
        } catch (Throwable ignored) {}

        try {
            float t = f.getDriverTemp();
            if (t >= TEMP_MIN && t <= 33f) {
                s.driverTemp = roundHalf(t);
                s.driverTempValid = true;
                ok++;
            }
        } catch (Throwable ignored) {}

        try {
            float t = f.getPassTemp();
            if (t >= TEMP_MIN && t <= 33f) {
                s.passTemp = roundHalf(t);
                s.passTempValid = true;
                ok++;
            }
        } catch (Throwable ignored) {}

        try {
            int v = f.getFanSpeed();
            if (v >= 0 && v <= 7) {
                // 实车观察：写入 3 档后状态值为 2（该属性 0 基）；显示按 +1 还原
                s.fan = Math.min(7, v + 1);
                s.fanValid = true;
                ok++;
            }
        } catch (Throwable ignored) {}

        try {
            boolean aqs = f.getAqsState();
            int rec = f.getAirRecirculationState();
            String raw = "rec=" + rec + " aqs=" + aqs;
            if (!raw.equals(lastRawCycle)) {
                lastRawCycle = raw;
                L.i("aptiv hvac cycle raw " + raw);
            }
            s.cycle = aqs ? 2 : (rec == 1 ? 0 : 1);
            s.cycleValid = true;
            ok++;
        } catch (Throwable ignored) {}

        try {
            // 仅功能通道不可用时的兜底；0x15400501 原始值语义与功能 19 同域（0..4/7）
            int v = f.getFanDirection();
            if ((v >= 0 && v <= 4) || v == 7) {
                s.airMode = v;
                s.airModeValid = true;
                ok++;
            }
        } catch (Throwable ignored) {}

        try {
            s.frontDefrost = f.getFrontDefrosterState();
            s.frontDefrostValid = true;
            ok++;
        } catch (Throwable ignored) {}

        try {
            byte b = f.getRearDefrosterState();
            if (b == 0 || b == 1) {
                s.rearDefrost = b == 1;
                s.rearDefrostValid = true;
                ok++;
            }
        } catch (Throwable ignored) {}

        try {
            s.dualZone = f.getDualMode();
            s.dualZoneValid = true;
            ok++;
        } catch (Throwable ignored) {}

        ok += readSeats(s);

        s.valid = ok > 0;
        return s.valid ? s : null;
    }

    /**
     * 座椅加热/通风：优先 AptivCarSettingFunction 64-67（与库存 VehicleV3ActorSetting
     * 同源，语音/原车面板操作都会实时刷新）；功能通道不可用时退回原始属性。
     */
    private int readSeats(Snapshot s) {
        int ok = 0;
        AptivSeatFunctionChannel sc = seatChannel();
        if (sc != null && sc.ready()) {
            int v = sc.get(AptivSeatFunctionChannel.F_SEAT_HEAT_DRIVER);
            if (v != AptivSeatFunctionChannel.INVALID) { s.seatHeatD = v; s.seatHeatDValid = true; ok++; }
            v = sc.get(AptivSeatFunctionChannel.F_SEAT_HEAT_PASSENGER);
            if (v != AptivSeatFunctionChannel.INVALID) { s.seatHeatP = v; s.seatHeatPValid = true; ok++; }
            v = sc.get(AptivSeatFunctionChannel.F_SEAT_VENT_DRIVER);
            if (v != AptivSeatFunctionChannel.INVALID) { s.seatVentD = v; s.seatVentDValid = true; ok++; }
            v = sc.get(AptivSeatFunctionChannel.F_SEAT_VENT_PASSENGER);
            if (v != AptivSeatFunctionChannel.INVALID) { s.seatVentP = v; s.seatVentPValid = true; ok++; }
        }
        Object h = hvac;
        if (h == null) return ok;
        aptiv.support.car.AptivCarHvac f = (aptiv.support.car.AptivCarHvac) h;
        if (!s.seatHeatDValid) {
            try {
                int v = f.getDriverSeatWarmerLevel();
                if (v >= 0 && v <= 3) { s.seatHeatD = v; s.seatHeatDValid = true; ok++; }
            } catch (Throwable ignored) {}
        }
        if (!s.seatHeatPValid) {
            try {
                int v = f.getPassSeatWarmerLevel();
                if (v >= 0 && v <= 3) { s.seatHeatP = v; s.seatHeatPValid = true; ok++; }
            } catch (Throwable ignored) {}
        }
        if (!s.seatVentDValid) {
            try {
                int v = f.getDriverSeatVentilationLevel();
                if (v >= 0 && v <= 3) { s.seatVentD = v; s.seatVentDValid = true; ok++; }
            } catch (Throwable ignored) {}
        }
        if (!s.seatVentPValid) {
            try {
                int v = f.getPassSeatVentilationLevel();
                if (v >= 0 && v <= 3) { s.seatVentP = v; s.seatVentPValid = true; ok++; }
            } catch (Throwable ignored) {}
        }
        return ok;
    }

    private static boolean isTempRaw(int v) { return v >= 160 && v <= 320; }


    // ---------------- 写入（worker 线程） ----------------

    public void write(String key, String value, WriteCallback cb) {
        final Handler w = worker;
        if (w == null || !available) {
            main.post(() -> cb.onResult(false));
            return;
        }
        w.post(() -> {
            boolean ok = false;
            try {
                ok = writeKey(key, value);
            } catch (Throwable t) {
                L.w("aptiv hvac write " + key + " failed: " + t);
            }
            final boolean r = ok;
            main.post(() -> cb.onResult(r));
            if (r) kick();
        });
    }

    private boolean writeKey(String key, String value) throws Throwable {
        // 原车面板屏蔽：ECU 在本次 HVAC 写入时读 home_widget_hvac_create，
        // 库存/灵控球随时会把它写回 1，必须在真正下发前一刻再断言一次 2。
        guard();

        // 1) 功能通道（原桌面控制路径）：按钮类 press+release、温度/风量/风向走值写入
        AptivHvacFunctionChannel ch = channel();
        if (ch != null && ch.ready()) {
            // 与灵控球一致：空调系统关闭时先按总开关，再执行温度/风量等目标操作
            if (needsHvacOn(key)) {
                boolean wasOff = ch.hvacPower() == 0;
                ch.ensureHvacOn();
                // 灵控球 magicsticker 的 actionHvacAuto 在按 AUTO 前会 Thread.sleep(500)
                // 等上电落定（ensureHvacOn 已等 300ms，这里补足到 500ms）
                if (wasOff && HvacBridge.K_AUTO.equals(key)) sleepQuiet(200);
            }
            // ensureHvacOn 可能 sleep 300ms，期间仍可能被库存/灵控球写回 1：紧贴下发再断言
            guard();
            if (writeFunction(ch, key, value)) {
                guardAfterWrite();
                return true;
            }
        }

        // 2) 座椅加热/通风：库存 VehicleV3ActorSetting 同源的 setting function 64..67
        int seatId = seatFunctionId(key);
        if (seatId > 0) {
            AptivSeatFunctionChannel sc = seatChannel();
            if (sc != null && sc.ready() && sc.set(seatId, clampInt(value, 0, 3))) {
                guardAfterWrite();
                return true;
            }
        }

        // 3) 原始属性通道兜底
        guard();
        boolean ok = writeLegacyKey(key, value);
        if (ok) guardAfterWrite();
        return ok;
    }

    /**
     * 写入成功后补几次屏蔽断言：ECU 置 HMI_DISPLAY=2 到 GwmVehicle 读 settings 有延迟，
     * 库存/灵控球可能在这个窗口把键写回 1（3s 看门狗覆盖不到）。
     */
    private void guardAfterWrite() {
        try {
            com.janeluo.launcher.data.HvacWidgetBridge.assertBurst();
        } catch (Throwable t) {
            L.w("hvac guard post-write failed: " + t);
        }
    }

    /** 紧贴车控下发前断言原车面板屏蔽；失败只记日志，不阻断空调写入 */
    private void guard() {
        try {
            com.janeluo.launcher.data.HvacWidgetBridge.ensureBlocked(ctx);
        } catch (Throwable t) {
            L.w("hvac guard pre-write failed: " + t);
        }
    }

    /** 座椅键 → AptivCarSettingFunction id（非座椅键返回 -1） */
    private static int seatFunctionId(String key) {
        switch (key) {
            case HvacBridge.K_SEAT_HEAT_D: return AptivSeatFunctionChannel.F_SEAT_HEAT_DRIVER;
            case HvacBridge.K_SEAT_HEAT_P: return AptivSeatFunctionChannel.F_SEAT_HEAT_PASSENGER;
            case HvacBridge.K_SEAT_VENT_D: return AptivSeatFunctionChannel.F_SEAT_VENT_DRIVER;
            case HvacBridge.K_SEAT_VENT_P: return AptivSeatFunctionChannel.F_SEAT_VENT_PASSENGER;
            default: return -1;
        }
    }

    /**
     * 与原车一致：温度、风量与自动模式（AUTO）在空调系统关闭时先按一次总开关
     * （HvacTemperatureV3EStateModel / HvacFanSpeedV3EStateModel 的 click 分支；
     * AUTO 是温度/风量之上的整机模式，同样先上电）；
     * A/C、循环、除霜、双区的点击处理不检查总开关，这里也不代按。
     */
    private static boolean needsHvacOn(String key) {
        switch (key) {
            case HvacBridge.K_FAN:
            case HvacBridge.K_DRIVER_TEMP:
            case HvacBridge.K_PASS_TEMP:
            case HvacBridge.K_AUTO:
                return true;
            default:
                return false;
        }
    }

    private boolean writeFunction(AptivHvacFunctionChannel ch, String key, String value) {
        switch (key) {
            case HvacBridge.K_HVAC_ON:
                return ch.toggleTo(AptivHvacFunctionChannel.F_HVAC_ONOFF, "1".equals(value));
            case HvacBridge.K_POWER:
                return ch.toggleTo(AptivHvacFunctionChannel.F_AC_ONOFF, "1".equals(value));
            case HvacBridge.K_AUTO:
                // 功能 3：灵控球的 open/close 两个入口都是 press+release 一次按键，
                // 且功能 3 回读可能是 -128，不能作为写入门禁（见 clickAuto）
                return ch.clickAuto("1".equals(value));
            case HvacBridge.K_FAN:
                return ch.setFan(clampInt(value, 1, 7));
            case HvacBridge.K_AIR_MODE:
                // 功能 19 可写域只有 0..3；4/7 是回读态，写入会被 SDK 丢弃
                return ch.setAirMode(clampInt(value, 0, 3));
            case HvacBridge.K_DRIVER_TEMP:
                return ch.setTemp(true, clampTemp(value));
            case HvacBridge.K_PASS_TEMP:
                return ch.setTemp(false, clampTemp(value));
            case HvacBridge.K_FRONT_DEFROST:
                return ch.toggleTo(AptivHvacFunctionChannel.F_FRONT_DEFROST, "1".equals(value));
            case HvacBridge.K_REAR_DEFROST:
                return ch.toggleTo(AptivHvacFunctionChannel.F_REAR_DEFROST, "1".equals(value));
            case HvacBridge.K_AQS:
                return ch.toggleTo(AptivHvacFunctionChannel.F_AQS_ONOFF, "1".equals(value));
            case HvacBridge.K_CYCLE: {
                int c = clampInt(value, 0, 2);
                // 自动 = AQS（功能 8 按钮）
                if (c == 2) return ch.toggleTo(AptivHvacFunctionChannel.F_AQS_ONOFF, true);
                // 内/外循环：先关 AQS，等状态落定后再写循环。
                // 注意：setHvacFunctionValue(4, v) 在 SDK 中无效（default 分支丢弃）；
                // 功能 4 是瞬时按钮（灵控球固定 action(4,1)+action(4,0)），
                // setLoopMode 会读当前状态后决定是否 pulse。
                int aqs = ch.get(AptivHvacFunctionChannel.F_AQS_ONOFF);
                if (aqs == 1) {
                    ch.toggleTo(AptivHvacFunctionChannel.F_AQS_ONOFF, false);
                    sleepQuiet(250);
                }
                return ch.setLoopMode(c == 0);
            }
            case HvacBridge.K_DUAL: {
                // UI 值 1=双区同步（单区）→ 功能 5/6 目标 0；0=分区 → 1。
                // 库存桌面 VehicleV3Actor.setHVACZoneMode 同样是 press+release 翻转
                // （mode 入参只打日志），因此这里读当前值后按需 click，而不是值写入。
                boolean sync = "1".equals(value);
                int cur = ch.get(AptivHvacFunctionChannel.F_ZONE_MODE);
                if (cur >= 0 && cur <= 2) {
                    boolean isDual = cur != 0;   // 0=单区，1/2=分区
                    if (isDual == !sync) return true;
                }
                return ch.click(AptivHvacFunctionChannel.F_ZONE_MODE);
            }
            default:
                return false; // 座椅等仍走原始属性
        }
    }

    private boolean writeLegacyKey(String key, String value) throws Throwable {
        Object h = hvac;
        if (h == null) return false;
        aptiv.support.car.AptivCarHvac f = (aptiv.support.car.AptivCarHvac) h;
        switch (key) {
            case HvacBridge.K_HVAC_ON:
                f.setHvacPowerState("1".equals(value));
                return true;
            case HvacBridge.K_POWER:
                f.setAcState("1".equals(value));
                return true;
            case HvacBridge.K_AUTO:
                f.setAutoState("1".equals(value));
                return true;
            case HvacBridge.K_FAN:
                f.setFanSpeed_Stepless(clampInt(value, 1, 7));
                return true;
            case HvacBridge.K_AIR_MODE:
                f.setFanDirection(clampInt(value, 0, 3));
                return true;
            case HvacBridge.K_DRIVER_TEMP:
                f.setDriverTemp_Stepless(tempRaw(value));
                return true;
            case HvacBridge.K_PASS_TEMP:
                f.setPassTemp_Stepless(tempRaw(value));
                return true;
            case HvacBridge.K_FRONT_DEFROST:
                f.setFrontDefrosterState("1".equals(value));
                return true;
            case HvacBridge.K_REAR_DEFROST:
                f.setRearDefrosterState((byte) ("1".equals(value) ? 1 : 0));
                return true;
            case HvacBridge.K_CYCLE: {
                int c = clampInt(value, 0, 2);
                if (c == 2) {
                    f.setAqsState(true);
                } else {
                    f.setAqsState(false);
                    f.setAirRecirculationState(c == 0);
                }
                return true;
            }
            case HvacBridge.K_AQS:
                f.setAqsState("1".equals(value));
                return true;
            case HvacBridge.K_SEAT_HEAT_D:
                f.setDriverSeatWarmerLevel(clampInt(value, 0, 3));
                return true;
            case HvacBridge.K_SEAT_HEAT_P:
                f.setPassSeatWarmerLevel(clampInt(value, 0, 3));
                return true;
            case HvacBridge.K_SEAT_VENT_D:
                f.setDriverSeatVentilationLevel(clampInt(value, 0, 3));
                return true;
            case HvacBridge.K_SEAT_VENT_P:
                f.setPassSeatVentilationLevel(clampInt(value, 0, 3));
                return true;
            default:
                return false;
        }
    }

    // ---------------- 单键即时回读（写入确认） ----------------

    public void readNow(String key, ReadCallback cb) {
        final Handler w = worker;
        final Object h = hvac;
        AptivHvacFunctionChannel ch = channel();
        AptivSeatFunctionChannel sc = seatChannel();
        boolean anySource = h != null || (ch != null && ch.ready()) || (sc != null && sc.ready());
        if (w == null || !anySource) {
            main.post(() -> cb.onResult(null));
            return;
        }
        w.post(() -> {
            String v = null;
            try {
                v = readKey(key);
            } catch (Throwable ignored) {}
            final String out = v;
            main.post(() -> cb.onResult(out));
        });
    }

    private String readKey(String key) throws Throwable {
        // 座椅走 setting function（语音/原车面板改动只有这个通道能回读）
        int seatId = seatFunctionId(key);
        if (seatId > 0) {
            AptivSeatFunctionChannel sc = seatChannel();
            if (sc != null && sc.ready()) {
                int v = sc.get(seatId);
                if (v != AptivSeatFunctionChannel.INVALID) return String.valueOf(v);
            }
        }
        AptivHvacFunctionChannel ch = channel();
        if (ch != null && ch.ready()) {
            String v = readFunction(ch, key);
            if (v != null) return v;
        }
        Object h = hvac;
        if (h == null) return null;
        aptiv.support.car.AptivCarHvac f = (aptiv.support.car.AptivCarHvac) h;
        switch (key) {
            case HvacBridge.K_HVAC_ON:
                return f.getHvacPowerState() ? "1" : "0";
            case HvacBridge.K_POWER:
                return f.getAcState() ? "1" : "0";
            case HvacBridge.K_AUTO:
                return f.getAutoState() ? "1" : "0";
            case HvacBridge.K_FAN:
                // 原始属性为 0 基（实车写 3 读 2），回读时 +1 归一
                return String.valueOf(Math.min(7, f.getFanSpeed() + 1));
            case HvacBridge.K_AIR_MODE: {
                int v = f.getFanDirection();
                return ((v >= 0 && v <= 4) || v == 7) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_DRIVER_TEMP:
                return formatTemp(roundHalf(f.getDriverTemp()));
            case HvacBridge.K_PASS_TEMP:
                return formatTemp(roundHalf(f.getPassTemp()));
            case HvacBridge.K_FRONT_DEFROST:
                return f.getFrontDefrosterState() ? "1" : "0";
            case HvacBridge.K_REAR_DEFROST:
                return f.getRearDefrosterState() == 1 ? "1" : "0";
            case HvacBridge.K_CYCLE: {
                boolean aqs = f.getAqsState();
                int rec = f.getAirRecirculationState();
                return String.valueOf(aqs ? 2 : (rec == 1 ? 0 : 1));
            }
            case HvacBridge.K_AQS:
                return f.getAqsState() ? "1" : "0";
            case HvacBridge.K_DUAL:
                return f.getDualMode() ? "0" : "1";
            case HvacBridge.K_SEAT_HEAT_D:
                return String.valueOf(f.getDriverSeatWarmerLevel());
            case HvacBridge.K_SEAT_HEAT_P:
                return String.valueOf(f.getPassSeatWarmerLevel());
            case HvacBridge.K_SEAT_VENT_D:
                return String.valueOf(f.getDriverSeatVentilationLevel());
            case HvacBridge.K_SEAT_VENT_P:
                return String.valueOf(f.getPassSeatVentilationLevel());
            default:
                return null;
        }
    }

    /** 功能通道回读；不支持的键返回 null 交给原始属性通道 */
    private String readFunction(AptivHvacFunctionChannel ch, String key) {
        switch (key) {
            case HvacBridge.K_HVAC_ON: {
                int v = ch.get(AptivHvacFunctionChannel.F_HVAC_ONOFF);
                return (v == 0 || v == 1) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_POWER: {
                int v = ch.get(AptivHvacFunctionChannel.F_AC_ONOFF);
                return (v == 0 || v == 1) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_AUTO: {
                int v = ch.autoMode();
                return v != AptivHvacFunctionChannel.INVALID ? String.valueOf(v) : null;
            }
            case HvacBridge.K_FAN: {
                int v = ch.get(AptivHvacFunctionChannel.F_FAN_SPEED);
                return (v >= 0 && v <= 7) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_AIR_MODE: {
                int v = ch.airMode();
                return v != AptivHvacFunctionChannel.INVALID ? String.valueOf(v) : null;
            }
            case HvacBridge.K_DRIVER_TEMP: {
                int v = ch.get(AptivHvacFunctionChannel.F_DRIVER_TEMP);
                return isTempRaw(v) ? formatTemp(roundHalf(v / 10f)) : null;
            }
            case HvacBridge.K_PASS_TEMP: {
                int v = ch.get(AptivHvacFunctionChannel.F_PASS_TEMP);
                return isTempRaw(v) ? formatTemp(roundHalf(v / 10f)) : null;
            }
            case HvacBridge.K_FRONT_DEFROST: {
                int v = ch.get(AptivHvacFunctionChannel.F_FRONT_DEFROST);
                return (v == 0 || v == 1) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_REAR_DEFROST: {
                int v = ch.get(AptivHvacFunctionChannel.F_REAR_DEFROST);
                return (v == 0 || v == 1) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_AQS: {
                int v = ch.get(AptivHvacFunctionChannel.F_AQS_ONOFF);
                return (v == 0 || v == 1) ? String.valueOf(v) : null;
            }
            case HvacBridge.K_CYCLE: {
                int aqs = ch.get(AptivHvacFunctionChannel.F_AQS_ONOFF);
                if (aqs == 1) return "2";
                int loop = ch.get(AptivHvacFunctionChannel.F_LOOP_MODE);
                // 原始值：0=外循环 → UI 1；1/2=内循环 → UI 0（2 与库存 UI 一致按内显示）
                if (loop == 0) return "1";
                if (loop == 1 || loop == 2) return "0";
                return null;
            }
            case HvacBridge.K_DUAL: {
                int v = ch.get(AptivHvacFunctionChannel.F_ZONE_MODE);
                if (v == 0) return "1";   // 单区 = 双区同步
                if (v == 1 || v == 2) return "0";
                return null;
            }
            default:
                return null;
        }
    }

    // ---------------- 连接 ----------------

    private synchronized boolean ensureReady() {
        if (!ENABLED) return false;
        AptivHvacFunctionChannel ch = channel();
        AptivSeatFunctionChannel sc = seatChannel();
        if (available) {
            // 旧通道已可用时继续尝试升级到功能通道（原桌面控制路径）
            if (ch != null && !ch.ready() && !ch.linkageFailed()) ch.init(ctx);
            if (sc != null && !sc.ready() && !sc.linkageFailed()) sc.init(ctx);
            return true;
        }
        if (linkageFailed || ctx == null) return false;
        try {
            aptiv.support.car.AndroidCarClient.setContext(ctx);
            aptiv.support.car.AndroidCarClient and = aptiv.support.car.AndroidCarClient.getInstance();
            aptiv.support.car.AptivCarClient.setContext(ctx);
            // 两个 manager 都就绪才构造，避免 null 被构造器固化
            if (manager(and, "getCarHvacManager") == null
                    || manager(and, "getCarPropertyManager") == null) {
                if (!waitLogged) {
                    waitLogged = true;
                    L.i("Aptiv hvac manager connecting, defer init");
                }
                return false;
            }
            if (hvac == null) {
                hvac = new aptiv.support.car.AptivCarHvac(and);
            }
            if (ch != null && !ch.ready() && !ch.linkageFailed()) ch.init(ctx);
            if (sc != null && !sc.ready() && !sc.linkageFailed()) sc.init(ctx);
            boolean fnReady = ch != null && ch.ready();
            if (hvac == null && !fnReady) return false;
            available = true;
            waitLogged = false;
            readFailures = 0;
            L.i("AptivCarHvac ready" + (fnReady ? " (function channel active)" : ""));
            main.post(() -> {
                AvailabilityListener l = availabilityListener;
                if (l != null) l.onAvailable();
            });
            return true;
        } catch (LinkageError e) {
            linkageFailed = true;
            available = false;
            L.w("aptiv.core hvac absent — aptiv hvac path disabled: " + e);
            return false;
        } catch (Throwable t) {
            available = false;
            L.w("AptivCarHvac not ready: " + t);
            return false;
        }
    }

    /** 功能通道懒加载；类加载/实例化失败时一次性降级，避免模拟器崩溃 */
    private AptivHvacFunctionChannel channel() {
        if (channel == null && !channelLoadFailed) {
            try {
                channel = new AptivHvacFunctionChannel();
            } catch (LinkageError e) {
                channelLoadFailed = true;
                L.w("hvac function channel load failed: " + e);
            }
        }
        return channel;
    }

    /** 座椅 setting 通道懒加载（同样的 LinkageError 降级策略） */
    private AptivSeatFunctionChannel seatChannel() {
        if (seatChannel == null && !seatChannelLoadFailed) {
            try {
                seatChannel = new AptivSeatFunctionChannel();
            } catch (LinkageError e) {
                seatChannelLoadFailed = true;
                L.w("hvac seat channel load failed: " + e);
            }
        }
        return seatChannel;
    }

    private static Object manager(Object client, String method) {
        try { return client.getClass().getMethod(method).invoke(client); }
        catch (Throwable ignored) { return null; }
    }

    // ---------------- 归一化 ----------------

    /** UI 值 → 实车可写入值（温度 17..32、风量 1..7、座椅 0..3），用于回读比对 */
    public static String expectedValue(String key, String value) {
        switch (key) {
            case HvacBridge.K_DRIVER_TEMP:
            case HvacBridge.K_PASS_TEMP:
                return formatTemp(clampTemp(value));
            case HvacBridge.K_FAN:
                return String.valueOf(clampInt(value, 1, 7));
            case HvacBridge.K_SEAT_HEAT_D:
            case HvacBridge.K_SEAT_HEAT_P:
            case HvacBridge.K_SEAT_VENT_D:
            case HvacBridge.K_SEAT_VENT_P:
                return String.valueOf(clampInt(value, 0, 3));
            case HvacBridge.K_CYCLE:
                return String.valueOf(clampInt(value, 0, 2));
            case HvacBridge.K_AIR_MODE:
                // 功能 19 可写域 0..3（4/7 只在回读出现）
                return String.valueOf(clampInt(value, 0, 3));
            case HvacBridge.K_POWER:
            case HvacBridge.K_HVAC_ON:
            case HvacBridge.K_AUTO:
            case HvacBridge.K_FRONT_DEFROST:
            case HvacBridge.K_REAR_DEFROST:
            case HvacBridge.K_AQS:
            case HvacBridge.K_DUAL:
                return "1".equals(value) ? "1" : "0";
            default:
                return value;
        }
    }

    static float clampTemp(String value) {
        float t;
        try { t = Float.parseFloat(value.trim()); } catch (Throwable e) { t = 24f; }
        t = Math.max(17f, Math.min(TEMP_MAX, roundHalf(t)));
        return t;
    }

    private static int tempRaw(String value) {
        float t = clampTemp(value);
        return Math.round((t - TEMP_MIN) / 0.5f);
    }

    private static float roundHalf(float v) { return Math.round(v * 2f) / 2f; }

    private static String formatTemp(float t) {
        return (t == Math.floor(t)) ? String.valueOf((int) t) : String.valueOf(t);
    }

    private static int clampInt(String v, int min, int max) {
        try { return Math.max(min, Math.min(max, (int) Float.parseFloat(v.trim()))); }
        catch (Throwable t) { return min; }
    }

    /** worker 线程上的短等待（AQS 关闭 → 循环写入需要状态落定） */
    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
