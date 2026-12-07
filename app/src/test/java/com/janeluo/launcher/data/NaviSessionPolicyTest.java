package com.janeluo.launcher.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 导航态保鲜判定回归（PRODUCT-23）。
 *
 * <p>锁住两条实车路径：只收到不带路线距离的 TBT 时不得点亮导航态；
 * 导航数据静默超过 {@link NaviSessionPolicy#STALE_MS} 必须判失鲜（高德回桌面后不发 9/12/39）。
 */
public class NaviSessionPolicyTest {

    @Test public void tbtWithoutRouteIsNotGuidance() {
        assertFalse("空闲 TBT（无距离）不点亮导航", NaviSessionPolicy.hasRoute(0, 0));
        assertFalse("负值同样视为无路线", NaviSessionPolicy.hasRoute(-1, -1));
        assertTrue("分段剩余距离有效", NaviSessionPolicy.hasRoute(300, 0));
        assertTrue("全程剩余距离有效", NaviSessionPolicy.hasRoute(0, 12_000));
    }

    @Test public void freshTbtKeepsNavigating() {
        assertFalse("刚收到 TBT", NaviSessionPolicy.isStale(1_000_000L, 1_000_000L));
        assertFalse("静默 1s", NaviSessionPolicy.isStale(1_001_000L, 1_000_000L));
        assertFalse("静默未到阈值", NaviSessionPolicy.isStale(
                1_000_000L + NaviSessionPolicy.STALE_MS - 1, 1_000_000L));
    }

    @Test public void silentNavigationExpires() {
        assertTrue("刚好到达阈值", NaviSessionPolicy.isStale(
                1_000_000L + NaviSessionPolicy.STALE_MS, 1_000_000L));
        assertTrue("长时间静默", NaviSessionPolicy.isStale(
                1_000_000L + NaviSessionPolicy.STALE_MS * 4, 1_000_000L));
        assertTrue("进程内从没收到过 TBT", NaviSessionPolicy.isStale(1_000_000L, 0));
    }

    @Test public void watchdogPollIsFasterThanExpiry() {
        // 检查周期必须明显小于过期时间，否则「退出后胶囊常驻」会额外多挂一个周期
        assertTrue(NaviSessionPolicy.CHECK_INTERVAL_MS < NaviSessionPolicy.STALE_MS);
    }
}
