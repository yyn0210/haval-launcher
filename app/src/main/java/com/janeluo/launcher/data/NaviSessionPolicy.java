package com.janeluo.launcher.data;

/**
 * 导航广播的准入与失鲜判定（2026-12-08，PRODUCT-23）。纯 Java，JVM 单测可直接覆盖。
 *
 * <p>高德车机版（{@code AUTONAVI_STANDARD_BROADCAST_SEND}）只有两种信号：
 * <ul>
 *   <li>{@code KEY_TYPE=10019} 的显式状态事件（8/10 开始导航，9/12/39 退出/到达）；</li>
 *   <li>{@code KEY_TYPE=10001} 的 TBT 数据包。</li>
 * </ul>
 *
 * <p>实车两条路径都会踩坑：
 * <ul>
 *   <li><b>没有导航也点亮胶囊</b>：高德在运行（但没导航）时也会推只有路名/图标的 TBT，
 *       旧实现收到任何 TBT 就置 {@code navigating=true}；</li>
 *   <li><b>退出后信息常驻</b>：用户从高德按 HOME/回桌面时高德继续后台导航、不发 9/12/39，
 *       一旦真的结束导航，退出事件也常常丢失。</li>
 * </ul>
 *
 * <p>因此：
 * <ol>
 *   <li>TBT 按 {@link #decideTbt} 门控：<b>只有带路线距离的包</b>才算导航证据，
 *       空闲包既不点亮、也不续期、也不覆盖上一条有效读数；</li>
 *   <li>静默只用于<b>可见性降级</b>（{@link NaviState#markGuidanceStale()}），
 *       不做「静默即导航结束」的销毁式判断——协议上二者不可区分，销毁数据会在
 *       后台导航/静止/隧道等长静默工况下让 UI 闪断。</li>
 * </ol>
 */
public final class NaviSessionPolicy {
    /**
     * 引导数据允许的最长静默（毫秒），超过只把 UI 降级为 idle，不清导航数据。
     *
     * <p>取 30s：阈值越短，后台导航被限流/静止工况下越容易「胶囊收起又弹出」；
     * 由于降级不销毁数据、下一包 TBT 即恢复，宽一档的代价只是旧读数多停留一会儿。
     * 实车采集到 TBT 实际间隔（含后台/静止/隧道）后可按「≥3 个间隔」收紧或放宽。
     */
    public static final long STALE_MS = 30_000L;

    /** 失鲜看门狗检查周期（毫秒）。 */
    public static final long CHECK_INTERVAL_MS = 2_000L;

    /** 一包 TBT 的处理动作。 */
    public enum TbtAction {
        /** 无路线距离的空闲包：忽略（不点亮、不续期、不覆盖读数）。 */
        IGNORE,
        /** 带路线距离且当前未在导航：点亮导航并把数据写进状态。 */
        START,
        /** 带路线距离且当前已在导航：刷新读数与保鲜时钟。 */
        UPDATE
    }

    /**
     * TBT 门控判决。
     *
     * @param navigating    当前是否已在导航
     * @param segRemainMeters   距下一转向点（米）
     * @param routeRemainMeters 全程剩余（米）
     */
    public static TbtAction decideTbt(boolean navigating, long segRemainMeters,
                                      long routeRemainMeters) {
        if (!hasRoute(segRemainMeters, routeRemainMeters)) return TbtAction.IGNORE;
        return navigating ? TbtAction.UPDATE : TbtAction.START;
    }

    /**
     * TBT 包是否带路线数据。{@code SEG_REMAIN_DIS}/{@code ROUTE_ALL_DIS} 都是米，
     * 都为 0（或负）说明这一包只是路名/图标之类的空闲广播，不是导航引导。
     *
     * <p>已知行为：到达终点时最后一包天然是 0/0，会被当作空闲包忽略；
     * 若高德的 39（到达）事件也丢失，界面会继续显示上一段读数直到失鲜降级（≤30s）。
     */
    public static boolean hasRoute(long segRemainMeters, long routeRemainMeters) {
        return segRemainMeters > 0 || routeRemainMeters > 0;
    }

    /**
     * 引导数据是否已失鲜（只用于降级可见性）。
     *
     * @param nowUptimeMs              当前 {@code SystemClock.uptimeMillis()}
     * @param lastGuidanceUptimeMs     最近一次带路线数据的 TBT 时刻；0/负 表示本次进程还没收到过
     */
    public static boolean isStale(long nowUptimeMs, long lastGuidanceUptimeMs) {
        if (lastGuidanceUptimeMs <= 0) return true;
        return nowUptimeMs - lastGuidanceUptimeMs >= STALE_MS;
    }

    private NaviSessionPolicy() {}
}
