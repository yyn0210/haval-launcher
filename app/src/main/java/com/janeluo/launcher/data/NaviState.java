package com.janeluo.launcher.data;

import android.graphics.Bitmap;

/**
 * 导航状态模型（NAV-02 TBTHmiData + NAV-04 NaviAddressBean 语义）。
 *
 * <p>PRODUCT-23 起把「导航中」与「引导数据是否新鲜」拆成两件事：
 * {@link #navigating} 表示高德仍在导航（由状态事件 8/9/12/39 或带路线数据的 TBT 确认），
 * {@link #guidanceStale} 只表示引导数据静默过久。失鲜<b>不销毁</b>距离/路名/ETA，
 * 只让 UI 暂时不展示（{@link #showGuidance()}），下一包 TBT 到达即原样恢复。
 */
public class NaviState {
    public boolean navigating;
    /**
     * 引导数据失鲜：静默超过阈值后置真，仅影响可见性。
     * 之所以不直接 {@code navigating=false}，是因为广播协议里「静默」与「退出」不可区分
     * （高德回桌面后继续导航、并不发退出事件），销毁数据会让后台导航期间 UI 闪断。
     */
    public boolean guidanceStale;
    /** 转向图（TBTHmiData.img bytes 解码；null=未导航/无图 → 直行箭头） */
    public Bitmap turnBitmap;
    public int turnType;             // 0 直行 1 左转 2 右转 3 掉头 4 环岛（降级渲染箭头方向）
    public String nextRouteName = "";
    public String residueDistance = "";  // 距下一转向点（TBT segmentRemainDistance，如 "1.2km"）
    public String remainDistance = "";   // 全程剩余里程（naviRemainDistance，如 "36.8km"）
    public String arriveTime = "";       // 预计到达（如 "18:05"）
    public String altitude = "";         // 海拔（m，事件 76）
    public String homeAddress = "";
    public String companyAddress = "";
    public boolean hasHome, hasCompany;

    /** UI 是否应展示导航引导：导航中且数据未失鲜（唯一可见性判据，两处 UI 共用）。 */
    public boolean showGuidance() {
        return navigating && !guidanceStale;
    }

    /** 进入/确认导航：置真并复位失鲜标志。 */
    public void beginNavigation() {
        navigating = true;
        guidanceStale = false;
    }

    /** 标记引导数据失鲜（只降级可见性，不清字段）。 */
    public void markGuidanceStale() {
        if (navigating) guidanceStale = true;
    }

    /** 收到新鲜引导数据：恢复可见性，字段原样保留。 */
    public void markGuidanceFresh() {
        guidanceStale = false;
    }

    /**
     * 结束导航：只清「导航引导」字段，保留家/公司地址与海拔（它们来自独立事件，
     * 退出导航后仍要继续可用）。退出后 UI 不应再渲染上一段路线的距离/路名/到达时刻。
     */
    public void clearGuidance() {
        navigating = false;
        guidanceStale = false;
        turnBitmap = null;
        turnType = 0;
        nextRouteName = "";
        residueDistance = "";
        remainDistance = "";
        arriveTime = "";
    }

    public void reset() {
        clearGuidance();
        altitude = "";
        homeAddress = ""; companyAddress = ""; hasHome = false; hasCompany = false;
    }
}
