package com.janeluo.launcher.data.adapter;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.util.L;

/**
 * AptivCarHvacFunction 功能通道（与车机原桌面 VehicleV3ActorHVAC 同源）。
 *
 * 反编译依据（原桌面 com.gwm.dynamiclauncher.lib.v3aptiv）：
 *  - 开关类（A/C、AQS、前/后除霜）是**按钮**语义：press(1) + release(0)，读值 0/1。
 *    直接写 VHAL 布尔属性只会响应置 1，无法关闭（实车「除霜能开不能关」即此因）。
 *  - 温度：功能 16/17 读回 temp*10（160..320）；精确设定走 VR 通道 80/81，值同为 temp*10。
 *    VR 通道内部按 (值-160)/5+1 换算档位，是原桌面唯一使用的精确设定路径。
 *  - 风量：功能 18 读回 0..7（1..7 为档位）；精确设定走 VR 通道 82，值 1..7。
 *  - 循环：**read** 功能 4 原始值 0=外循环 / 1、2=内循环（库存桌面 getHVACLoopMode +
 *    updateHvacCycleModeEnable 的语义；AQS 是独立按钮功能 8）。**write** 不能用 setHvacFunctionValue(4, v)：
 *    反编译确认 SDK 的 switch 只覆盖 16/17/18/19/20/38/39/40/66-69/71-75/80-85，
 *    功能 4 落到 default 分支打 "value not valid" 后直接丢弃（实车循环无效的根因）。
 *    灵控球实证 VehicleV3Actor.setHVACLoopMode 固定发 action(4,1) + action(4,0)：
 *    功能 4 是瞬时按钮，每次按一下翻转内/外；入参 mode 不写车。本类因此按当前读值
 *    决定是否 pulse（见 setLoopMode）。VR 68 值型写入只作为按钮通道异常的兜底。
 *  - 双区：功能 5（SDK 内部映射到功能 6，HVAC_DUAL_ON）0=单区 / 1=双区。
 *  - 主配置（mHvacMainFonfig）在本 SDK 中固定为 2（双温区），功能 5 有效。
 *
 * 只读函数值可直接 getHvacFunctionValue()（内部即时读属性），无需等待回调。
 * 本类不持有线程；所有方法由 AptivHvacClient 的 worker 线程调用。
 */
final class AptivHvacFunctionChannel {
    // 功能 ID（AptivCarHvacFunction 常量）
    static final int F_HVAC_ONOFF = 7;      // 空调系统总开关（0=关 1=开；灵控球 getHVACOnOff 同源）
    static final int F_AC_ONOFF = 2;        // A/C 压缩机（只影响 A/C 按钮，不决定整组可用性）
    static final int F_AUTO_ONOFF = 3;      // 自动模式 AUTO（按钮语义，读 0/1）
    static final int F_LOOP_MODE = 4;       // 0=内 1=外 2=自动
    static final int F_ZONE_MODE = 5;       // 0=单区 1=双区
    static final int F_AQS_ONOFF = 8;
    static final int F_FRONT_DEFROST = 10;
    static final int F_REAR_DEFROST = 11;
    static final int F_DRIVER_TEMP = 16;    // temp*10
    static final int F_PASS_TEMP = 17;      // temp*10
    static final int F_FAN_SPEED = 18;      // 0..7
    /**
     * 风向/吹风模式：值型功能。可写域 0..3（吹面/面+脚/吹脚/脚+霜）；
     * 4=除霜、7=自动 只在回读时出现，写入会被 SDK 丢弃（见 setAirMode）。
     */
    static final int F_AIR_DISTRIBUTION = 19;

    // VR 功能区（64..92）：值语义与主功能区不同，循环/温度/风量的可靠写入都在这里
    static final int F_VR_LOOP_MODE = 68;   // 0=内循环 1=外循环（SDK 内部映射 2/1）
    static final int F_VR_DRIVER_TEMP = 80;
    static final int F_VR_PASS_TEMP = 81;
    static final int F_VR_FAN_SPEED = 82;

    static final int INVALID = Integer.MIN_VALUE;

    private static final int[] MAIN_FUNCTIONS = {
            F_HVAC_ONOFF, F_AC_ONOFF, F_AUTO_ONOFF, F_LOOP_MODE, F_ZONE_MODE, F_AQS_ONOFF,
            F_FRONT_DEFROST, F_REAR_DEFROST, F_DRIVER_TEMP, F_PASS_TEMP, F_FAN_SPEED,
            F_AIR_DISTRIBUTION,
    };
    private static final int[] VR_FUNCTIONS = {
            F_VR_LOOP_MODE, F_VR_DRIVER_TEMP, F_VR_PASS_TEMP, F_VR_FAN_SPEED,
    };

    private Object main;   // 隔离 aptiv 类型引用，避免类加载期链接失败
    private Object vr;
    private volatile boolean ready;
    private volatile boolean linkageFailed;
    private long lastInitTryMs;
    private int initFailures;

    boolean ready() { return ready; }
    boolean linkageFailed() { return linkageFailed; }
    boolean vrReady() { return vr != null; }

    /** worker 线程调用；manager 未就绪/初始化失败返回 false，稍后可重试 */
    boolean init(Context ctx) {
        if (ready || linkageFailed || ctx == null) return ready;
        long now = SystemClock.elapsedRealtime();
        // 连续失败后降低重试频率，避免反复构造 SDK 回调
        long backoff = initFailures >= 3 ? 10000 : 2000;
        if (now - lastInitTryMs < backoff) return false;
        lastInitTryMs = now;
        try {
            aptiv.support.car.AndroidCarClient.setContext(ctx);
            aptiv.support.car.AptivCarClient.setContext(ctx);
            aptiv.support.car.AndroidCarClient and = aptiv.support.car.AndroidCarClient.getInstance();
            aptiv.support.car.AptivCarClient apt = aptiv.support.car.AptivCarClient.getInstance();
            // 两个客户端异步绑定；manager 未就绪时构造会把 null 固化（与 AptivFunctionClient 同构）
            if (manager(and, "getCarPropertyManager") == null
                    || manager(and, "getCarHvacManager") == null
                    || manager(apt, "getAptivConfigurationManager") == null) {
                return false;
            }
            if (main == null) {
                aptiv.support.car.AptivCarHvacFunction m =
                        new aptiv.support.car.AptivCarHvacFunction(and, apt);
                m.initFunction(Looper.getMainLooper());
                for (int id : MAIN_FUNCTIONS) {
                    try { m.registerFunction(id); } catch (Throwable ignored) {}
                }
                main = m;
            }
            if (vr == null) {
                try {
                    aptiv.support.car.AptivCarHvacFunction v =
                            new aptiv.support.car.AptivCarHvacFunction(and, apt);
                    v.initFunctionVR(Looper.getMainLooper());
                    for (int id : VR_FUNCTIONS) {
                        try { v.registerFunction(id); } catch (Throwable ignored) {}
                    }
                    vr = v;
                } catch (Throwable t) {
                    // VR 通道失败不影响主通道：温度/风量退回主功能值写入
                    L.w("AptivCarHvacFunction VR init failed: " + t);
                }
            }
            ready = true;
            initFailures = 0;
            L.i("AptivCarHvacFunction ready (vr=" + (vr != null) + ")");
            return true;
        } catch (LinkageError e) {
            linkageFailed = true;
            ready = false;
            L.w("aptiv.core hvac function absent — function path disabled: " + e);
            return false;
        } catch (Throwable t) {
            initFailures++;
            L.w("AptivCarHvacFunction not ready: " + t);
            return false;
        }
    }

    // ---------------- 读 ----------------

    /** 功能值；失败返回 {@link #INVALID} */
    int get(int id) {
        Object f = main;
        if (f == null) return INVALID;
        try {
            return ((aptiv.support.car.AptivCarHvacFunction) f).getHvacFunctionValue(id);
        } catch (Throwable t) {
            return INVALID;
        }
    }

    // ---------------- 写 ----------------

    /** 直接写功能值（用于循环/双区等「值型」功能） */
    boolean setValue(int id, int value) {
        Object f = main;
        if (f == null) return false;
        try {
            ((aptiv.support.car.AptivCarHvacFunction) f).setHvacFunctionValue(id, value);
            return true;
        } catch (Throwable t) {
            L.w("aptiv fn setValue " + id + " failed: " + t);
            return false;
        }
    }

    /** VR 通道精确值（温度/风量） */
    boolean setValueVr(int id, int value) {
        Object f = vr;
        if (f == null) return false;
        try {
            ((aptiv.support.car.AptivCarHvacFunction) f).setHvacFunctionValue(id, value);
            return true;
        } catch (Throwable t) {
            L.w("aptiv fn vr setValue " + id + " failed: " + t);
            return false;
        }
    }

    /** 按钮语义：press + release（release 由 SDK 负责延时/去抖） */
    boolean click(int id) {
        Object f = main;
        if (f == null) return false;
        try {
            aptiv.support.car.AptivCarHvacFunction fn =
                    (aptiv.support.car.AptivCarHvacFunction) f;
            fn.setHvacFunctionAction(id, AptivCarHvacFunctionAction.PRESSED);
            fn.setHvacFunctionAction(id, AptivCarHvacFunctionAction.RELEASED);
            L.i("aptiv fn click " + id);
            return true;
        } catch (Throwable t) {
            L.w("aptiv fn click " + id + " failed: " + t);
            return false;
        }
    }

    /**
     * 空调系统是否处于开启状态（功能 7）。不可读返回 -1，调用方不得据此改车。
     */
    int hvacPower() {
        int v = get(F_HVAC_ONOFF);
        return (v == 0 || v == 1) ? v : -1;
    }

    /**
     * 与灵控球空调组件一致：空调系统关闭时，用户操作温度/风量等控件先按一次总开关
     * 把它打开（原车 HvacFanSpeedV3EStateModel 在 mTempHvacPowerState=false 时走
     * openHvacV3 → setHVACPressed）。读不到当前值时保持原状，不擅自上电。
     */
    boolean ensureHvacOn() {
        int cur = hvacPower();
        if (cur == 1) return true;
        if (cur != 0) return false;
        if (!click(F_HVAC_ONOFF)) return false;
        L.i("aptiv fn hvac power on (press/release " + F_HVAC_ONOFF + ")");
        sleepQuiet(300); // SDK release 延时 240ms，等 ECU 落定再写目标功能
        return true;
    }

    /**
     * 内外循环（true=内循环 / false=外循环）。
     *
     * 灵控球实证（VehicleV3Actor.setHVACLoopMode）：功能 4 是**瞬时按钮**，
     * 每次固定发 PRESSED(1) + RELEASED(0)，由 SDK 延时 240ms 完成一次“按下-松开”，
     * ECU 看到一次按键就翻转内/外循环；入参 mode 只打日志、不写车。
     *
     * 因此这里先读功能 4 当前原始值（0=外、1=内），只有目标不同才发一次 pulse。
     * 这样既能保证三段 UI 的“内/外”落到正确状态，也避免灵控球“再点当前段会翻反”的问题。
     * VR 68 的 setHvacFunctionValue 只做兜底（个别固件不认按钮通道时），不是主路径。
     */
    boolean setLoopMode(boolean recirculation) {
        int current = get(F_LOOP_MODE);
        // 功能 4 原始值：0=外；1/2=内（库存 UI 把 2 也归为内循环）
        if (current >= 0 && current <= 2) {
            boolean isInner = current != 0;
            if (isInner == recirculation) {
                L.i("aptiv fn loop already " + (recirculation ? "inner" : "outer"));
                return true;
            }
        }
        // 与灵控球完全一致：press(1) + release(0)，SDK 内部延时写 0
        if (click(F_LOOP_MODE)) {
            L.i("aptiv fn loop toggle -> " + (recirculation ? "inner" : "outer")
                    + " (press/release " + F_LOOP_MODE + ", was " + current + ")");
            return true;
        }
        // 按钮通道不可用（极少见）：退回 VR 68 值型写入
        boolean ok = setValueVr(F_VR_LOOP_MODE, recirculation ? 0 : 1);
        L.i("aptiv fn loop -> " + (recirculation ? "inner" : "outer")
                + " (vr " + F_VR_LOOP_MODE + " fallback, ok=" + ok + ")");
        return ok;
    }

    /**
     * 把开关类功能拨到目标状态：读当前值，只有不同才点击（按钮是翻转语义）。
     * 当前值不可读时返回 false，由调用方退回原始属性通道。
     */
    boolean toggleTo(int id, boolean on) {
        int cur = get(id);
        if (cur != 0 && cur != 1) return false;
        if ((cur == 1) == on) return true;
        return click(id);
    }

    /** 自动模式回读（功能 3）；不可读返回 -1 */
    int autoMode() {
        int v = get(F_AUTO_ONOFF);
        return (v == 0 || v == 1) ? v : -1;
    }

    /**
     * 自动模式（功能 3）：按一次「按键」。
     *
     * 灵控球实证（VehicleV3Actor.setHVACAutoPressed / setHVACAutoReleased）：两个公开
     * 入口最终都只做两件事 —— HVAC.setHVACAutoPressed → action(3,1)、
     * HVAC.setHVACAutoReleased → action(3,0)，即 **每次都是 press(1)+release(0) 一次点击**，
     * 由 ECU 自己翻转 AUTO；入口名/入参不写车。SDK 内部还会把 release 延时 240–300ms。
     *
     * 因此这里**不能**把「功能 3 读到 0/1」当成写入前置条件：4038 上该功能属性可能读到
     * FUNCTION_VALUE_INVALID(-128)（实车「写入失败」根因就是 toggleTo 读不到值直接拒发）。
     * 读值可用且已经等于目标态时跳过，避免把状态翻反；否则一律点按。
     */
    boolean clickAuto(boolean targetOn) {
        int cur = get(F_AUTO_ONOFF);
        if ((cur == 0 || cur == 1) && ((cur == 1) == targetOn)) {
            L.i("aptiv fn auto already " + (targetOn ? "on" : "off"));
            return true;
        }
        // 功能 3 读不到 0/1 时，用风向回读做正向证据：AUTO 生效时功能 19 报 7=自动，
        // 已经开着就不再点（避免「点自动反而退出自动」）。反向不推断，避免误判。
        if (targetOn && cur != 0 && cur != 1 && airMode() == 7) {
            L.i("aptiv fn auto already on (air distribution reports AUTO)");
            return true;
        }
        boolean ok = click(F_AUTO_ONOFF);
        L.i("aptiv fn auto click -> " + (targetOn ? "on" : "off")
                + " (press/release " + F_AUTO_ONOFF + ", was " + cur + ", ok=" + ok + ")");
        return ok;
    }

    /** 温度（℃），走 VR 80/81，失败退回主通道功能值 */
    boolean setTemp(boolean driver, float temp) {
        int raw = Math.round(Math.max(16f, Math.min(32f, temp)) * 10f);
        if (setValueVr(driver ? F_VR_DRIVER_TEMP : F_VR_PASS_TEMP, raw)) return true;
        return setValue(driver ? F_DRIVER_TEMP : F_PASS_TEMP, raw);
    }

    /** 风量 1..7，优先 VR 82，失败退回主通道 18 */
    boolean setFan(int level) {
        int v = Math.max(1, Math.min(7, level));
        if (setValueVr(F_VR_FAN_SPEED, v)) return true;
        return setValue(F_FAN_SPEED, v);
    }

    /**
     * 风向（功能 19，与库存 VehicleV3ActorHVAC.setHVACAirDistributionMode 同源）。
     *
     * 反编译 AptivCarHvacFunction.setHvacFunctionValue 实证：功能 19 只把 0..3
     * 映射成 vendor 1..4 下发；4（除霜）/7（自动）落 default 分支，只打
     * "value not valid" 日志，不产生任何 CAN 写入。原车 UI（HvacBlowerModeStateModel）
     * 也只有 Face/FaceFoot/Foot/FootWindow 四个选择态。因此这里只允许 0..3，
     * 4/7 仅作为回读态（前除霜/AUTO 激活时标准属性会报）。
     */
    boolean setAirMode(int mode) {
        if (mode < 0 || mode > 3) {
            L.w("aptiv fn air mode " + mode + " rejected (function 19 accepts 0..3 only)");
            return false;
        }
        boolean ok = setValue(F_AIR_DISTRIBUTION, mode);
        L.i("aptiv fn air mode -> " + mode + " (set " + F_AIR_DISTRIBUTION + ", ok=" + ok + ")");
        return ok;
    }

    /** 风向回读；不可读返回 {@link #INVALID} */
    int airMode() {
        int v = get(F_AIR_DISTRIBUTION);
        return ((v >= 0 && v <= 4) || v == 7) ? v : INVALID;
    }

    private static Object manager(Object client, String method) {
        try { return client.getClass().getMethod(method).invoke(client); }
        catch (Throwable ignored) { return null; }
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 常量隔离：避免直接引用 AptivCarHvacFunction.ACTION_*（类加载期链接） */
    private static final class AptivCarHvacFunctionAction {
        static final int RELEASED = 0;
        static final int PRESSED = 1;
    }
}
