package com.janeluo.launcher.data;

/**
 * 空调状态模型（双层共享：Dock 快捷条 + P7 面板）。
 * 键映射 car.hvac.*（CTL-04）+ V3 事件 10053-10066（api-inventory §7.1）。
 */
public class HvacState {
    public boolean supported = true;      // 能力探测（无 HVAC 服务→画廊置灰）
    /**
     * 空调系统总开关（功能 7 / car.hvac.power_mode / V3 事件 10007）。
     * 灵控球 HvacPowerV3EStateModel 用它判断「空调是否开启」；温度/风量/循环的
     * 可用性只看这个值，与 A/C 压缩机开关无关。
     */
    public boolean hvacOn = true;
    public boolean acOn = true;           // A/C 压缩机开关（功能 2，只影响 A/C 按钮本身）
    public float driverTemp = 24f;        // 主驾温度 ℃（0.5 步进 17–32，实车功能值 170–320）
    public float passTemp = 24f;          // 副驾温度
    public boolean dualSync = false;      // 双区同步（SYNC）
    public int fanSpeed = 3;              // 风量 1-7（fan_speed）
    /**
     * 自动模式（AUTO，Aptiv 功能 3，按钮语义：press+release）。
     * 开启后风量/风向由 ECU 自动调节：风向回读通常变成 {@link #AIR_AUTO}。
     */
    public boolean autoMode;
    public boolean frontDefrost;          // 前除霜
    public boolean rearDefrost;           // 后除霜
    public int seatHeatDriver, seatHeatPass;   // 座椅加热 0-3
    public int seatVentDriver, seatVentPass;   // 座椅通风 0-3
    public int cycle;                     // 0=内循环 1=外循环 2=自动 AQS
    /**
     * 风向（吹风模式，Aptiv 功能 19）：见 AIR_* 常量。
     * 语音/原车面板改动会通过 2s 轮询回读，面板据此点亮对应分段。
     */
    public int airMode = AIR_FACE;
    /** 读取-回读-确认闭环：最近一次写入的键（300ms loading 期间展示） */
    public volatile String pendingKey;
    public volatile long pendingSinceMs;

    public static final float TEMP_MIN = 17f, TEMP_MAX = 32f, TEMP_STEP = 0.5f;

    /**
     * 风向取值（AptivCarHvacFunction.AIR_DISTRIBUTION_MODE_*）。
     *
     * 只有 0..3 可写：功能 19 的 setter 在 SDK 里只把 0..3 映射到 vendor 1..4 下发，
     * 4（除霜）/7（自动）走 default 分支打 "value not valid" 后丢弃，不会写车
     * （反编译 AptivCarHvacFunction.setHvacFunctionValue 实证）。4/7 仅作为回读态：
     * 前除霜开启 / AUTO 模式下标准属性会报 4/7，UI 只用于副标题显示。
     * 除霜请走功能 10（K_FRONT_DEFROST），自动请走功能 3。
     */
    public static final int AIR_FACE = 0, AIR_FACE_FOOT = 1, AIR_FOOT = 2,
            AIR_FOOT_DEFROST = 3, AIR_DEFROST = 4, AIR_AUTO = 7;

    /** 功能 19 是否可写：只有 0..3（吹面/面+脚/吹脚/脚+霜）。 */
    public static boolean isAirModeWritable(int mode) {
        return mode >= AIR_FACE && mode <= AIR_FOOT_DEFROST;
    }

    /** 风向中文短标签（面板分段控件 / 副标题共用）。 */
    public static String airModeLabel(int mode) {
        switch (mode) {
            case AIR_FACE: return "吹面";
            case AIR_FACE_FOOT: return "面+脚";
            case AIR_FOOT: return "吹脚";
            case AIR_FOOT_DEFROST: return "脚+霜";
            case AIR_DEFROST: return "除霜";
            case AIR_AUTO: return "自动";
            default: return "风向 --";
        }
    }

    public void reset() {
        supported = true; hvacOn = true; acOn = true; driverTemp = 24f; passTemp = 24f; dualSync = false;
        fanSpeed = 3; autoMode = false; frontDefrost = false; rearDefrost = false;
        seatHeatDriver = 0; seatHeatPass = 0; seatVentDriver = 0; seatVentPass = 0;
        cycle = 0; airMode = AIR_FACE; pendingKey = null; pendingSinceMs = 0;
    }
}
