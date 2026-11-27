package com.janeluo.launcher.util;

/**
 * 车速量纲换算（2026-11-28，实车 30 多显示 300 多）。
 *
 * 两条真实通路单位不同：
 * - adapter 的 {@code car.basic.vehicle_speed} 是 0.1km/h 定点值（30.5 → "305"）；
 * - VHAL 0x11600207 原值可能是 km/h 或 0.1km/h（按 CarPropertyConfig 判定）。
 * 这里统一换算为 km/h 并夹取到本车上限，避免驾驶锁/悬浮球/卡片拿到 10 倍值。
 * 纯 Java 实现，便于用 javac/java 直接验证。
 */
public final class SpeedUnit {
    /** 本车最高车速（km/h），超出按上限显示，避免异常信号打进 UI。 */
    public static final int MAX_KMH = 240;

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
     * VHAL 原始车速 → km/h。
     *
     * @param raw       原始 float
     * @param unitScale 0.1=原始值为 0.1km/h；其他按 km/h 处理
     */
    public static int vhalKmh(float raw, float unitScale) {
        if (raw <= 0f) return 0;
        int kmh = unitScale < 1f
                ? Math.round(raw * unitScale)
                : Math.round(raw * 1.02929f + 1.3f);
        return clamp(kmh);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(MAX_KMH, v));
    }

    private SpeedUnit() {}
}
