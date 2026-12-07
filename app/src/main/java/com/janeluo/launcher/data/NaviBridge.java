package com.janeluo.launcher.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

import com.janeluo.launcher.data.adapter.AmapJsonClient;
import com.janeluo.launcher.data.adapter.AmapMapClient;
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

    /** 最近一次「带路线数据」的 TBT 时刻（uptimeMillis）；0 = 本次进程还没收到过。 */
    private volatile long lastTbtUptimeMs;
    /** 保鲜看门狗是否已排期（避免重复 postDelayed）。 */
    private boolean staleWatchOn;

    public static final String AMAP_SEND = "AUTONAVI_STANDARD_BROADCAST_SEND";
    public static final String AMAP_RECV = "AUTONAVI_STANDARD_BROADCAST_RECV";

    public NaviBridge(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (started) return;
        started = true;
        amapJson.attach(ctx);
        IntentFilter f = new IntentFilter(AMAP_SEND);
        try { ctx.registerReceiver(mAmapReceiver, f); } catch (Throwable t) { L.e("register amap", t); }
        probeAgent();
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            fillDemo();
        } else {
            // 演示导航没有 TBT 心跳：退出演示态时清掉演示态导航，否则 navigating 会一直为真
            lastTbtUptimeMs = 0;
            endNavigation("demo off");
        }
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

    /**
     * 库存 NaviV3Actor.NaviBroadcastReceiver 的真实协议（灵控球 smali 实证）：
     *   ACTION=AUTONAVI_STANDARD_BROADCAST_SEND
     *   KEY_TYPE=10001(TBT) → Bundle：ROUTE_REMAIN_DIS/CUR_ROAD_NAME/NEW_ICON/
     *     SEG_REMAIN_DIS/ROUTE_ALL_DIS/ROUTE_REMAIN_TIME/ETA_TEXT/NEXT_ROAD_NAME/
     *     CAMERA_SPEED/TRAFFIC_LIGHT_NUM
     *   KEY_TYPE=10019(导航状态) → EXTRA_STATE：8/10=开始导航，9/12/39=退出/到达
     * 旧版 EXTRA_JSON/protocolId 格式保留为兜底。
     */
    private final BroadcastReceiver mAmapReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                int keyType = intent.getIntExtra("KEY_TYPE", Integer.MIN_VALUE);
                android.os.Bundle b = intent.getExtras();
                if (keyType == 10001 && b != null) { onTbtBundle(b); return; }
                if (keyType == 10019 && b != null) { onNaviStateBundle(b); return; }
                // 旧格式兜底：{"protocolId":1011,"EXTRA_JSON":"..."}
                String data = intent.getStringExtra("EXTRA_JSON");
                int pid = intent.getIntExtra("protocolId", -1);
                if (data != null && pid >= 0) onTbtJson(data, pid);
            } catch (Throwable t) {
                L.e("amap parse", t);
            }
        }
    };

    private void onTbtBundle(android.os.Bundle b) {
        NaviState n = DataHub.get().navi;
        int seg = b.getInt("SEG_REMAIN_DIS", 0);
        int total = b.getInt("ROUTE_ALL_DIS", b.getInt("ROUTE_REMAIN_DIS", 0));
        // 只有带路线距离的 TBT 才算「正在导航」：空闲态高德也会推 TBT（只有路名/图标、
        // 距离为 0），旧实现据此把 navigating 置真，于是没导航也显示导航胶囊（PRODUCT-23）。
        // 无路线数据的包整包忽略：既不点亮/续期，也不要用 0 覆盖上一段有效读数。
        if (!NaviSessionPolicy.hasRoute(seg, total)) return;
        n.navigating = true;
        markTbtFresh();
        String next = b.getString("NEXT_ROAD_NAME", "");
        if (next == null || next.isEmpty()) next = b.getString("CUR_ROAD_NAME", "");
        if (next != null && !next.isEmpty()) n.nextRouteName = next;
        n.residueDistance = fmtDist(seg > 0 ? seg : total);
        if (total > 0) n.remainDistance = fmtDist(total);
        String eta = b.getString("ETA_TEXT", "");
        if (eta == null || eta.isEmpty()) {
            int sec = b.getInt("ROUTE_REMAIN_TIME", 0); // 秒
            if (sec > 0) eta = fmtEta(sec);
        }
        if (eta != null && !eta.isEmpty()) n.arriveTime = eta;
        n.turnType = turnFromCode(b.getInt("NEW_ICON", -1));
        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
    }

    private void onNaviStateBundle(android.os.Bundle b) {
        int state = b.getInt("EXTRA_STATE", -1);
        NaviState n = DataHub.get().navi;
        switch (state) {
            case 8:  // ID_START_NAVIGATION
            case 10: // ID_START_SIMULATION_NAVIGATION
                n.navigating = true;
                // 刚开始导航时 TBT 还没到：以「刚开始」为保鲜起点，避免看门狗立刻判失鲜
                markTbtFresh();
                break;
            case 9:  // ID_EXIT_NAVIGATION
            case 12: // ID_EXIT_SIMULATION_NAVIGATION
            case 39: // ID_ARRIVE_DESTINATION
                endNavigation("state " + state);
                return;
            default:
                return;
        }
        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE, n);
    }

    // ---------------- 导航态保鲜（PRODUCT-23） ----------------

    /** 记录一次「导航仍在进行」的证据，并按需启动失鲜看门狗。 */
    private void markTbtFresh() {
        lastTbtUptimeMs = android.os.SystemClock.uptimeMillis();
        if (staleWatchOn) return;
        staleWatchOn = true;
        main.postDelayed(staleWatch, NaviSessionPolicy.CHECK_INTERVAL_MS);
    }

    /**
     * 失鲜看门狗：高德退出导航时常常不发状态 9/12/39（用户回桌面时它继续后台导航），
     * 所以用「导航中必须有新鲜 TBT」兜底复位，保证悬浮球胶囊与导航卡左上信息不会常驻。
     */
    private final Runnable staleWatch = new Runnable() {
        @Override public void run() {
            staleWatchOn = false;
            if (!started) return;
            if (demo) return; // 演示数据没有 TBT 心跳，交给演示开关自己结束
            NaviState n = DataHub.get().navi;
            if (!n.navigating) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (NaviSessionPolicy.isStale(now, lastTbtUptimeMs)) {
                L.i("navi stale " + (now - lastTbtUptimeMs) + "ms → exit navigation");
                endNavigation("stale");
                return;
            }
            staleWatchOn = true;
            main.postDelayed(this, NaviSessionPolicy.CHECK_INTERVAL_MS);
        }
    };

    /** 结束导航：清空引导字段并广播状态事件（70），UI 全部按 idle 重渲染。 */
    private void endNavigation(String reason) {
        NaviState n = DataHub.get().navi;
        lastTbtUptimeMs = 0;
        if (!n.navigating) return;
        n.clearGuidance();
        L.i("navi exit: " + reason);
        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE, n);
    }

    /** 旧 JSON 协议兜底：兼容长/短两套键名 */
    private void onTbtJson(String data, int pid) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(data);
            org.json.JSONObject t = o.optJSONObject("data");
            if (t == null) t = o;
            NaviState n = DataHub.get().navi;
            switch (pid) {
                case 1011: // TBT
                    int seg = t.optInt("segRemainDis", t.optInt("SEG_REMAIN_DIS",
                            t.optInt("segmentRemainDistance", 0)));
                    int total = t.optInt("routeRemainDis", t.optInt("ROUTE_ALL_DIS",
                            t.optInt("naviRemainDistance", 0)));
                    // 与 Bundle 通路同口径：无路线距离的 TBT 整包忽略（不点亮/不续期/不覆盖读数）
                    if (!NaviSessionPolicy.hasRoute(seg, total)) {
                        break;
                    }
                    n.navigating = true;
                    markTbtFresh();
                    n.nextRouteName = t.optString("nextRoadName", t.optString("NEXT_ROAD_NAME", ""));
                    n.residueDistance = fmtDist(seg > 0 ? seg : total);
                    if (total > 0) n.remainDistance = fmtDist(total);
                    String eta = t.optString("ETA_TEXT", t.optString("arriveTime", ""));
                    if (eta.isEmpty()) {
                        int sec = t.optInt("ROUTE_REMAIN_TIME", t.optInt("routeRemainTime", 0));
                        if (sec > 0) eta = fmtEta(sec);
                    }
                    if (!eta.isEmpty()) n.arriveTime = eta;
                    String icon = t.optString("icon", "");
                    int code = parseIntSafe(icon, -1);
                    n.turnType = code >= 0 ? turnFromCode(code) : parseTurn(icon);
                    EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
                    break;
                case 1004: // 全程
                    int remain = t.optInt("naviRemainDistance",
                            t.optInt("routeRemainDis", t.optInt("ROUTE_ALL_DIS", 0)));
                    if (remain > 0) n.remainDistance = fmtDist(remain);
                    String eta4 = t.optString("ETA_TEXT", t.optString("arriveTime", ""));
                    if (!eta4.isEmpty()) n.arriveTime = eta4;
                    EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
                    break;
                case 1001:
                    n.navigating = true;
                    markTbtFresh();
                    EventCenter.sendEvent(EventConstant.NAVI_CHANGE_STATE, n);
                    break;
                case 1002:
                    endNavigation("legacy 1002");
                    break;
                default:
                    break;
            }
        } catch (Throwable t) {
            L.e("amap json parse", t);
        }
    }

    /**
     * 高德 TBT 图标码（NEW_ICON / icon）→ 本工程矢量箭头语义。
     *
     * 码值语义对齐灵控球原包 {@code com.beans.map.navicontrol.bean.NaviInfo.ManeuverType}
     * （原型渲染链：NaviV3Actor 收 NEW_ICON → TBTBean.nextManeuverIcon →
     * BallCommonNaviView → NaviIconUtils.getBitMapByType → MapTbtImgTools.getArrowBitmap）：
     * 1 直行、2 左转、3 右转、4 左前、5 右前、6 左后、7 右后、8 掉头、
     * 11 进环岛、12 出环岛、19 右掉头、81 靠左、82 靠右。
     *
     * 历史实现把 1..8 整体错位一档（2 当右转、3 当左转），悬浮球导航胶囊与桌面
     * 导航卡的左右转向因此反向；此处按原包枚举修正。
     */
    private static int turnFromCode(int code) {
        switch (code) {
            case 2: case 4: case 6: case 81: return 1;   // 左转 / 左前 / 左后 / 靠左
            case 3: case 5: case 7: case 82: return 2;   // 右转 / 右前 / 右后 / 靠右
            case 8: case 19: return 3;                    // 掉头（左/右）
            case 11: case 12: case 65: case 66: return 4; // 进/出环岛（65/66 为 650 图环岛）
            default: return 0;                            // 直行/未知
        }
    }

    private static int parseTurn(String icon) {
        if (icon == null) return 0;
        if (icon.contains("left")) return 1;
        if (icon.contains("right")) return 2;
        if (icon.contains("uturn")) return 3;
        if (icon.contains("roundabout")) return 4;
        return 0;
    }

    private static int parseIntSafe(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    /** 剩余秒数 → 到达时刻 HH:mm */
    private static String fmtEta(int seconds) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.add(java.util.Calendar.SECOND, Math.max(0, seconds));
        return String.format(java.util.Locale.US, "%02d:%02d",
                c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }

    private static String fmtDist(int meters) {
        if (meters <= 0) return "";
        return meters >= 1000 ? String.format("%.1fkm", meters / 1000f) : meters + "m";
    }

    // ================= 发起导航 =================

    /** 库存 AutoNaviSendBroadcast.requestCommonAidl 的回家/公司 JSON */
    private final AmapJsonClient amapJson = AmapJsonClient.get();

    public void goHome() { destViaJson(0, 51); }
    public void goCompany() { destViaJson(1, 52); }
    public void openSearch() { navigateCmd(53); }

    /**
     * 回家/公司：灵控球走 JsonProtocolService（destType 0=家 1=公司），
     * 服务不可用时退回旧的 6001/6002 广播。
     */
    private void destViaJson(int destType, int legacyCmd) {
        amapJson.request(buildDestJson(destType), ok -> {
            if (!ok) {
                L.i("amap json dest " + destType + " failed, fallback legacy");
                main.post(() -> navigateCmd(legacyCmd));
            }
        });
    }

    private static String buildDestJson(int destType) {
        try {
            org.json.JSONObject data = new org.json.JSONObject();
            data.put("destType", destType);
            data.put("directNavi", 0);
            org.json.JSONObject env = new org.json.JSONObject();
            env.put("needResponse", true);
            env.put("protocolId", 0);
            env.put("requestAuthor", "ball");
            env.put("messageType", "request");
            env.put("data", data);
            return env.toString();
        } catch (Throwable t) {
            return null;
        }
    }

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

    /**
     * 地图唤醒：点卡片主体 = 拉起高德车机版主界面。
     * 库存桌面 NaviV3Actor.enterNavi()/AutoNaviSendBroadcast.extraRequestStartNavi() 的做法就是
     * 直接 startActivity(com.autonavi.amapauto/com.autonavi.auto.remote.fill.UsbFillActivity)；
     * 广播 protocolId=1001 高德并不识别（它只认 KEY_TYPE/protocolId+EXTRA_JSON 的数据协议），
     * 反射 doRequest("enterNavi") 也不是有效请求（该方法只接受 JSON 请求体），所以必须走 Activity。
     */
    public boolean wakeMap() {
        try {
            Intent i = new Intent();
            i.setComponent(new android.content.ComponentName(
                    "com.autonavi.amapauto", "com.autonavi.auto.remote.fill.UsbFillActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            L.i("wakeMap: start UsbFillActivity");
            return true;
        } catch (Throwable t) {
            L.e("wakeMap startActivity", t);
        }
        // 兜底：按包名取启动 Intent（个别固件没有 UsbFillActivity）
        try {
            Intent li = ctx.getPackageManager().getLaunchIntentForPackage("com.autonavi.amapauto");
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(li);
                L.i("wakeMap: start launch intent");
                return true;
            }
            L.w("wakeMap: amap launch intent null");
        } catch (Throwable t) {
            L.e("wakeMap launch intent", t);
        }
        return false;
    }

    /** 真机地图纹理通道是否可用（高德 AutoSimilarWidgetService 已连接或已声明） */
    public boolean mapTextureAvailable() {
        AmapMapClient client = AmapMapClient.get();
        return client.available() || client.servicePresent();
    }

    /** 演示数据：导航态 + 家/公司地址（供大卡/简版渲染验收） */
    private void fillDemo() {
        NaviState n = DataHub.get().navi;
        n.navigating = true;
        n.turnType = 2; // 右转
        n.nextRouteName = "朝阳南大街";
        n.residueDistance = "1.2km";
        n.remainDistance = "36.8km";
        n.arriveTime = "18:05";
        n.altitude = "17m";
        n.homeAddress = "河北省保定市竞秀区朝阳南大街 666 号";
        n.companyAddress = "河北省保定市莲池区七一东路 1999 号";
        n.hasHome = true; n.hasCompany = true;
        EventCenter.sendEvent(EventConstant.NAVI_CHANGE_INFO, n);
    }
}
