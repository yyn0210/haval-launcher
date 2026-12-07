package com.janeluo.launcher.data;

import android.graphics.Bitmap;

/** 导航状态模型（NAV-02 TBTHmiData + NAV-04 NaviAddressBean 语义）。 */
public class NaviState {
    public boolean navigating;
    /** 转向图（TBTHmiData.img bytes 解码；null=未导航/无图 → 直行箭头） */
    public Bitmap turnBitmap;
    public int turnType;             // 0 直行 1 左转 2 右转 3 掉头 4 环岛（降级渲染箭头方向）
    public String nextRouteName = "";
    public String residueDistance = "";  // 距下一转向点（TBT segmentRemainDistance，如 "1.2km"）
    public String remainDistance = "";   // 全程剩余里程（naviRemainDistance，如 "36.8km"）
    public String arriveTime = "";       // 预计到达（如 "18:05"）
    public String speed = "";            // 车速（km/h）
    public String altitude = "";         // 海拔（m，事件 76）
    public String homeAddress = "";
    public String companyAddress = "";
    public boolean hasHome, hasCompany;

    /**
     * 结束导航：只清「导航引导」字段，保留家/公司地址与海拔（它们来自独立事件，
     * 退出导航后仍要继续可用）。退出后 UI 不应再渲染上一段路线的距离/路名/到达时刻。
     */
    public void clearGuidance() {
        navigating = false;
        turnBitmap = null;
        turnType = 0;
        nextRouteName = "";
        residueDistance = "";
        remainDistance = "";
        arriveTime = "";
        speed = "";
    }

    public void reset() {
        clearGuidance();
        altitude = "";
        homeAddress = ""; companyAddress = ""; hasHome = false; hasCompany = false;
    }
}
