package com.janeluo.launcher.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * PRODUCT-30：导航卡引导胶囊宽度分配策略。
 * 4×3/12×3 地图窗格宽 596，胶囊左右各留 14 → 行宽 568；行 padding 11+18=29；
 * 图标 48；margin 10+22+14=46 → 文本预算 445（1920×720 设计 px，density 160 实测值）。
 */
public class NaviGuideLayoutTest {
    private static final int CONTENT = 568 - 29; // 539
    private static final int ICON = 48;
    private static final int MARGINS = 10 + 22 + 14; // 46

    @Test public void distanceIsNeverTruncatedWhenEtaIsLong() {
        // 高密度（density 240）下实测字宽量级：400m≈114、1.2km≈136、明天 08:15≈170、路名≈220、车速≈140
        NaviGuideLayout.Widths w = NaviGuideLayout.allocate(CONTENT, ICON, MARGINS,
                114, 220, 170, 140);
        assertEquals(114, w.dist);
        assertTrue("距离组宽度必须容纳完整转向距离", w.gtext >= w.dist);
        // ETA 能完整放下时不压缩，路名吃剩余空间
        assertEquals(170, w.eta);
        assertEquals(140, w.speed);
        assertTrue(ICON + MARGINS + w.gtext + w.eta + w.speed <= CONTENT);
    }

    @Test public void longEtaIsCompressedBeforeDistance() {
        // ETA 文本超出剩余空间：压缩 ETA，距离仍保留完整自然宽度
        NaviGuideLayout.Widths w = NaviGuideLayout.allocate(CONTENT, ICON, MARGINS,
                114, 220, 260, 140);
        assertEquals(114, w.dist);
        assertTrue(w.gtext >= 114);
        assertTrue(w.eta < 260);
        assertTrue(w.eta > 0);
        assertTrue(ICON + MARGINS + w.gtext + w.eta + w.speed <= CONTENT);
    }

    @Test public void roadNameYieldsSpaceBeforeEtaAndDistance() {
        // 空间紧张时先让路名归零，再压 ETA；距离宽度不变
        NaviGuideLayout.Widths w = NaviGuideLayout.allocate(CONTENT, ICON, MARGINS,
                114, 220, 220, 140);
        assertEquals(114, w.dist);
        assertEquals(114, w.gtext); // 路名被省略掉，不占额外宽度
        assertTrue(w.eta < 220);
        assertTrue(ICON + MARGINS + w.gtext + w.eta + w.speed <= CONTENT);
    }

    @Test public void targetMatrixKeepsDistanceAndEtaFullAtDesignWidth() {
        int[] dists = {76, 95, 62};          // 400m / 1.2km / 50m
        String[] distNames = {"400m", "1.2km", "50m"};
        int[] etas = {62, 110};              // 10:32 / 明天 08:15
        String[] etaNames = {"10:32", "明天 08:15"};
        int road = 120;                      // 朝阳南大街
        int speed = 92;                      // 120 km/h
        for (int i = 0; i < dists.length; i++) {
            for (int j = 0; j < etas.length; j++) {
                NaviGuideLayout.Widths w = NaviGuideLayout.allocate(CONTENT, ICON, MARGINS,
                        dists[i], road, etas[j], speed);
                String label = distNames[i] + " / " + etaNames[j];
                assertEquals(label + ": 距离须完整", dists[i], w.dist);
                assertTrue(label + ": 距离组宽度 ≥ 距离自然宽度", w.gtext >= dists[i]);
                assertEquals(label + ": ETA 应完整", etas[j], w.eta);
                assertEquals(label + ": 车速应完整", speed, w.speed);
                assertTrue(label + ": 不超行宽",
                        ICON + MARGINS + w.gtext + w.eta + w.speed <= CONTENT);
            }
        }
    }

    @Test public void hiddenSpeedChipFreesSpace() {
        int without = NaviGuideLayout.allocate(CONTENT, ICON, 10 + 22, 95, 220, 110, 0).gtext;
        int with = NaviGuideLayout.allocate(CONTENT, ICON, MARGINS, 95, 220, 110, 92).gtext;
        assertTrue("车速隐藏后路名可用空间不会更少", without >= with);
    }

    @Test public void distanceStillReservedWhenBudgetIsZero() {
        NaviGuideLayout.Widths w = NaviGuideLayout.allocate(0, ICON, MARGINS, 95, 220, 110, 92);
        assertEquals(95, w.dist);
        assertEquals(95, w.gtext);
        assertEquals(0, w.eta);
        assertEquals(0, w.speed);
    }

    @Test public void extraSpaceNeverWidensRoadBeyondItsNaturalWidth() {
        NaviGuideLayout.Widths w = NaviGuideLayout.allocate(2000, ICON, MARGINS, 76, 120, 90, 80);
        assertEquals(120, w.gtext);
        assertEquals(90, w.eta);
        assertEquals(80, w.speed);
    }
}
