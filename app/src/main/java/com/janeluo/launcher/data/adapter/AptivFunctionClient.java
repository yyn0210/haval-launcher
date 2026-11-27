package com.janeluo.launcher.data.adapter;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.SpeedUnit;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AptivCarSettingFunction 轮询 + 写通道客户端（胎压/越野/车辆设置 function）。
 *
 * 读路径为 2s 轮询；写路径（方向盘力度 58 / 驾驶模式 57 / 座椅记忆 155）
 * 与库存 VehicleV3ActorSetting 同源：setSettingFunctionValue(id, value)。
 * 写入后仍以轮询回读为准，UI 不得用写入值直接覆盖真实状态。
 *
 * 实车探针结论（2026-11-05，哈弗 H6）：
 *  - 函数值/状态可读，但整车不会主动上报这些 function（注册回调后无事件）；
 *  - 因此以 2s 周期轮询为可靠数据源，回调到达时仅作为提前刷新；
 *  - 状态 packed = state&lt;&lt;4 | reason，state=64 表示 NORMAL，16/0 表示不可用/不存在；
 *  - 无效值哨兵：字节通道 -128（0x80），16 位胎压通道 65535（0xFFFF）。
 *
 * 运行环境缺少 aptiv.core（模拟器）时 LinkageError 兜底：{@link #available()} 恒 false，
 * 上层保持空态，不影响安装与启动。
 */
public final class AptivFunctionClient {
    public interface Listener {
        /** 主线程回调；statePacked 为原值，可用 {@link #state(int)} 解包；未知为 -1 */
        void onFunction(int id, int value, int statePacked);
    }

    public interface AvailabilityListener {
        /** 主线程：Aptiv 通路首次可用（用于切回真实数据源） */
        void onAvailable();
    }

    /**
     * 行车变量（只读）：车速 km/h、档位 0=P 1=R 2=N 3=D 4=M、总里程 km；-1=本次不可读。
     * 主线程回调，仅在值变化时触发。实车无 adapter，驾驶锁/顶栏档位/总里程只能靠它。
     */
    public interface VehicleListener {
        void onVehicle(int speedKmh, int gear, int odometerKm);
    }

    /**
     * 车灯/夜间信号（只读）：
     * lowBeam = 0 关 / 1 开 / -1 不可用；night = 0 白天 / 1 夜间 / -1 不可用。
     * 主线程回调，仅在值变化时触发。自动深浅色据此切换。
     */
    public interface LightListener {
        void onLight(int lowBeam, int night);
    }

    /**
     * 车辆显示模式（原桌面 SettingManager.getDayNightMode 同源）：直接读
     * AptivCarSettingFunction.getDisplayMode()/getDisplayModeCurrent()。
     * user = 0 自动 / 1 白天 / 2 夜间；current = 1 白天 / 2 夜间；-1 = 不可用。
     * 主线程回调，仅在值变化时触发。
     */
    public interface DisplayModeListener {
        void onDisplayMode(int user, int current);
    }

    /**
     * 动力变量（只读，VHAL float 属性）：
     * torqueNm = EMS_NET_ENGINE_TRQ（发动机净扭矩，Nm），NaN=不可用；
     * torquePct = BCM_ESTIMATED_TORQUE（整车估算扭矩，0-100），NaN=不可用；
     * rpm = ENGINE_RPM，-1=不可用。主线程回调，仅在值变化时触发。
     *
     * 实车能力：H6 的 Aptiv function 193/194（轴扭矩）为 NOT_ACCESSIBLE，
     * 原车桌面因此隐藏扭矩；这里改读 VHAL 发动机扭矩，作为 H6 可用的扭矩源。
     */
    public interface PowertrainListener {
        void onPowertrain(float torqueNm, float torquePct, int rpm);
    }

    /** 写入结果（主线程）；ok=false 表示设置函数通道未就绪或 SDK 下发失败。 */
    public interface WriteCallback {
        void onResult(boolean ok);
    }

    public static final int STATE_NORMAL = 64;          // FUNCTION_STATE_NORMAL
    public static final int STATE_NOT_ACCESSIBLE = 16;  // STATE_NOT_ACCESSIBLE
    public static final int STATE_NOT_EXIST = 0;        // STATE_NOT_EXIST
    public static final int VALUE_BYTE_INVALID = -128;  // 1 字节通道无效哨兵
    public static final int VALUE_U16_INVALID = 0xFFFF; // 胎压 16 位通道无效哨兵

    /** 越野 function id（探针报告 / AptivCarSettingFunction 常量） */
    public static final int F_OFFROAD_SETTINGS = 8;
    public static final int F_DRIVING_MODE_DIS = 57;
    public static final int F_DRIVING_MODE_ESP = 59;

    /** 车辆设置 function id（与库存 VehicleV3ActorSetting 同源） */
    public static final int F_DRIVING_MODE = 57;               // 0 标准 / 1 运动 / 6 经济
    public static final int F_EPS_STEERING_MODE = 58;          // 0 舒适 / 1 运动 / 2 轻便
    public static final int F_CHAIR_MEMORY_POSITION = 155;     // 1/2/3 保存，4/5/6 切换
    public static final int F_CHAIR_MEMORY_RESULT = 156;       // 1/3/5 成功，2/4/6 失败
    public static final int F_CHAIR_MEMORY_STATUS = 157;       // int[]，当前实现不解析

    // EPS 方向盘力度（AptivCarSettingFunction.EPS_STEERING_MODE_*）
    public static final int EPS_COMFORT = 0;
    public static final int EPS_SPORT = 1;
    public static final int EPS_LIGHT = 2;

    // 座椅记忆动作（AptivCarSettingFunction.CHAIR_MEMORY_POSITION_*）
    public static final int CHAIR_SET_1 = 1, CHAIR_SET_2 = 2, CHAIR_SET_3 = 3;
    public static final int CHAIR_RECALL_1 = 4, CHAIR_RECALL_2 = 5, CHAIR_RECALL_3 = 6;
    public static final int F_TIRE_FL = 160, F_TIRE_FR = 161, F_TIRE_RL = 162, F_TIRE_RR = 163;
    public static final int F_TEMP_FL = 164, F_TEMP_FR = 165, F_TEMP_RL = 166, F_TEMP_RR = 167;
    public static final int F_TIRE_PRESSURE_UNIT = 184;
    public static final int F_TIRE_TEMP_UNIT = 185;
    /** 仪表域：原桌面实车注册并读取（反编译证据 2026-11-06） */
    public static final int F_CLUSTER_RANGE_FUEL = 1800;      // 燃油续航 km（raw）
    public static final int F_CLUSTER_RANGE_EV = 1801;        // 纯电续航 km（raw）
    public static final int F_CLUSTER_OUTSIDE_TEMP = 1809;    // 外温 raw，℃ = raw*0.5-40
    /** 待实车标定（本轮仅打日志，不上屏） */
    public static final int F_CLUSTER_MELEAGE_TOTAL = 1798;   // 总里程（单位待确认）
    public static final int F_INFORMATION_SOC = 225;          // SOC（raw/10，待确认）
    public static final int F_RE300_BATTERY_SOC = 303;        // 原桌面注册的 SOC 候选
    public static final int F_BAROMETER = 186;
    // 差速锁 function（187/188/189/190/191/197/198）实车全部 NOT_EXIST，已从本工程移除。
    public static final int F_FRONT_AXLE_TORQUE = 193;
    public static final int F_REAR_AXLE_TORQUE = 194;
    public static final int F_ALTITUDE = 196;
    public static final int F_DRIVING_MODE_CONFIG = 261;
    public static final int F_DRIVING_MODE_OPTION = 262;
    /** 近光灯开闭（V3E 常量；仅作显示模式不可用时的兜底） */
    public static final int F_LIGHT_LOW_BEAM = 0x311;

    // 车辆显示模式（AptivCarSettingFunction.getDisplayMode 取值）
    public static final int F_DISPLAY_MODE = 241;             // Aptiv function 常量（property 561000452）
    public static final int DISPLAY_MODE_AUTO = 0;
    public static final int DISPLAY_MODE_DAY = 1;
    public static final int DISPLAY_MODE_NIGHT = 2;

    /**
     * VHAL 车灯属性（GWM 车辆属性 ID）：
     * P_LOW_BEAM_STATUS = HEADLIGHTS_LOW_BEAM_STATUS（0 关 / 非 0 开）；
     * P_NIGHT_MODE = NIGHT_MODE / CarSensorManager.SENSOR_TYPE_NIGHT（0 白天 / 1 夜间）。
     */
    public static final int P_LOW_BEAM_STATUS = 0x11400EE2;
    public static final int P_NIGHT_MODE = 0x11200407;

    /**
     * VHAL 动力属性（GWM V3 vendor 属性，float）。
     * 来自原车 VehiclePropertyIds：EMS_NET_ENGINE_TRQ / BCM_ESTIMATED_TORQUE / ENGINE_RPM。
     * 本车 Aptiv function 193/194 不可访问，发动机扭矩是实际可用的扭矩来源。
     */
    public static final int P_ENGINE_TORQUE_NM = 0x11600D0F;   // EMS_NET_ENGINE_TRQ (float)
    public static final int P_ESTIMATED_TORQUE = 0x116002ED;   // BCM_ESTIMATED_TORQUE (float)
    public static final int P_ENGINE_RPM = 0x11600305;         // GWM ENGINE_RPM (float)
    public static final int P_ENGINE_RPM_STD = 0x00000405;     // AOSP ENGINE_RPM (float)
    public static final int P_ENGINE_SPEED_VD = 0x11400D50;    // EMS_VD_SPD_ENG (int32)
    public static final int P_ENGINE_STATUS = 0x11400D5B;      // EMS_STATUS_ENGINE (int32，诊断用)
    public static final int P_IGNITION_STATE = 0x11400409;     // IGNITION_STATE (int32，诊断用)
    public static final int P_ENGINE_OIL_TEMP = 0x11600304;    // ENGINE_OIL_TEMP (float，诊断用)

    private static final long POLL_MS = 2000;
    private static final long RETRY_MS = 1000;

    private static final AptivFunctionClient sInstance = new AptivFunctionClient();
    public static AptivFunctionClient get() { return sInstance; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Integer> ids = new HashSet<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final Map<Integer, Integer> lastValue = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> lastState = new ConcurrentHashMap<>();
    private final Map<Integer, Boolean> propSupport = new ConcurrentHashMap<>();

    /** 数据探针：function id → {最近值, 最近 statePacked}，供面板/报告核对原始量纲。 */
    public Map<Integer, int[]> rawFunctionSnapshot() {
        Map<Integer, int[]> out = new java.util.TreeMap<>();
        for (Map.Entry<Integer, Integer> e : lastValue.entrySet()) {
            Integer st = lastState.get(e.getKey());
            out.put(e.getKey(), new int[]{e.getValue(),
                    st == null ? Integer.MIN_VALUE : st});
        }
        for (Map.Entry<Integer, Integer> e : lastState.entrySet()) {
            if (!out.containsKey(e.getKey())) {
                Integer v = lastValue.get(e.getKey());
                out.put(e.getKey(), new int[]{v == null ? Integer.MIN_VALUE : v, e.getValue()});
            }
        }
        return out;
    }

    /** 当前注册轮询的 function id（升序）。 */
    public java.util.List<Integer> watchedFunctionIds() {
        synchronized (ids) {
            java.util.List<Integer> out = new ArrayList<>(ids);
            java.util.Collections.sort(out);
            return out;
        }
    }

    private Context ctx;
    private Object settingFunction; // 隔离 aptiv 类型引用，避免类加载期链接失败
    private Object propertyManager; // CarPropertyManager：车速原始 float（0x11600207）
    private Object variable;        // AptivCarVariable：档位/总里程（库存 VehicleV3ActorSpeed 同源）
    private Object carAudio;        // AptivCarAudio：CarAudioManager 音量组（库存 VehicleV3Actor 同源）
    private Object androidCarClient, aptivCarClient; // 构建 AptivCarAudio 用（音量组晚于 client 就绪时重建）
    private long lastCarAudioTryMs;
    private HandlerThread workerThread;
    private Handler worker;
    private volatile boolean available;
    private volatile boolean linkageFailed;
    private volatile boolean polling;
    private volatile boolean waitLogged;
    private volatile AvailabilityListener availabilityListener;
    private volatile VehicleListener vehicleListener;
    private volatile LightListener lightListener;
    private volatile DisplayModeListener displayModeListener;
    private volatile PowertrainListener powertrainListener;
    private int lastSpeed = -2, lastGear = -2, lastOdo = -2;
    /** 车速原始量纲：0.1=原始值为 0.1km/h；1=km/h；-1=待判定。 */
    private volatile float speedRawScale = -1f;
    private int lastLowBeam = -2, lastNight = -2;
    private int lastDisplayUser = -2, lastDisplayCurrent = -2;
    private boolean lightRawLogged;
    private boolean displayRawLogged;
    private float lastTorqueNm = Float.NaN, lastTorquePct = Float.NaN;
    private int lastRpm = -2;
    private String rpmDebug = "";
    private volatile int subRpm = -1;
    private volatile long subRpmAt = 0;
    private Object rpmCallback;

    private AptivFunctionClient() {}

    /** packed = state | reason；state 占高 4 位（MASK_STATE=0xF0，NORMAL=0x40=64） */
    public static int state(int packed) { return packed < 0 ? -1 : packed & 0xF0; }
    public static int reason(int packed) { return packed < 0 ? -1 : packed & 0x0F; }

    public boolean available() { return available; }
    public boolean linkageFailed() { return linkageFailed; }

    /** 由 DataHub 在 Application 启动时注入 */
    public void attach(Context c) { ctx = c.getApplicationContext(); }

    /** 首次可用回调（主线程），用于清除演示数据并切回真实源 */
    public void setAvailabilityListener(AvailabilityListener l) { availabilityListener = l; }

    /** 行车变量监听（车速/档位）；设置后随 2s 轮询一起读取 */
    public void setVehicleListener(VehicleListener l) {
        vehicleListener = l;
        if (l != null) start();
    }

    /** 车灯/夜间信号监听；设置后随 2s 轮询一起读取 */
    public void setLightListener(LightListener l) {
        lightListener = l;
        if (l != null) start();
    }

    /** 重放最近一次车灯/夜间信号（源切换/启动后恢复自动深浅色） */
    public void replayLight() {
        final int low = lastLowBeam, night = lastNight;
        if (low == -2 && night == -2) return;
        main.post(() -> {
            LightListener l = lightListener;
            if (l != null) l.onLight(low < 0 ? -1 : low, night < 0 ? -1 : night);
        });
    }

    /** 车辆显示模式监听（自动深浅色的主信号） */
    public void setDisplayModeListener(DisplayModeListener l) {
        displayModeListener = l;
        // getDisplayMode()/Current() 直接按 initFunction 建立的 mPropertyMap 读 241，
        // 不依赖 registerFunction；轮询读取即可，无需把 240 加进 function 值轮询。
        if (l != null) start();
    }

    /** 重放最近一次显示模式（源切换/启动后恢复自动深浅色） */
    public void replayDisplayMode() {
        final int user = lastDisplayUser, current = lastDisplayCurrent;
        if (user == -2 && current == -2) return;
        main.post(() -> {
            DisplayModeListener l = displayModeListener;
            if (l != null) l.onDisplayMode(user < 0 ? -1 : user, current < 0 ? -1 : current);
        });
    }

    /** 动力变量监听（发动机扭矩/估算扭矩/转速）；设置后随 2s 轮询一起读取 */
    public void setPowertrainListener(PowertrainListener l) {
        powertrainListener = l;
        if (l != null) start();
    }

    /** 重放最近一次动力变量（源切换/reset 后恢复 UI） */
    public void replayPowertrain() {
        final float nm = lastTorqueNm, pct = lastTorquePct;
        final int rpm = lastRpm;
        if (Float.isNaN(nm) && Float.isNaN(pct) && rpm < 0) return;
        main.post(() -> {
            PowertrainListener l = powertrainListener;
            if (l != null) l.onPowertrain(nm, pct, rpm);
        });
    }

    /** 注册需要读取的 function id（幂等；首次调用启动轮询） */
    public void register(int... funcIds) {
        final List<Integer> added = new ArrayList<>();
        synchronized (ids) {
            for (int id : funcIds) {
                if (!ids.contains(id)) { ids.add(id); added.add(id); }
            }
        }
        start();
        // 已连接后新增的 id 补注册（registerFunction 是回调/状态可读的前提）
        if (available && !added.isEmpty() && worker != null) {
            worker.post(() -> {
                for (Integer id : added) {
                    try {
                        ((aptiv.support.car.AptivCarSettingFunction) settingFunction).registerFunction(id);
                    } catch (Throwable ignored) {}
                }
            });
        }
    }

    /**
     * 写设置函数（主线程回调）。只有 setting function 通路就绪时才下发；
     * 不直接改本地缓存，等下一轮 2s 轮询回读后再由 listener 推送真实值。
     */
    public void setFunction(final int id, final int value, final WriteCallback cb) {
        final Handler w = worker;
        final Object fn = settingFunction;
        if (!available || w == null || fn == null) {
            if (cb != null) main.post(() -> cb.onResult(false));
            return;
        }
        w.post(() -> {
            boolean ok = false;
            try {
                ((aptiv.support.car.AptivCarSettingFunction) fn)
                        .setSettingFunctionValue(id, value);
                ok = true;
                L.i("aptiv setting fn " + id + " -> " + value);
            } catch (Throwable t) {
                L.w("aptiv setting fn " + id + " write failed: " + t);
            }
            final boolean r = ok;
            main.post(() -> { if (cb != null) cb.onResult(r); });
        });
    }

    /** 最近一次轮询值；未读到时返回 {@link Integer#MIN_VALUE}。 */
    public int lastValueOf(int id) {
        Integer v = lastValue.get(id);
        return v == null ? Integer.MIN_VALUE : v;
    }

    /** 最近一次 packed 状态（state&lt;&lt;4 | reason）；未读到时返回 {@link Integer#MIN_VALUE}。 */
    public int lastStateOf(int id) {
        Integer s = lastState.get(id);
        return s == null ? Integer.MIN_VALUE : s;
    }

    // ---------------- 音量组（CarAudioManager） ----------------
    //
    // 实车 v3aptiv 的音量由 CarAudioService 的音量组管理：库存 VehicleV3Actor
    // getGroupVolume/setGroupVolume → AptivCarAudio → CarAudioManager.setGroupVolume。
    // 普通 AudioManager.setStreamVolume(STREAM_MUSIC) 改的是软件流音量，功放不跟随，
    // 所以控制中心必须走这里；无 aptiv / 无 CarAudioManager 时由调用方回退。

    /** 音量组（VG_MEDIA）是否可用。 */
    public boolean carVolumeAvailable() {
        if (!available) return false;
        if (carAudio == null) {
            // CarAudioManager 可能比 setting function 晚就绪：低频重试，别把音量永久锁死在流音量
            long now = SystemClock.uptimeMillis();
            if (now - lastCarAudioTryMs < 15000) return false;
            lastCarAudioTryMs = now;
            if (!buildCarAudio()) return false;
        }
        int max = carVolumeMax();
        int min = carVolumeMin();
        if (max > 0 && max > min) return true;
        long now = SystemClock.uptimeMillis();
        if (now - lastCarAudioTryMs >= 15000) {
            lastCarAudioTryMs = now;
            buildCarAudio();
        }
        return false;
    }

    private boolean buildCarAudio() {
        Object and = androidCarClient, apt = aptivCarClient;
        if (and == null || apt == null) return false;
        try {
            carAudio = new aptiv.support.car.AptivCarAudio(
                    (aptiv.support.car.AndroidCarClient) and,
                    (aptiv.support.car.AptivCarClient) apt);
            L.i("AptivCarAudio ready");
            return true;
        } catch (Throwable t) {
            L.w("AptivCarAudio init failed: " + t);
            return false;
        }
    }

    public int carVolumeMax() {
        Object a = carAudio;
        if (a == null) return -1;
        try {
            return ((aptiv.support.car.AptivCarAudio) a)
                    .getGroupMaxVolume(aptiv.support.car.AptivCarAudio.VolumeGroup.VG_MEDIA);
        } catch (Throwable t) {
            L.w("car volume max failed: " + t);
            return -1;
        }
    }

    public int carVolumeMin() {
        Object a = carAudio;
        if (a == null) return -1;
        try {
            return ((aptiv.support.car.AptivCarAudio) a)
                    .getGroupMinVolume(aptiv.support.car.AptivCarAudio.VolumeGroup.VG_MEDIA);
        } catch (Throwable t) {
            L.w("car volume min failed: " + t);
            return -1;
        }
    }

    /** 当前媒体音量索引；失败返回 {@link Integer#MIN_VALUE}。 */
    public int carVolumeIndex() {
        Object a = carAudio;
        if (a == null) return Integer.MIN_VALUE;
        try {
            return ((aptiv.support.car.AptivCarAudio) a)
                    .getGroupVolume(aptiv.support.car.AptivCarAudio.VolumeGroup.VG_MEDIA);
        } catch (Throwable t) {
            L.w("car volume read failed: " + t);
            return Integer.MIN_VALUE;
        }
    }

    /** 写入媒体音量索引；失败返回 false（权限/未连接）。 */
    public boolean setCarVolumeIndex(int index) {
        Object a = carAudio;
        if (a == null) return false;
        try {
            ((aptiv.support.car.AptivCarAudio) a)
                    .setGroupVolume(aptiv.support.car.AptivCarAudio.VolumeGroup.VG_MEDIA, index);
            return true;
        } catch (Throwable t) {
            L.w("car volume write failed: " + t);
            return false;
        }
    }

    public void addListener(Listener l) {
        synchronized (listeners) {
            if (!listeners.contains(l)) listeners.add(l);
        }
        start();
    }

    /** 重放最近一次车速/档位（源切换/reset 后恢复 UI；轮询只在变化时回调） */
    public void replayVehicle() {
        final int sp = lastSpeed, g = lastGear, o = lastOdo;
        if (sp == -2 && g == -2 && o == -2) return;
        main.post(() -> {
            VehicleListener l = vehicleListener;
            if (l != null) l.onVehicle(sp, g, o);
        });
    }

    /** 把最近一次值/状态重放给监听者（源切换/状态 reset 后恢复 UI；轮询只在变化时回调） */
    public void replay() {
        int[] snapshot;
        synchronized (ids) { snapshot = toArray(ids); }
        for (final int id : snapshot) {
            Integer v = lastValue.get(id), s = lastState.get(id);
            if (v == null && s == null) continue;
            final int fv = v == null ? -1 : v;
            final int fs = s == null ? -1 : s;
            main.post(() -> dispatch(id, fv, fs));
        }
    }

    public void removeListener(Listener l) {
        synchronized (listeners) { listeners.remove(l); }
    }

    // ---------------- 内部 ----------------

    private void start() {
        if (polling || linkageFailed) return;
        polling = true;
        if (workerThread == null) {
            workerThread = new HandlerThread("aptiv-fn-poll");
            workerThread.start();
            worker = new Handler(workerThread.getLooper());
        }
        worker.post(pollOnce);
    }

    private final Runnable pollOnce = new Runnable() {
        @Override public void run() {
            if (!ensureReady()) {
                if (linkageFailed) { polling = false; return; }
                if (worker != null) worker.postDelayed(this, RETRY_MS);
                return;
            }
            int[] snapshot;
            synchronized (ids) { snapshot = toArray(ids); }
            for (int id : snapshot) {
                int value = Integer.MIN_VALUE, state = Integer.MIN_VALUE;
                try {
                    value = ((aptiv.support.car.AptivCarSettingFunction) settingFunction)
                            .getVehicleFunctionValue(id);
                } catch (Throwable ignored) {}
                try {
                    state = ((aptiv.support.car.AptivCarSettingFunction) settingFunction)
                            .getVehicleFunctionState(id);
                } catch (Throwable ignored) {}
                boolean vChanged = value != Integer.MIN_VALUE && !eq(lastValue.get(id), value);
                boolean sChanged = state != Integer.MIN_VALUE && !eq(lastState.get(id), state);
                if (value != Integer.MIN_VALUE) lastValue.put(id, value);
                if (state != Integer.MIN_VALUE) lastState.put(id, state);
                if (!vChanged && !sChanged) continue;
                final int fid = id, fv = currentValue(id), fs = currentState(id);
                main.post(() -> dispatch(fid, fv, fs));
            }
            // 行车变量：库存桌面 VehicleV3ActorSetting.getVehicleSpeed()/getVehicleGear() 同源。
            // 本车无 adapter，car.basic.vehicle_speed 永远不来，驾驶锁必须靠这里。
            if (vehicleListener != null) {
                int speed = -1, gear = -1, odo = -1;
                float rawSpeed = -1f, rawScale = 1f;
                try {
                    // 与库存 VehicleV3ActorSpeed 的 callback 一致：直接读 0x11600207 的 float。
                    // 但实车 VHAL 可能以 0.1km/h 上报（2026-11-28 用户反馈：表显 30 多、
                    // 悬浮球 300 多），因此先按 CarPropertyConfig.max 判定量纲，再换算。
                    rawSpeed = readFloatProperty(propertyManager, 0x11600207);
                    if (rawSpeed >= 0f) {
                        rawScale = speedRawScale(rawSpeed);
                        speed = SpeedUnit.vhalKmh(rawSpeed, rawScale);
                    }
                } catch (Throwable ignored) {}
                try {
                    Object v = variable;
                    if (v != null) {
                        int g = ((aptiv.support.car.AptivCarVariable) v).getVehicleGear();
                        if (g >= 0 && g <= 4) gear = g;
                        int o = ((aptiv.support.car.AptivCarVariable) v).getVehicleOdometer();
                        if (o >= 0 && o <= 999999) odo = o;
                    } else {
                        int g = ((aptiv.support.car.AptivCarSettingFunction) settingFunction)
                                .getVehicleGear();
                        if (g >= 0 && g <= 4) gear = g;
                    }
                } catch (Throwable ignored) {}
                if (speed != lastSpeed || gear != lastGear || odo != lastOdo) {
                    lastSpeed = speed;
                    lastGear = gear;
                    lastOdo = odo;
                    final int fs = speed, fg = gear, fo = odo;
                    final float fr = rawSpeed, fsc = rawScale;
                    L.i("aptiv vehicle speed=" + fs + " gear=" + fg
                            + " odo=" + fo + " rawSpeed=" + fr + " rawScale=" + fsc);
                    main.post(() -> {
                        VehicleListener l = vehicleListener;
                        if (l != null) l.onVehicle(fs, fg, fo);
                    });
                }
            }
            // 车灯/夜间：自动深浅色的数据源。低灯关闭也要能切回浅色，因此必须常轮询。
            if (lightListener != null) {
                int rawLow = readSupportedInt(P_LOW_BEAM_STATUS);
                // NIGHT_MODE 是 BOOLEAN 属性（0x11200407），优先按 boolean 读
                int rawNight = readOnOffProperty(P_NIGHT_MODE, true);
                int low = onOff(rawLow);
                int night = rawNight;
                if (!lightRawLogged && (rawLow != Integer.MIN_VALUE || rawNight != Integer.MIN_VALUE)) {
                    lightRawLogged = true;
                    L.i("aptiv light raw lowBeam=" + rawLow + " night=" + rawNight
                            + " -> low=" + low + " night=" + night);
                }
                if (low != lastLowBeam || night != lastNight) {
                    lastLowBeam = low;
                    lastNight = night;
                    L.i("aptiv light lowBeam=" + low + " night=" + night);
                    main.post(() -> {
                        LightListener l = lightListener;
                        if (l != null) l.onLight(low, night);
                    });
                }
            }
            // 显示模式：原桌面 SettingManager 自动深浅色的真正数据源。
            // getDisplayMode = 用户设置（0 自动/1 白天/2 夜间），
            // getDisplayModeCurrent = 车辆当前日/夜（自动模式下随大灯/光感变化）。
            if (displayModeListener != null) {
                int user = readDisplayMode();
                int current = readDisplayModeCurrent();
                if (!displayRawLogged && (user != -1 || current != -1)) {
                    displayRawLogged = true;
                    L.i("aptiv display mode user=" + user + " current=" + current);
                }
                if (user != lastDisplayUser || current != lastDisplayCurrent) {
                    lastDisplayUser = user;
                    lastDisplayCurrent = current;
                    L.i("aptiv display mode user=" + user + " current=" + current);
                    main.post(() -> {
                        DisplayModeListener l = displayModeListener;
                        if (l != null) l.onDisplayMode(user, current);
                    });
                }
            }
            // 动力变量：原车 function 193/194 在本车 NOT_ACCESSIBLE，改读 VHAL float 属性。
            // 发动机净扭矩优先，估算扭矩兜底；属性不支持时只探测一次，不反复抛异常。
            if (powertrainListener != null) {
                float torqueNm = readSupportedFloat(P_ENGINE_TORQUE_NM);
                float torquePct = readSupportedFloat(P_ESTIMATED_TORQUE);
                int rpm = readRpm();
                if (!sameFloat(torqueNm, lastTorqueNm)
                        || !sameFloat(torquePct, lastTorquePct)
                        || rpm != lastRpm) {
                    lastTorqueNm = torqueNm;
                    lastTorquePct = torquePct;
                    lastRpm = rpm;
                    L.i("aptiv powertrain torqueNm=" + torqueNm
                            + " torquePct=" + torquePct + " rpm=" + rpm
                            + " (" + rpmDebug + ")");
                    final float fnm = torqueNm, fpct = torquePct;
                    final int frpm = rpm;
                    main.post(() -> {
                        PowertrainListener l = powertrainListener;
                        if (l != null) l.onPowertrain(fnm, fpct, frpm);
                    });
                }
            }
            if (worker != null) worker.postDelayed(this, POLL_MS);
        }
    };

    private static boolean eq(Integer boxed, int v) { return boxed != null && boxed == v; }
    private int currentValue(int id) { Integer v = lastValue.get(id); return v == null ? -1 : v; }
    private int currentState(int id) { Integer s = lastState.get(id); return s == null ? -1 : s; }

    private static int[] toArray(Set<Integer> set) {
        int[] a = new int[set.size()];
        int i = 0;
        for (Integer v : set) a[i++] = v;
        return a;
    }

    private void dispatch(int id, int value, int state) {
        List<Listener> copy;
        synchronized (listeners) { copy = new ArrayList<>(listeners); }
        for (Listener l : copy) {
            try { l.onFunction(id, value, state); } catch (Throwable t) { L.e("aptiv listener " + id, t); }
        }
    }

    private static Object manager(Object client, String method) {
        try { return client.getClass().getMethod(method).invoke(client); }
        catch (Throwable ignored) { return null; }
    }

    /** 反射读 float 车辆属性；失败返回 -1 */
    private static float readFloatProperty(Object pm, int propertyId) {
        if (pm == null) return -1f;
        try {
            Object v = pm.getClass().getMethod("getFloatProperty", int.class, int.class)
                    .invoke(pm, propertyId, 0);
            return v == null ? -1f : ((Number) v).floatValue();
        } catch (Throwable t) {
            return -1f;
        }
    }

    /** 反射读 float 车辆属性；失败返回 NaN（用于区分「属性不支持」与合法的 0） */
    private static float readFloatPropertyNaN(Object pm, int propertyId) {
        if (pm == null) return Float.NaN;
        try {
            Object v = pm.getClass().getMethod("getFloatProperty", int.class, int.class)
                    .invoke(pm, propertyId, 0);
            return v == null ? Float.NaN : ((Number) v).floatValue();
        } catch (Throwable t) {
            return Float.NaN;
        }
    }

    private static boolean sameFloat(float a, float b) {
        if (Float.isNaN(a) && Float.isNaN(b)) return true;
        if (Float.isNaN(a) || Float.isNaN(b)) return false;
        return Math.abs(a - b) < 0.01f;
    }

    /** 反射读 CarPropertyConfig 的 min/max，实车日志用于标定量纲；不可用返回空串。 */
    private static String configRange(Object cfg) {
        try {
            Object min = cfg.getClass().getMethod("getMinValue").invoke(cfg);
            Object max = cfg.getClass().getMethod("getMaxValue").invoke(cfg);
            return " min=" + min + " max=" + max;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * 原始车速量纲判定：部分 VHAL 以 0.1km/h 上报（实车表显 30 多、悬浮球 300 多）。
     * 优先用 CarPropertyConfig.max 判定（>300 视为 0.1 单位）；配置不可用且原始值越过
     * 240km/h 现实上限时按 0.1 兜底。配置未知的低速样本暂按 km/h 且不缓存，
     * 等配置可读或出现高速样本后再定，避免一次误判锁死量纲。
     */
    private float speedRawScale(float raw) {
        float s = speedRawScale;
        if (s > 0f) return s;
        s = 1f;
        boolean known = false;
        try {
            Object cfg = propertyManager.getClass()
                    .getMethod("getCarPropertyConfig", int.class)
                    .invoke(propertyManager, 0x11600207);
            if (cfg != null) {
                Object maxObj = cfg.getClass().getMethod("getMaxValue").invoke(cfg);
                double max = maxObj instanceof Number ? ((Number) maxObj).doubleValue() : -1;
                if (max > 0) {
                    known = true;
                    if (max > 300) s = 0.1f;
                }
                L.i("aptiv speed config" + configRange(cfg) + " -> rawScale=" + s);
            }
        } catch (Throwable t) {
            L.i("aptiv speed config unavailable: " + t);
        }
        if (raw > 260f) {
            s = 0.1f;
            L.i("aptiv speed raw=" + raw + " >260, assume 0.1km/h unit");
        }
        if (known || s < 1f) speedRawScale = s;
        return s;
    }

    /**
     * 读取一个 VHAL float 属性；首次读取前用 CarPropertyConfig 探测是否被整车支持。
     * 不支持/读取失败只记录一次，之后直接返回 NaN，避免每 2s 抛异常刷日志。
     */
    private float readSupportedFloat(int id) {
        if (propertyManager == null) return Float.NaN;
        Boolean support = propSupport.get(id);
        if (Boolean.FALSE.equals(support)) return Float.NaN;
        if (support == null) {
            try {
                Object cfg = propertyManager.getClass()
                        .getMethod("getCarPropertyConfig", int.class)
                        .invoke(propertyManager, id);
                if (cfg == null) {
                    propSupport.put(id, false);
                    L.i("aptiv prop 0x" + Integer.toHexString(id) + " unsupported");
                    return Float.NaN;
                }
                propSupport.put(id, true);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " supported" + configRange(cfg));
            } catch (NoSuchMethodException ignored) {
                // 运行时无 config API：直接尝试读取
            } catch (Throwable t) {
                // config 查询失败（属性不在 config list/权限/未连接）：一次降级，不再每 2s 重试
                propSupport.put(id, false);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " config unavailable: " + t);
                return Float.NaN;
            }
        }
        float v = readFloatPropertyNaN(propertyManager, id);
        if (Float.isNaN(v)) {
            if (support == null) {
                propSupport.put(id, false);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " read failed, disabled");
            }
            return Float.NaN;
        }
        if (support == null) propSupport.put(id, true);
        return v;
    }

    /**
     * 部分 VHAL 只在 registerCallback 订阅后才推送 on-change 属性。
     * 这里用动态代理订阅 ENGINE_RPM（stub android.car.jar 无该接口类型），
     * 收到事件后缓存 5s，readRpm 优先使用。
     */
    private void subscribeRpm() {
        if (propertyManager == null || rpmCallback != null) return;
        try {
            L.i("aptiv pm class=" + propertyManager.getClass().getName());
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (java.lang.reflect.Method m : propertyManager.getClass().getMethods()) {
                String sig = m.getName() + "/" + m.getParameterCount();
                if (seen.add(sig)) L.i("  pm." + sig);
                if ("registerListener".equals(m.getName())) {
                    StringBuilder sb = new StringBuilder("  regListener params:");
                    for (Class<?> p : m.getParameterTypes()) {
                        sb.append(" ").append(p.getName()).append("(iface=").append(p.isInterface()).append(")");
                    }
                    L.i(sb.toString());
                }
            }
            for (Class<?> c : propertyManager.getClass().getDeclaredClasses()) {
                L.i("  nested " + c.getName() + " iface=" + c.isInterface());
            }
            // stub android.car.jar 无回调类型，直接从 CarPropertyManager 的
            // registerCallback 方法签名里取第一个参数类型，兼容不同 ROM 的类名。
            java.lang.reflect.Method reg = null;
            for (java.lang.reflect.Method m : propertyManager.getClass().getMethods()) {
                if (!"registerCallback".equals(m.getName())) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length == 3 && pt[1] == int.class && pt[2] == float.class) {
                    reg = m;
                    break;
                }
                if (reg == null && pt.length >= 2 && pt[1] == int.class) reg = m;
            }
            if (reg == null) {
                L.w("aptiv rpm subscribe: registerCallback not found");
                return;
            }
            final Class<?> cbClass = reg.getParameterTypes()[0];
            L.i("aptiv rpm callback type=" + cbClass.getName()
                    + " reg=" + reg.getName() + "/" + reg.getParameterCount());
            ClassLoader cbLoader = cbClass.getClassLoader();
            if (cbLoader == null) cbLoader = AptivFunctionClient.class.getClassLoader();
            Object cb = Proxy.newProxyInstance(cbLoader,
                    new Class<?>[]{cbClass}, (proxy, method, args) -> {
                        if ("onChangeEvent".equals(method.getName())
                                && args != null && args.length == 1) {
                            try {
                                Object pv = args[0];
                                int pid = ((Number) pv.getClass()
                                        .getMethod("getPropertyId").invoke(pv)).intValue();
                                if (pid == P_ENGINE_RPM) {
                                    Object v = pv.getClass().getMethod("getValue").invoke(pv);
                                    if (v instanceof Number) {
                                        float f = ((Number) v).floatValue();
                                        if (f >= 0f && f <= 12000f) {
                                            subRpm = Math.round(f);
                                            subRpmAt = SystemClock.elapsedRealtime();
                                            L.i("aptiv rpm event value=" + f);
                                        }
                                    }
                                }
                            } catch (Throwable t) {
                                L.w("aptiv rpm event parse: " + t);
                            }
                        }
                        return null;
                    });
            try {
                if (reg.getParameterCount() == 3) {
                    reg.invoke(propertyManager, cb, P_ENGINE_RPM, 0f);
                } else {
                    reg.invoke(propertyManager, cb, P_ENGINE_RPM);
                }
            } catch (Throwable first) {
                // 个别实现不接受 0Hz（on-change），退回 1Hz
                if (reg.getParameterCount() == 3) {
                    reg.invoke(propertyManager, cb, P_ENGINE_RPM, 1f);
                } else {
                    throw first;
                }
            }
            rpmCallback = cb;
            L.i("aptiv rpm subscription registered");
        } catch (Throwable t) {
            L.w("aptiv rpm subscribe failed: " + t);
        }
    }

    /**
     * 转速候选（H6 实测 0x11600305 可读但当前恒 0，疑似未接真实信号）：
     *  1. GWM float ENGINE_RPM 0x11600305
     *  2. AOSP float ENGINE_RPM 0x00000405
     *  3. GWM INT32 EMS_VD_SPD_ENG 0x11400D50（实车最可能的可用源）
     * 同时读取三个候选并打印 raw；优先取非零且可归一化的值，全 0 视为发动机未起机返回 0。
     */
    private int readRpm() {
        long now = SystemClock.elapsedRealtime();
        if (subRpm >= 0 && now - subRpmAt < 5000) {
            rpmDebug = "src=sub value=" + subRpm;
            return subRpm;
        }
        float gwm = readSupportedFloat(P_ENGINE_RPM);
        float std = readSupportedFloat(P_ENGINE_RPM_STD);
        int vdRaw = readSupportedInt(P_ENGINE_SPEED_VD);
        int engStatus = readSupportedInt(P_ENGINE_STATUS);
        int ignition = readSupportedInt(P_IGNITION_STATE);
        float oilTemp = readSupportedFloat(P_ENGINE_OIL_TEMP);
        int vdRpm = vdRaw == Integer.MIN_VALUE ? -1 : normalizeRpm(vdRaw);
        int gwmRpm = (!Float.isNaN(gwm) && gwm >= 0f && gwm <= 12000f) ? Math.round(gwm) : -1;
        int stdRpm = (!Float.isNaN(std) && std >= 0f && std <= 12000f) ? Math.round(std) : -1;

        int rpm;
        String src;
        if (vdRpm > 0) {
            rpm = vdRpm;
            src = "ems-vd";
        } else if (gwmRpm > 0) {
            rpm = gwmRpm;
            src = "gwm-float";
        } else if (stdRpm > 0) {
            rpm = stdRpm;
            src = "aosp-float";
        } else if (vdRpm == 0 || gwmRpm == 0 || stdRpm == 0) {
            rpm = 0; // 发动机未起机，0 是有效值
            src = vdRpm == 0 ? "ems-vd" : gwmRpm == 0 ? "gwm-float" : "aosp-float";
        } else {
            rpm = -1;
            src = "none";
        }
        rpmDebug = "src=" + src + " gwm=" + gwm + " std=" + std
                + " vdRaw=" + vdRaw + " vdRpm=" + vdRpm
                + " engStatus=" + engStatus + " ign=" + ignition
                + " oil=" + oilTemp + " -> " + rpm;
        return rpm;
    }

    /** 车灯/夜间原始值归一化：0=关/白天，正数=开/夜间，负数/哨兵=不可用。 */
    private static int onOff(int raw) {
        if (raw < 0 || raw == VALUE_U16_INVALID) return -1;
        return raw == 0 ? 0 : 1;
    }

    private static int normalizeRpm(int raw) {
        if (raw < 0 || raw == 0xFFFF) return -1;
        if (raw <= 12000) return raw;                 // rpm
        if (raw <= 48000) return Math.round(raw / 4f); // 0.25 rpm
        if (raw <= 96000) return Math.round(raw / 8f); // 0.125 rpm
        return -1;
    }

    /**
     * 读取车辆显示模式用户设置（0 自动 / 1 白天 / 2 夜间）。
     * 与原桌面 VehicleV3ActorSetting.getDisplayMode() 完全同源：AptivCarSettingFunction。
     */
    private int readDisplayMode() {
        Object fn = settingFunction;
        if (fn == null) return -1;
        try {
            int v = ((aptiv.support.car.AptivCarSettingFunction) fn).getDisplayMode();
            if (aptiv.support.car.AptivCarSettingFunction.isDisplayModeUserValid(v)) return v;
            L.i("aptiv display mode user invalid=" + v);
        } catch (Throwable t) {
            L.i("aptiv display mode user read failed: " + t);
        }
        return -1;
    }

    /** 读取车辆当前日/夜（1 白天 / 2 夜间）。 */
    private int readDisplayModeCurrent() {
        Object fn = settingFunction;
        if (fn == null) return -1;
        try {
            int v = ((aptiv.support.car.AptivCarSettingFunction) fn).getDisplayModeCurrent();
            if (aptiv.support.car.AptivCarSettingFunction.isDisplayModeCurrentValid(v)) return v;
            L.i("aptiv display mode current invalid=" + v);
        } catch (Throwable t) {
            L.i("aptiv display mode current read failed: " + t);
        }
        return -1;
    }

    /**
     * 读取开关类属性：expectBoolean=true 时优先按 boolean 读（如 NIGHT_MODE），
     * 失败再退回 int。返回 0/1，不可用返回 -1。
     */
    private int readOnOffProperty(int id, boolean expectBoolean) {
        if (propertyManager == null) return -1;
        Boolean support = propSupport.get(id);
        if (Boolean.FALSE.equals(support)) return -1;
        if (expectBoolean) {
            try {
                Object v = propertyManager.getClass()
                        .getMethod("getBooleanProperty", int.class, int.class)
                        .invoke(propertyManager, id, 0);
                if (v instanceof Boolean) {
                    propSupport.put(id, true);
                    return ((Boolean) v) ? 1 : 0;
                }
            } catch (Throwable ignored) {}
        }
        int raw = readSupportedInt(id);
        if (raw == Integer.MIN_VALUE) return -1;
        return raw == 0 ? 0 : 1;
    }

    /** 读取一个 VHAL int 属性；探测/降级逻辑与 {@link #readSupportedFloat(int)} 一致。 */
    private int readSupportedInt(int id) {        if (propertyManager == null) return Integer.MIN_VALUE;
        Boolean support = propSupport.get(id);
        if (Boolean.FALSE.equals(support)) return Integer.MIN_VALUE;
        if (support == null) {
            try {
                Object cfg = propertyManager.getClass()
                        .getMethod("getCarPropertyConfig", int.class)
                        .invoke(propertyManager, id);
                if (cfg == null) {
                    propSupport.put(id, false);
                    L.i("aptiv prop 0x" + Integer.toHexString(id) + " unsupported");
                    return Integer.MIN_VALUE;
                }
                propSupport.put(id, true);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " supported" + configRange(cfg));
            } catch (NoSuchMethodException ignored) {
                // 运行时无 config API：直接尝试读取
            } catch (Throwable t) {
                // config 查询失败（属性不在 config list/权限/未连接）：一次降级，不再每 2s 重试
                propSupport.put(id, false);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " config unavailable: " + t);
                return Integer.MIN_VALUE;
            }
        }
        int v = readIntProperty(propertyManager, id);
        if (v == Integer.MIN_VALUE) {
            if (support == null) {
                propSupport.put(id, false);
                L.i("aptiv prop 0x" + Integer.toHexString(id) + " read failed, disabled");
            }
            return Integer.MIN_VALUE;
        }
        if (support == null) propSupport.put(id, true);
        return v;
    }

    private static int readIntProperty(Object pm, int propertyId) {
        if (pm == null) return Integer.MIN_VALUE;
        try {
            Object v = pm.getClass().getMethod("getIntProperty", int.class, int.class)
                    .invoke(pm, propertyId, 0);
            return v == null ? Integer.MIN_VALUE : ((Number) v).intValue();
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
    }

    /** 实车首次连接；模拟器 LinkageError 后不再重试 */
    private synchronized boolean ensureReady() {
        if (available) return true;
        if (linkageFailed || ctx == null) return false;
        try {
            aptiv.support.car.AndroidCarClient.setContext(ctx);
            aptiv.support.car.AndroidCarClient and = aptiv.support.car.AndroidCarClient.getInstance();
            aptiv.support.car.AptivCarClient.setContext(ctx);
            aptiv.support.car.AptivCarClient apt = aptiv.support.car.AptivCarClient.getInstance();
            // 两个客户端均为异步绑定（库内首次连接延迟约 2s）。若在连接前构造 function，
            // 构造器会把 null 的 property/config manager 固化，之后所有轮询恒为 -128。
            // 因此先等 manager 就绪，未就绪返回 false 由 pollOnce 按 RETRY_MS 重试。
            // 用反射取 manager：本工程 android.car.jar 为裁剪桩，无 CarPropertyManager 类型
            Object carPm = manager(and, "getCarPropertyManager");
            if (carPm == null
                    || manager(apt, "getAptivConfigurationManager") == null) {
                if (!waitLogged) {
                    waitLogged = true;
                    L.i("Aptiv car service connecting, defer function init");
                }
                return false;
            }
            if (waitLogged) {
                waitLogged = false;
                L.i("Aptiv car service connected, init function");
            }
            propertyManager = carPm;
            subscribeRpm();
            aptiv.support.car.AptivCarSettingFunction fn =
                    new aptiv.support.car.AptivCarSettingFunction(and, apt);
            fn.initFunction(Looper.getMainLooper());
            fn.registerFunctionValueCallback(
                    new aptiv.support.car.AptivCarHvacSettingBase.FunctionValueCallback() {
                        @Override public void onChangeEvent(int id, int value) {
                            if (eq(lastValue.get(id), value)) return;
                            lastValue.put(id, value);
                            final int fid = id, fv = value, fs = currentState(id);
                            main.post(() -> dispatch(fid, fv, fs));
                        }
                    });
            fn.registerFunctionStateCallback(
                    new aptiv.support.car.AptivCarHvacSettingBase.FunctionStateCallback() {
                        @Override public void onChangeEvent(int id, int statePacked) {
                            if (eq(lastState.get(id), statePacked)) return;
                            lastState.put(id, statePacked);
                            final int fid = id, fv = currentValue(id), fs = statePacked;
                            main.post(() -> dispatch(fid, fv, fs));
                        }
                    });
            int[] snapshot;
            synchronized (ids) { snapshot = toArray(ids); }
            for (int id : snapshot) {
                try { fn.registerFunction(id); } catch (Throwable ignored) {}
            }
            settingFunction = fn;
            if (variable == null) {
                try {
                    // 库存 VehicleV3ActorSpeed 用 AptivCarVariable 读档位/总里程
                    variable = new aptiv.support.car.AptivCarVariable(and);
                    L.i("AptivCarVariable ready");
                } catch (Throwable t) {
                    L.w("AptivCarVariable init failed: " + t);
                }
            }
            if (carAudio == null) {
                androidCarClient = and;
                aptivCarClient = apt;
                buildCarAudio();
            }
            available = true;
            L.i("AptivCarSettingFunction ready, functions=" + snapshot.length);
            final AvailabilityListener al = availabilityListener;
            if (al != null) main.post(al::onAvailable);
            return true;
        } catch (LinkageError e) {
            linkageFailed = true;
            available = false;
            L.w("aptiv.core absent — offroad/tire function path disabled: " + e);
            return false;
        } catch (Throwable t) {
            available = false;
            L.w("AptivCarSettingFunction not ready: " + t);
            return false;
        }
    }
}
