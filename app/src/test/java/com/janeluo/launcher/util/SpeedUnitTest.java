package com.janeluo.launcher.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 悬浮球/驾驶锁车速换算的回归基线（2026-12-05）。
 *
 * <p>VHAL 期望值对齐灵控球 v9：{@code speedWithQnx(raw) = raw<1 ? 0 : round(raw*1.03+1.3)}，
 * 不再按 0.1km/h 猜量纲。adapter 的 {@code car.basic.vehicle_speed} 仍按 0.1km/h 定点换算。
 */
public class SpeedUnitTest {

    @Test public void vhalMatchesLingkongqiuSpeedWithQnx() {
        assertEquals("静止", 0, SpeedUnit.vhalKmh(0f));
        assertEquals("低于 1 视为无效", 0, SpeedUnit.vhalKmh(0.9f));
        assertEquals("1 km/h 标定后进位", 2, SpeedUnit.vhalKmh(1f));
        assertEquals("表显 30", 32, SpeedUnit.vhalKmh(30f));
        assertEquals("30.5 km/h", 33, SpeedUnit.vhalKmh(30.5f));
        assertEquals("60 km/h", 63, SpeedUnit.vhalKmh(60f));
        assertEquals("120 km/h", 125, SpeedUnit.vhalKmh(120f));
        assertEquals("负值归零", 0, SpeedUnit.vhalKmh(-12f));
        assertEquals("异常大值夹到 240", SpeedUnit.MAX_KMH, SpeedUnit.vhalKmh(1000f));
    }

    @Test public void vhalDoesNotDivideByTen() {
        // 旧实现把 533 当成 0.1km/h 显示 53；灵控球算法下 533 直接超上限。
        assertEquals(SpeedUnit.MAX_KMH, SpeedUnit.vhalKmh(533f));
        // 30km/h 的原始值不应被缩小 10 倍（旧实现会得到 3）。
        assertEquals(32, SpeedUnit.vhalKmh(30f));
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
