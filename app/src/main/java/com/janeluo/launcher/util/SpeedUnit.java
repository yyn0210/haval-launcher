package com.janeluo.launcher.util;

/**
 * 车速量纲换算（2026-12-05 按灵控球 v9 实测算法重写）。
 *
 * <p>本车（gwmv3 / 安波福）灵控球悬浮球的车速取自
 * {@code com.gwm.dynamiclauncher.lib.v3aptiv.actor.VehicleV3ActorSpeed}：
 * {@code value = AptivCarVariable.getVehicleSpeed()}（内部即
 * {@code getFloatProperty(0x11600207, 0) * 0.05625}），再
 * {@code round(value * 1.02929 + 1.3)}、上限 240。
 * 反编译位置：{@code VehicleV3ActorSpeed} 与
 * {@code aptiv/support/car/AptivCarVariable}（getVehicleSpeed 字节码里的 0.05625）。
 *
 * <p>注意：raw 不是 km/h，也不要再除以 10——0x11600207 的量纲是 1/64 m/s。
 *
 * <p>adapter 的 {@code car.basic.vehicle_speed} 是另一条总线，实车为 0.1km/h
 * 定点值（30.5 → "305"）；它只在 Aptiv VHAL 车速不可用时兜底。
 *
 * <p>纯 Java 实现，便于用 javac/java 或 JVM 单测直接验证。
 */
public final class SpeedUnit {
    /** 本车最高车速（km/h），超出按上限显示，避免异常信号打进 UI。 */
    public static final int MAX_KMH = 240;

    /** 灵控球 v9 {@code speedWithQnx} 的换算系数与零点补偿（按 2.1.046800 反编译对齐为 1.02929）。 */
    public static final float QNX_SCALE = 1.02929f;
    public static final float QNX_OFFSET = 1.3f;

    /**
     * 0x11600207 原始信号单位：1/64 m/s。
     * 1/64 m/s = 0.015625 m/s = 0.05625 km/h。
     * 与灵控球 {@code AptivCarVariable.getVehicleSpeed()} 的换算常数完全一致。
     */
    public static final float RAW_UNIT_KMH = 0.05625f;

    /** adapter 车速（0.1km/h 定点字符串）→ km/h。 */
    public static int adapterKmh(String value) {
        if (value == null) return 0;
        try {
            return clamp(Math.round(Float.parseFloat(value.trim()) / 10f));
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * VHAL 车速（0x11600207 原始 float）→ km/h，对齐灵控球 2.1.046800：
     * raw 是 1/64 m/s，先 ×0.05625 换成 km/h，再 {@code round(kmh * 1.02929 + 1.3)}。
     * 原始值 ≤0 视为 0（静止/无效）。
     *
     * @param raw VHAL {@code PERF_VEHICLE_SPEED} 原始 float（1/64 m/s 量纲）
     */
    public static int vhalKmh(float raw) {
        if (!(raw > 0f)) return 0;
        float kmh = raw * RAW_UNIT_KMH;
        return clamp(Math.round(kmh * QNX_SCALE + QNX_OFFSET));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(MAX_KMH, v));
    }

    private SpeedUnit() {}
}
