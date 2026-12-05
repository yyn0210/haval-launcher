package com.janeluo.launcher.voice.skill;

import android.content.Context;

import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.adapter.AmapJsonClient;
import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.PlatformClient;
import com.janeluo.launcher.voice.sds.SemanticBuilder;

import org.json.JSONObject;

/**
 * 导航技能：任意目的地、回家、去公司。
 *
 * 执行顺序（D5/D9）：
 *  1. 回家/公司先走高德 JSON 协议 destType=0/1（项目已验证的真实通道，零解析）；
 *  2. 其余目的地走 SDS {@code mapU}（endLoc.ori_loc）——原车语音同一执行层；
 *  3. 两者都不可用时打开高德并语音说明"已打开高德，请确认目的地"，不假装已发起导航。
 */
public final class NavigationSkills {
    private static final String AMAP_PKG = "com.autonavi.amapauto";

    public static final class Navigate extends Skill {
        private final Context ctx;
        private final SemanticBuilder semantic;

        public Navigate(Context c, SemanticBuilder builder) {
            ctx = c.getApplicationContext();
            semantic = builder;
        }

        @Override public String name() { return "navigate"; }

        @Override public String description() {
            return "发起导航。kind=poi 时 destination 填目的地名称（如\"天安门\"）；"
                    + "用户说回家用 kind=home（destination 可空），去公司用 kind=company。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"kind\":{\"type\":\"string\",\"enum\":[\"poi\",\"home\",\"company\"]},"
                    + "\"destination\":{\"type\":\"string\",\"description\":\"目的地名称，kind=poi 时必填\"}"
                    + "},\"required\":[\"kind\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String kind = opt(a, "kind", "poi");
            String dest = opt(a, "destination", "");
            if ("home".equals(kind) || "company".equals(kind)) {
                String byAmap = homeOrCompany("home".equals(kind) ? 0 : 1);
                if (byAmap != null) return byAmap;
            }
            if (dest.isEmpty() && !"home".equals(kind) && !"company".equals(kind)) {
                return "要去哪里？";
            }
            String target = dest.isEmpty()
                    ? ("home".equals(kind) ? "家" : "公司") : dest;

            if (PlatformClient.get().available()) {
                final String[] result = {null};
                final boolean[] done = {false};
                boolean nearest = target.contains("附近") || target.contains("最近");
                PlatformClient.get().execute(
                        semantic.navigation("导航去" + target, target, nearest), (ok, msg) -> {
                            result[0] = ok ? ("已为你导航到" + target) : msg;
                            done[0] = true;
                        });
                for (int i = 0; i < 30 && !done[0]; i++) Thread.sleep(100);
                String r = result[0];
                if (r != null && r.startsWith("已为你")) return r;
                VoiceProbe.log("导航", "SDS 未受理: " + r);
                // 平台明确拒绝时也再给一次本地兜底（例如语义字段不匹配）
                String fallback = openAmap(target);
                if (fallback != null) return fallback;
                return r == null ? "导航服务没有响应" : r;
            }
            PlatformClient.get().ensureBound();
            String fallback = openAmap(target);
            return fallback != null ? fallback : "导航服务暂不可用";
        }

        /** 高德 JSON 协议：destType 0=回家 1=去公司；返回 null 表示通道不可用。 */
        private String homeOrCompany(int destType) {
            final String json = "{\"needResponse\":true,\"protocolId\":0,\"requestAuthor\":\"ball\","
                    + "\"messageType\":\"request\",\"data\":{\"destType\":" + destType + ",\"directNavi\":0}}";
            final boolean[] sent = {false};
            final boolean[] done = {false};
            AmapJsonClient.get().request(json, ok -> { sent[0] = ok; done[0] = true; });
            for (int i = 0; i < 25 && !done[0]; i++) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            }
            VoiceProbe.log("导航", "高德 destType=" + destType + " sent=" + sent[0]);
            if (!sent[0]) return null;
            return destType == 0 ? "已为你规划回家的路线" : "已为你规划去公司的路线";
        }

        private String openAmap(String target) {
            // 实车探针验证（2026-11-19）：高德 JSON 协议 destPoiList(poiName/poiAddress/poiType=endLoc)
            // + directNavi=1 会真正发起导航（只给 poiName 不触发）。优先走这条，失败再退回打开应用。
            if (target != null && !target.isEmpty()) {
                final String json = "{\"needResponse\":true,\"protocolId\":0,\"requestAuthor\":\"ball\","
                        + "\"messageType\":\"request\",\"data\":{\"destPoiList\":[{"
                        + "\"poiName\":\"" + jsonEscape(target) + "\",\"poiAddress\":\"\","
                        + "\"poiType\":\"endLoc\"}],\"directNavi\":1}}";
                final boolean[] sent = {false};
                final boolean[] done = {false};
                AmapJsonClient.get().request(json, ok -> { sent[0] = ok; done[0] = true; });
                for (int i = 0; i < 30 && !done[0]; i++) {
                    try { Thread.sleep(100); } catch (InterruptedException ignored) {}
                }
                VoiceProbe.log("导航", "高德 POI JSON sent=" + sent[0] + " "
                + LogPrivacy.textHint("dest", target));
                if (sent[0]) return "已为你导航到" + target;
            }
            try {
                if (ctx.getPackageManager().getLaunchIntentForPackage(AMAP_PKG) == null) {
                    VoiceProbe.log("导航", "高德未安装");
                    return null;
                }
                // startActivity 必须在主线程
                com.janeluo.launcher.voice.VoiceAssistant.get()
                        .ui(() -> AppRepo.get(ctx).launch(ctx, AMAP_PKG));
                VoiceProbe.log("导航", "已尝试打开高德 " + LogPrivacy.textHint("dest", target));
                return "已打开高德，请确认目的地" + (target.isEmpty() ? "" : "：" + target);
            } catch (Throwable t) {
                VoiceProbe.log("导航", "打开高德失败: " + t);
                return null;
            }
        }

        private static String jsonEscape(String s) {
            return s.replace("\\", "\\\\").replace("\"", "\\\"");
        }
    }

    private NavigationSkills() {}
}
