package com.janeluo.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 导航广播准入与失鲜判定回归（PRODUCT-23）。
 *
 * <p>锁住三件事：
 * <ul>
 *   <li>空闲 TBT（无路线距离）不点亮 / 不续期 / 不覆盖读数；</li>
 *   <li>带路线距离的 TBT 能点亮（START）与续期（UPDATE）；</li>
 *   <li>静默只产生「失鲜」标志，语义是降级可见性，不表示导航结束。</li>
 * </ul>
 */
public class NaviSessionPolicyTest {

    @Test public void idleTbtIsIgnored() {
        // 高德在运行但没导航时会推只有路名/图标的空闲包：一律不接
        assertEquals("空闲态收空闲包：不点亮",
                NaviSessionPolicy.TbtAction.IGNORE, NaviSessionPolicy.decideTbt(false, 0, 0));
        // 已在导航时收到 0/0 包（典型：到达终点前的最后一包）也不能把读数覆盖成空
        assertEquals("导航中收空闲包：不续期、不覆盖",
                NaviSessionPolicy.TbtAction.IGNORE, NaviSessionPolicy.decideTbt(true, 0, 0));
        assertEquals("负值同样视为无路线",
                NaviSessionPolicy.TbtAction.IGNORE, NaviSessionPolicy.decideTbt(false, -1, -1));
    }

    @Test public void routeTbtStartsAndUpdates() {
        assertEquals("空闲态收到带路线距离的包：点亮",
                NaviSessionPolicy.TbtAction.START, NaviSessionPolicy.decideTbt(false, 300, 0));
        assertEquals("只用全程剩余也算路线数据",
                NaviSessionPolicy.TbtAction.START, NaviSessionPolicy.decideTbt(false, 0, 12_000));
        assertEquals("导航中收到带路线距离的包：续期",
                NaviSessionPolicy.TbtAction.UPDATE, NaviSessionPolicy.decideTbt(true, 300, 0));
        assertEquals("导航中全程剩余变化：续期",
                NaviSessionPolicy.TbtAction.UPDATE, NaviSessionPolicy.decideTbt(true, 0, 12_000));
    }

    @Test public void hasRouteUsesEitherDistance() {
        assertFalse(NaviSessionPolicy.hasRoute(0, 0));
        assertTrue(NaviSessionPolicy.hasRoute(300, 0));
        assertTrue(NaviSessionPolicy.hasRoute(0, 12_000));
    }

    @Test public void silenceIsStaleNotExit() {
        long t0 = 1_000_000L;
        assertFalse("刚收到引导数据", NaviSessionPolicy.isStale(t0, t0));
        assertFalse("静默差一毫秒", NaviSessionPolicy.isStale(
                t0 + NaviSessionPolicy.STALE_MS - 1, t0));
        assertTrue("静默到达阈值 → 失鲜（只降级可见性）", NaviSessionPolicy.isStale(
                t0 + NaviSessionPolicy.STALE_MS, t0));
        assertTrue("进程内从没收到过 TBT", NaviSessionPolicy.isStale(t0, 0));
    }
}
