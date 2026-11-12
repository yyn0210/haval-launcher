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
    public boolean frontDefrost;          // 前除霜
    public boolean rearDefrost;           // 后除霜
    public int seatHeatDriver, seatHeatPass;   // 座椅加热 0-3
    public int seatVentDriver, seatVentPass;   // 座椅通风 0-3
    public int cycle;                     // 0=内循环 1=外循环 2=自动 AQS
    /** 读取-回读-确认闭环：最近一次写入的键（300ms loading 期间展示） */
    public volatile String pendingKey;
    public volatile long pendingSinceMs;

    public static final float TEMP_MIN = 17f, TEMP_MAX = 32f, TEMP_STEP = 0.5f;

    public void reset() {
        supported = true; hvacOn = true; acOn = true; driverTemp = 24f; passTemp = 24f; dualSync = false;
        fanSpeed = 3; frontDefrost = false; rearDefrost = false;
        seatHeatDriver = 0; seatHeatPass = 0; seatVentDriver = 0; seatVentPass = 0;
        cycle = 0; pendingKey = null; pendingSinceMs = 0;
    }
}
