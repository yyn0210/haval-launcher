package com.janeluo.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 导航状态字段清理与失鲜降级回归（PRODUCT-23）。
 *
 * <p>审查关注点：退出导航不得残留上一段路线的距离/路名/ETA，但也<b>不能</b>连带清掉
 * 家/公司地址与海拔（来自 NAV-04/事件 76，退出导航后仍要可用）；失鲜只影响可见性，
 * 数据必须原样保留，下一包 TBT 到达即恢复。
 */
public class NaviStateGuidanceTest {

    private static NaviState navigating() {
        NaviState n = new NaviState();
        n.navigating = true;
        n.turnType = 2;
        n.nextRouteName = "朝阳南大街";
        n.residueDistance = "300m";
        n.remainDistance = "12.4km";
        n.arriveTime = "18:05";
        n.altitude = "17m";
        n.homeAddress = "河北省保定市竞秀区朝阳南大街 666 号";
        n.companyAddress = "河北省保定市莲池区七一东路 1999 号";
        n.hasHome = true;
        n.hasCompany = true;
        return n;
    }

    @Test public void clearGuidanceClearsOnlyGuidanceFields() {
        NaviState n = navigating();
        n.markGuidanceStale();   // 先置失鲜：否则下面的 guidanceStale 断言是空转
        assertTrue(n.guidanceStale);

        n.clearGuidance();

        assertFalse("退出后 navigating 必须为假", n.navigating);
        assertFalse("退出必须清掉失鲜标志", n.guidanceStale);
        assertFalse("退出后不展示", n.showGuidance());
        assertNull(n.turnBitmap);
        assertEquals(0, n.turnType);
        assertEquals("", n.nextRouteName);
        assertEquals("", n.residueDistance);
        assertEquals("", n.remainDistance);
        assertEquals("", n.arriveTime);

        // 不该清的：家/公司地址、海拔来自独立事件，退出导航后仍要继续可用
        assertEquals("17m", n.altitude);
        assertEquals("河北省保定市竞秀区朝阳南大街 666 号", n.homeAddress);
        assertEquals("河北省保定市莲池区七一东路 1999 号", n.companyAddress);
        assertTrue(n.hasHome);
        assertTrue(n.hasCompany);
    }

    @Test public void beginNavigationResetsStale() {
        NaviState n = navigating();
        n.markGuidanceStale();
        assertFalse(n.showGuidance());

        // 所有「置真入口」（TBT START / 状态 8/10 / 旧协议 1001 / 演示数据）都必须复位失鲜，
        // 否则状态机会停在 navigating=true 但永不展示的死角。
        n.beginNavigation();
        assertTrue("置真入口必须复位失鲜", n.navigating);
        assertFalse(n.guidanceStale);
        assertTrue(n.showGuidance());
        assertEquals("300m", n.residueDistance);
    }

    @Test public void resetClearsAddressesToo() {
        NaviState n = navigating();
        n.reset();

        assertEquals("", n.altitude);
        assertEquals("", n.homeAddress);
        assertEquals("", n.companyAddress);
        assertFalse(n.hasHome);
        assertFalse(n.hasCompany);
        assertEquals("", n.residueDistance);
        assertFalse(n.navigating);
    }

    @Test public void staleOnlyHidesGuidanceAndKeepsData() {
        NaviState n = navigating();
        assertTrue("导航中且新鲜 → 展示", n.showGuidance());

        n.markGuidanceStale();
        assertFalse("失鲜 → UI 不展示", n.showGuidance());
        assertTrue("失鲜不等于退出导航", n.navigating);
        // 数据必须原样保留：恢复时不需要等下一段路线重新计算
        assertEquals("300m", n.residueDistance);
        assertEquals("12.4km", n.remainDistance);
        assertEquals("朝阳南大街", n.nextRouteName);
        assertEquals("18:05", n.arriveTime);
        assertEquals(2, n.turnType);

        n.markGuidanceFresh();
        assertTrue("下一包 TBT 到达即恢复", n.showGuidance());
        assertEquals("300m", n.residueDistance);
    }

    @Test public void staleIsIgnoredWhenNotNavigating() {
        NaviState n = new NaviState();
        n.markGuidanceStale();
        assertFalse("未导航时不存在失鲜态", n.guidanceStale);
        assertFalse(n.showGuidance());
    }
}
