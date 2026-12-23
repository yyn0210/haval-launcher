package com.janeluo.launcher.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 悬浮球/驾驶锁车速换算的回归基线（2026-12-08 按灵控球 2.1.046800 实车对齐）。
 *
 * <p>VHAL {@code 0x11600207} 原始信号单位是 <b>1/64 m/s</b>：
 * {@code kmh = raw * 0.05625}，再 {@code round(kmh * 1.02929 + 1.3)}，上限 240。
 * 该常数来自 {@code aptiv.support.car.AptivCarVariable#getVehicleSpeed()}（对 raw 乘 0.05625），
 * 与灵控球 {@code VehicleV3ActorSpeed} 的反编译结果一致。
 *
 * <p>adapter 的 {@code car.basic.vehicle_speed} 仍按 0.1km/h 定点换算。
 */
public class SpeedUnitTest {

    @Test public void vhalMatchesLingkongqiuSpeedWithQnx() {
        assertEquals("静止", 0, SpeedUnit.vhalKmh(0f));
        assertEquals("raw<=0 视为无效", 0, SpeedUnit.vhalKmh(-12f));
        // 0.9 raw 只有 0.05 km/h，标定后进到 1，与灵控球一致（旧"低于 1 视为无效"的分支已去掉）
        assertEquals("raw 0.9 标定后进 1", 1, SpeedUnit.vhalKmh(0.9f));
        // 实车 18:09:38 灵控球日志 value=1.06875 -> roundToInt=2，对应 raw=19
        assertEquals("raw 19 = 灵控球 2 km/h", 2, SpeedUnit.vhalKmh(19f));
        assertEquals("raw 20 同档", 2, SpeedUnit.vhalKmh(20f));
        // 实车 17:50 观测 raw=941，灵控球口径约 52.9 km/h -> 56
        assertEquals("raw 941 = 约 56 km/h", 56, SpeedUnit.vhalKmh(941f));
        assertEquals("raw 30 ≈ 3 km/h", 3, SpeedUnit.vhalKmh(30f));
        assertEquals("raw 60 ≈ 5 km/h", 5, SpeedUnit.vhalKmh(60f));
        assertEquals("raw 120 ≈ 8 km/h", 8, SpeedUnit.vhalKmh(120f));
        assertEquals("未到上限不截断", 59, SpeedUnit.vhalKmh(1000f));
        assertEquals("超上限夹到 240", SpeedUnit.MAX_KMH, SpeedUnit.vhalKmh(5000f));
    }

    @Test public void vhalDoesNotTreatRawAsKmh() {
        // 旧实现把 raw 当 km/h（533 -> 240、30 -> 32）；新口径 533 只相当于 ~30 km/h。
        assertEquals(32, SpeedUnit.vhalKmh(533f));
        assertEquals(3, SpeedUnit.vhalKmh(30f));
    }

    @Test public void adapterStillUsesFixedPoint() {
        assertEquals(31, SpeedUnit.adapterKmh("305"));
        assertEquals(30, SpeedUnit.adapterKmh("300"));
        assertEquals(0, SpeedUnit.adapterKmh("0"));
        assertEquals(0, SpeedUnit.adapterKmh(null));
        assertEquals(0, SpeedUnit.adapterKmh("abc"));
        assertEquals(SpeedUnit.MAX_KMH, SpeedUnit.adapterKmh("9999"));
    }
}
