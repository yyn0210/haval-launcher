package com.janeluo.launcher.util;

/**
 * 车速量纲换算（2026-12-05 按灵控球 v9 实测算法重写）。
 *
 * <p>灵控球悬浮球的车速取自 {@code VehicleActor.getSpeed()}：
 * {@code speedWithQnx(getFloatProperty(0x11600207, 0))}，即
 * {@code raw < 1 ? 0 : round(raw * 1.03 + 1.3)}，不除以 10、也不按
 * CarPropertyConfig.max 猜量纲。反编译位置：
 * {@code com/gwm/dynamiclauncher/model/vehicle/VehicleActor.smali}
 * （getSpeed / cmdSpeedChange）与
 * {@code com/gwm/dynamiclauncher/utils/VehicleConverUtilExtKt.smali}（speedWithQnx）。
 *
 * <p>adapter 的 {@code car.basic.vehicle_speed} 是另一条总线，实车为 0.1km/h
 * 定点值（30.5 → "305"）；它只在 Aptiv VHAL 车速不可用时兜底。
 *
 * <p>纯 Java 实现，便于用 javac/java 或 JVM 单测直接验证。
 */
public final class SpeedUnit {
    /** 本车最高车速（km/h），超出按上限显示，避免异常信号打进 UI。 */
    public static final int MAX_KMH = 240;

    /** 灵控球 v9 {@code speedWithQnx} 的换算系数与零点补偿。 */
    public static final float QNX_SCALE = 1.03f;
    public static final float QNX_OFFSET = 1.3f;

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
     * VHAL 车速（0x11600207 原始 float）→ km/h，逐位对齐灵控球 v9：
     * 原始值小于 1 视为 0（静止/无效），否则 {@code round(raw * 1.03 + 1.3)}。
     *
     * @param raw VHAL {@code PERF_VEHICLE_SPEED} 原始 float（km/h 量纲）
     */
    public static int vhalKmh(float raw) {
        if (raw < 1f) return 0;
        return clamp(Math.round(raw * QNX_SCALE + QNX_OFFSET));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(MAX_KMH, v));
    }

    private SpeedUnit() {}
}
