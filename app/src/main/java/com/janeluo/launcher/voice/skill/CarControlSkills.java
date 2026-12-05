package com.janeluo.launcher.voice.skill;

import android.content.Context;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.PlatformClient;
import com.janeluo.launcher.voice.sds.SemanticBuilder;

import org.json.JSONObject;

/**
 * 车控技能：空调/座椅走既有本地 Aptiv Function 通道（有回读确认），
 * 车窗/天窗/后备箱走 SDS {@code carControl} 语义（本地没有可靠的窗口通道）。
 *
 * 本地优先的理由：本地通道零网络延迟、有真实回读；SDS 只在本地通道不覆盖的能力上使用，
 * 且不可用时明确告知（A8 不允许无声失败）。
 */
public final class CarControlSkills {

    /** set_hvac：空调与座椅。 */
    public static final class Hvac extends Skill {
        private final HvacBridge hvac;

        public Hvac(Context c) { hvac = DataHub.get().hvac(); }

        @Override public String name() { return "set_hvac"; }

        @Override public String description() {
            return "调节空调与座椅：开关空调、开关A/C、开关自动模式（AUTO）、设定主副驾温度（摄氏度，17到32，步进0.5）、"
                    + "风量（1到7）、风向、前除霜、座椅加热/通风（0到3）。用户说\"我有点热\"可降主驾温度2度。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"hvac_on\":{\"type\":\"boolean\",\"description\":\"空调总开关\"},"
                    + "\"ac_on\":{\"type\":\"boolean\",\"description\":\"A/C 压缩机开关\"},"
                    + "\"auto_mode\":{\"type\":\"boolean\",\"description\":\"自动模式（AUTO），开启后风量/风向由空调自动调节\"},"
                    + "\"driver_temp\":{\"type\":\"number\",\"description\":\"主驾目标温度，摄氏度\"},"
                    + "\"driver_temp_delta\":{\"type\":\"number\",\"description\":\"主驾温度相对变化，如 -2 表示降2度\"},"
                    + "\"pass_temp\":{\"type\":\"number\",\"description\":\"副驾目标温度\"},"
                    + "\"pass_temp_delta\":{\"type\":\"number\",\"description\":\"副驾温度相对变化\"},"
                    + "\"fan\":{\"type\":\"integer\",\"description\":\"风量 1-7\"},"
                    + "\"fan_delta\":{\"type\":\"integer\",\"description\":\"风量相对变化\"},"
                    + "\"air_mode\":{\"type\":\"integer\",\"description\":\"风向：0吹面 1面+脚 2吹脚 3脚+霜\"},"
                    + "\"front_defrost\":{\"type\":\"boolean\"},"
                    + "\"seat_heat_driver\":{\"type\":\"integer\",\"description\":\"主驾座椅加热 0-3\"},"
                    + "\"seat_heat_pass\":{\"type\":\"integer\"},"
                    + "\"seat_vent_driver\":{\"type\":\"integer\",\"description\":\"主驾座椅通风 0-3\"},"
                    + "\"seat_vent_pass\":{\"type\":\"integer\"}"
                    + "},\"required\":[]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            if (!DataHub.get().hvac.supported) return "空调服务暂不可用";
            boolean changed = false;
            if (a.has("hvac_on")) { hvac.setHvacOn(a.optBoolean("hvac_on")); changed = true; }
            if (a.has("ac_on")) { hvac.setAcOn(a.optBoolean("ac_on")); changed = true; }
            if (a.has("auto_mode")) { hvac.setAuto(a.optBoolean("auto_mode")); changed = true; }
            if (a.has("driver_temp")) {
                hvac.setDriverTemp(clampTemp((float) a.optDouble("driver_temp"))); changed = true;
            } else if (a.has("driver_temp_delta")) {
                hvac.stepDriverTemp(clampDelta((float) a.optDouble("driver_temp_delta"))); changed = true;
            }
            if (a.has("pass_temp")) {
                hvac.setPassTemp(clampTemp((float) a.optDouble("pass_temp"))); changed = true;
            } else if (a.has("pass_temp_delta")) {
                hvac.stepPassTemp(clampDelta((float) a.optDouble("pass_temp_delta"))); changed = true;
            }
            if (a.has("fan")) {
                hvac.request(HvacBridge.K_FAN, String.valueOf(clampFan(a.optInt("fan"))), null);
                changed = true;
            } else if (a.has("fan_delta")) {
                hvac.stepFan(a.optInt("fan_delta")); changed = true;
            }
            if (a.has("air_mode")) {
                hvac.setAirMode(Math.max(0, Math.min(3, a.optInt("air_mode")))); changed = true;
            }
            if (a.has("front_defrost")) { hvac.setFrontDefrost(a.optBoolean("front_defrost")); changed = true; }
            if (a.has("seat_heat_driver")) { hvac.setSeatHeat(0, lvl(a.optInt("seat_heat_driver"))); changed = true; }
            if (a.has("seat_heat_pass")) { hvac.setSeatHeat(1, lvl(a.optInt("seat_heat_pass"))); changed = true; }
            if (a.has("seat_vent_driver")) { hvac.setSeatVent(0, lvl(a.optInt("seat_vent_driver"))); changed = true; }
            if (a.has("seat_vent_pass")) { hvac.setSeatVent(1, lvl(a.optInt("seat_vent_pass"))); changed = true; }

            if (!changed) return "要调节空调哪一项？";
            // 等回读生效再报实际值（本地通道 120/350/800ms 断言脉冲）
            Thread.sleep(450L);
            HvacState s = DataHub.get().hvac;
            // 写入未生效时如实说明，不假装成功
            if (a.has("hvac_on") && s.hvacOn != a.optBoolean("hvac_on")) return "空调没有响应，请稍后再试";
            if (a.has("driver_temp") && Math.abs(s.driverTemp - clampTemp((float) a.optDouble("driver_temp"))) > 0.51f) {
                return "主驾温度没调成功，当前" + fmt(s.driverTemp) + "度";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("空调").append(s.hvacOn ? "已开" : "已关");
            if (s.autoMode) sb.append("，自动模式");
            sb.append("，主驾").append(fmt(s.driverTemp)).append("度")
                    .append("，副驾").append(fmt(s.passTemp)).append("度");
            sb.append("，风量").append(s.fanSpeed);
            if (s.seatHeatDriver > 0) sb.append("，主驾座椅加热").append(s.seatHeatDriver).append("档");
            if (s.seatVentDriver > 0) sb.append("，主驾座椅通风").append(s.seatVentDriver).append("档");
            return sb.toString();
        }

        private static float clampTemp(float t) {
            return Math.max(HvacState.TEMP_MIN, Math.min(HvacState.TEMP_MAX, Math.round(t * 2f) / 2f));
        }

        private static float clampDelta(float d) {
            return Math.max(-15f, Math.min(15f, Math.round(d * 2f) / 2f));
        }

        private static int clampFan(int f) { return Math.max(1, Math.min(7, f)); }

        private static int lvl(int v) { return Math.max(0, Math.min(3, v)); }

        private static String fmt(float t) {
            return Math.abs(t - Math.round(t)) < 0.01f ? String.valueOf((int) t) : String.valueOf(t);
        }
    }

    /** set_car_feature：车窗/天窗/后备箱/氛围灯。 */
    public static final class Feature extends Skill {
        private final Context ctx;
        private final HvacBridge hvac;
        private final SemanticBuilder semantic;

        public Feature(Context c, SemanticBuilder builder) {
            ctx = c.getApplicationContext();
            hvac = DataHub.get().hvac();
            semantic = builder;
        }

        @Override public String name() { return "set_car_feature"; }

        @Override public String description() {
            return "控制车身部件：车窗、天窗、后备箱、氛围灯。action 用 open/close/on/off。"
                    + "车窗和天窗属于高影响操作，执行前应先向用户确认。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"feature\":{\"type\":\"string\",\"enum\":[\"window\",\"sunroof\",\"trunk\",\"ambient_light\"]},"
                    + "\"action\":{\"type\":\"string\",\"enum\":[\"open\",\"close\",\"on\",\"off\"]},"
                    + "\"position\":{\"type\":\"string\",\"description\":\"all/front_left/front_right/rear_left/rear_right/sunroof\"}"
                    + "},\"required\":[\"feature\",\"action\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String feature = opt(a, "feature", "");
            String action = opt(a, "action", "open");
            String position = opt(a, "position", "all");
            if (feature.isEmpty()) return "要控制哪个部件？";

            if ("ambient_light".equals(feature)) {
                boolean on = "on".equals(action) || "open".equals(action);
                hvac.request("car.light_setting.ambient_light.enable", on ? "1" : "0", null);
                return on ? "氛围灯已打开" : "氛围灯已关闭";
            }

            String slotName;
            switch (feature) {
                case "window": slotName = windowName(position); break;
                case "sunroof": slotName = "天窗"; break;
                case "trunk": slotName = "后备箱"; break;
                default: return "暂不支持控制" + feature;
            }
            String op = ("close".equals(action) || "off".equals(action)) ? "CLOSE" : "OPEN";
            String raw = ("CLOSE".equals(op) ? "关闭" : "打开") + slotName;

            // 本地兜底：先试 car.basic.window_status / sunroof_status 并回读确认（Spec §7）
            String local = localBody(op.equals("OPEN"), feature);
            if (local != null) return local;

            if (!PlatformClient.get().available()) {
                PlatformClient.get().ensureBound();
                return "车控通道不可用，" + slotName + "暂不能操作";
            }
            final String[] result = {null};
            final boolean[] done = {false};
            PlatformClient.get().execute(semantic.carControl(raw, slotName, op, null), (ok, msg) -> {
                result[0] = ok ? (raw + "成功") : msg;
                done[0] = true;
            });
            for (int i = 0; i < 30 && !done[0]; i++) Thread.sleep(100);
            String r = result[0];
            if (r == null) {
                VoiceProbe.log("技能", "carControl 超时 " + LogPrivacy.textHint("args", raw));
                return op.equals("OPEN") ? ("打开" + slotName + "没有响应") : ("关闭" + slotName + "没有响应");
            }
            return r;
        }

        /**
         * 本地车身通道：car.basic.window_status / car.basic.sunroof_status 写 1/0，
         * 写后回读确认。返回 null 表示本地通道不可用或未生效（调用方继续走 SDS）。
         */
        private String localBody(boolean open, String feature) {
            String key = "sunroof".equals(feature)
                    ? "car.basic.sunroof_status" : "car.basic.window_status";
            String value = open ? "1" : "0";
            String before = safeGet(key);
            if (before == null) {
                VoiceProbe.log("车控", key + " 本地通道不可读");
                return null;
            }
            hvac.request(key, value, null);
            try { Thread.sleep(450L); } catch (InterruptedException ignored) {}
            String after = safeGet(key);
            VoiceProbe.log("车控", key + " " + before + " -> " + after);
            if (after != null && after.equals(value) && !value.equals(before)) {
                return open ? "已打开" + ("sunroof".equals(feature) ? "天窗" : "车窗")
                        : "已关闭" + ("sunroof".equals(feature) ? "天窗" : "车窗");
            }
            return null;
        }

        private static String safeGet(String key) {
            try {
                return com.janeluo.launcher.data.adapter.GwmAdapterClient.getInstance().getData(key);
            } catch (Throwable t) {
                return null;
            }
        }

        private static String windowName(String position) {
            switch (position) {
                case "front_left": return "左前车窗";
                case "front_right": return "右前车窗";
                case "rear_left": return "左后车窗";
                case "rear_right": return "右后车窗";
                default: return "车窗";
            }
        }
    }

    private CarControlSkills() {}
}
