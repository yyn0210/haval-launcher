package com.janeluo.launcher.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.util.L;

/**
 * 导航桥：TBT 数据（NAV-02 TBTHmiData 语义）、家/公司地址（NAV-04）、海拔事件 76；
 * 发起导航 setValue(2,51/52/53)；地图唤醒链 NAV-05（NaviAgentManager AIDL 反射探测）
 * →NAV-07（高德 AUTONAVI_STANDARD_BROADCAST_RECV）→Toast 标注。
 * 真机地图纹理通道（MapTextureView/NaviAgentManager）探测成功时由大卡承接纹理。
 */
public class NaviBridge {
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    protected volatile boolean demo;
    private volatile boolean started;

    public static final String AMAP_SEND = "AUTONAVI_STANDARD_BROADCAST_SEND";
    public static final String AMAP_RECV = "AUTONAVI_STANDARD_BROADCAST_RECV";

    public NaviBridge(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (started) return;
        started = true;
        IntentFilter f = new IntentFilter(AMAP_SEND);
        try { ctx.registerReceiver(mAmapReceiver, f); } catch (Throwable t) { L.e("register amap", t); }
        probeAgent();
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) fillDemo();
    }

    public boolean realAvailable() { return naviAgent != null; }

    /** NaviAgentManager 反射探测（NAV-05） */
    private Object naviAgent;
    private void probeAgent() {
        try {
            Class<?> cls = Class.forName("com.gwm.map.external.naviagent.NaviAgentManager");
            naviAgent = cls.getMethod("getInstance").invoke(null);
            L.i("NaviAgentManager present — texture/map agent path");
        } catch (Throwable t) {
            naviAgent = null;
            L.i("NaviAgentManager absent — broadcast/demo fallback");
        }
    }

    /** 高德车机版协议广播（NAV-07）：protocolId 1004(全程)、1011(TBT) 等 JSON */
    private final BroadcastReceiver mAmapReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                String data = intent.getStringExtra("EXTRA_JSON");
                int pid = intent.getIntExtra("protocolId", -1);
                if (data == null || pid < 0) return;
                org.json.JSONObject o = new org.json.JSONObject(data);
                NaviState n = DataHub.get().navi;
                switch (pid) {
                    case 1011: // TBT
                        n.navigating = true;
                        n.nextRouteName = o.optString("nextRoadName", "");
                        int dist = o.optInt("segmentRemainDistance", 0);
                        n.residueDistance = fmtDist(o.optInt("naviRemainDistance", dist));
                        n.arriveTime = o.optString("arriveTime", "");
                        n.turnType = parseTurn(o.optString("icon", ""));
                        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
                        break;
                    case 1004: // 全程
                        n.residueDistance = fmtDist(o.optInt("naviRemainDistance", 0));
                        n.arriveTime = o.optString("arriveTime", "");
                        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
                        break;
                    case 1001: // 开始导航
                        n.navigating = true;
                        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE, n);
                        break;
                    case 1002: // 结束导航
                        n.navigating = false;
                        n.turnBitmap = null; n.turnType = 0;
                        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE, n);
                        break;
                    default: break;
                }
            } catch (Throwable t) {
                L.e("amap parse", t);
            }
        }
    };

    private static int parseTurn(String icon) {
        if (icon == null) return 0;
        if (icon.contains("left")) return 1;
        if (icon.contains("right")) return 2;
        if (icon.contains("uturn")) return 3;
        if (icon.contains("roundabout")) return 4;
        return 0;
    }

    private static String fmtDist(int meters) {
        if (meters <= 0) return "";
        return meters >= 1000 ? String.format("%.1fkm", meters / 1000f) : meters + "m";
    }

    // ================= 发起导航（setValue(2,51/52/53)） =================

    public void goHome() { navigateCmd(51); }
    public void goCompany() { navigateCmd(52); }
    public void openSearch() { navigateCmd(53); }

    private void navigateCmd(int cmd) {
        if (naviAgent != null) {
            // NAV-05 AIDL doRequest 语义
            try {
                naviAgent.getClass().getMethod("doRequest", String.class).invoke(naviAgent, "setValue(2," + cmd + ",\"\")");
                return;
            } catch (Throwable ignored) {}
        }
        // NAV-07 高德兼容广播（6001 回家 / 6002 去公司 / 6003 搜索）
        try {
            int pid = cmd == 51 ? 6001 : cmd == 52 ? 6002 : 6003;
            Intent it = new Intent(AMAP_RECV).putExtra("protocolId", pid).putExtra("EXTRA_JSON", "{}");
            ctx.sendBroadcast(it);
        } catch (Throwable t) {
            L.e("navigateCmd " + cmd, t);
        }
    }

    /** 地图唤醒：NAV-05→NAV-06→NAV-07 链；返回是否发出（未接通由 UI Toast 标注） */
    public boolean wakeMap() {
        if (naviAgent != null) {
            try {
                naviAgent.getClass().getMethod("doRequest", String.class).invoke(naviAgent, "enterNavi");
                return true;
            } catch (Throwable ignored) {}
        }
        try {
            ctx.sendBroadcast(new Intent(AMAP_RECV).putExtra("protocolId", 1001).putExtra("EXTRA_JSON", "{}"));
            return true;
        } catch (Throwable t) {
            L.e("wakeMap", t);
            return false;
        }
    }

    /** 真机地图纹理通道是否可用（MapTextureView/NaviAgentManager） */
    public boolean mapTextureAvailable() { return naviAgent != null; }

    /** 演示数据：导航态 + 家/公司地址（供大卡/简版渲染验收） */
    private void fillDemo() {
        NaviState n = DataHub.get().navi;
        n.navigating = true;
        n.turnType = 2; // 右转
        n.nextRouteName = "朝阳南大街";
        n.residueDistance = "1.2km";
        n.arriveTime = "18:05";
        n.altitude = "17m";
        n.homeAddress = "河北省保定市竞秀区朝阳南大街 666 号";
        n.companyAddress = "河北省保定市莲池区七一东路 1999 号";
        n.hasHome = true; n.hasCompany = true;
        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
    }
}
