package com.janeluo.launcher.data;

/**
 * 导航会话保鲜判定（2026-12-08，PRODUCT-23）。纯 Java，JVM 单测可直接覆盖。
 *
 * <p>高德车机版（{@code AUTONAVI_STANDARD_BROADCAST_SEND}）只有两种信号：
 * <ul>
 *   <li>{@code KEY_TYPE=10019} 的显式状态事件（8/10 开始导航，9/12/39 退出/到达）；</li>
 *   <li>{@code KEY_TYPE=10001} 的 TBT 数据包，导航中约 1Hz 推送。</li>
 * </ul>
 *
 * <p>实车两条路径都会踩坑：
 * <ul>
 *   <li><b>没有导航也点胶囊</b>：高德在前台/后台运行（但没在导航）时仍可能推来个别 TBT 包，
 *       旧实现收到 TBT 就置 {@code navigating=true}，于是「没导航也在左上角显示胶囊」；</li>
 *   <li><b>退出后信息常驻</b>：用户从高德按 HOME/回桌面时高德继续在后台导航（这是它的设计），
 *       也就不会发状态 9/12/39；一旦真的结束导航，事件常丢，{@code navigating} 永远为真。</li>
 * </ul>
 *
 * <p>因此导航态必须同时满足「带路线距离」与「数据新鲜」：没有路线距离的 TBT 不点亮导航态、
 * 也不续期；导航中超过 {@link #STALE_MS} 没有新的 TBT 视为导航已结束。
 */
public final class NaviSessionPolicy {
    /**
     * 导航中 TBT 允许的最长静默（毫秒）。导航中约 1Hz 推送，15s 相当于允许连续丢 15 帧；
     * 再长会让「退出高德后胶囊常驻」的观感重新变差。
     */
    public static final long STALE_MS = 15_000L;

    /** 保鲜看门狗检查周期（毫秒）。 */
    public static final long CHECK_INTERVAL_MS = 2_000L;

    /**
     * TBT 包是否带路线数据。{@code SEG_REMAIN_DIS}/{@code ROUTE_ALL_DIS} 都是米，
     * 都为 0（或负）说明这一包只是路名/图标之类的空闲广播，不是导航引导。
     */
    public static boolean hasRoute(long segRemainMeters, long routeRemainMeters) {
        return segRemainMeters > 0 || routeRemainMeters > 0;
    }

    /**
     * 导航态是否已经失鲜。
     *
     * @param nowUptimeMs      当前 {@code SystemClock.uptimeMillis()}
     * @param lastTbtUptimeMs  最近一次带路线数据的 TBT 时刻；0/负 表示本次进程还没收到过
     */
    public static boolean isStale(long nowUptimeMs, long lastTbtUptimeMs) {
        if (lastTbtUptimeMs <= 0) return true;
        return nowUptimeMs - lastTbtUptimeMs >= STALE_MS;
    }

    private NaviSessionPolicy() {}
}
