package com.janeluo.launcher.voice.llm;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.data.WeatherState;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 上下文构造：system prompt（人设 + 硬约束）+ 实时车况 + 最近 3 轮对话 + 本轮用户文本。
 *
 * 实时数据全部来自 DataHub（进程内已订阅的真实桥接数据），不额外发网络请求；
 * 车况缺失时明确写"暂无数据"，并且 prompt 禁止模型编造。
 */
public final class ContextBuilder {
    /** 保留最近 3 轮（用户/助手各一条算一轮）。 */
    public static final int HISTORY_TURNS = 3;

    public static final class Turn {
        public final String user;
        public final String assistant;

        public Turn(String user, String assistant) {
            this.user = user;
            this.assistant = assistant;
        }
    }

    private ContextBuilder() {}

    public static String systemPrompt(boolean carAvailable) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("你是哈弗 H6 车机上的中文语音助手，名字叫\"小哈\"。\n")
                .append("输出要求：口语化中文，面向语音播报，一次回答不超过 40 个字；不要用 markdown、不要列点、不要表情符号。\n")
                .append("交互要求：不确定时用一句短问句反问；涉及车窗、后备箱、天窗这类高影响操作，先确认再执行。\n")
                .append("能力边界：你能控制空调、座椅、车窗、导航、音乐、应用与页面，能回答车况与天气。\n")
                .append("车控/导航/点歌必须调用对应工具，不要自己编造语义 JSON，也不要假装已经执行。\n")
                .append("车况数据只能引用上下文里的实时数据；没有数据就说\"暂无数据\"，绝对不要编造数值。\n");
        if (!carAvailable) {
            sb.append("当前车机服务未连接：车控类请求要如实说明\"车控暂不可用\"。\n");
        }
        return sb.toString();
    }

    /** 实时上下文（一段话，注入 system 之后、用户之前，避免模型把数据当历史）。 */
    public static String liveContext() {
        StringBuilder sb = new StringBuilder(512);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", Locale.CHINA);
        sb.append("【实时信息】\n时间：").append(fmt.format(new Date())).append('\n');

        VehicleState v = DataHub.get().vehicle;
        if (v.hasData) {
            sb.append("车速：").append(v.vehicle_speed).append("km/h\n");
            if (v.remainValid) sb.append("续航：").append(v.remain_odometer).append("km\n");
            if (v.socValid) sb.append("电量：").append(v.cur_battery_power_percentage).append("%\n");
            if (v.remain_fuel_percentage > 0) sb.append("油量：").append(v.remain_fuel_percentage).append("%\n");
            if (v.gearValid) sb.append("档位：").append(v.gear_status).append('\n');
            String tire = tireSummary(v);
            if (tire != null) sb.append(tire).append('\n');
        } else {
            sb.append("车况：暂无数据\n");
        }

        HvacState h = DataHub.get().hvac;
        if (h.supported) {
            sb.append("空调：").append(h.hvacOn ? "开" : "关")
                    .append("，").append(h.autoMode ? "自动模式" : "手动模式")
                    .append("，主驾").append(fmtTemp(h.driverTemp))
                    .append("，副驾").append(fmtTemp(h.passTemp))
                    .append("，风量").append(h.fanSpeed).append("/7\n");
        }

        MediaState m = DataHub.get().media;
        if (m.hasData) {
            sb.append("媒体：").append(m.playing ? "正在播放" : "已暂停");
            if (!m.name.isEmpty()) sb.append("《").append(m.name).append("》");
            if (!m.singer.isEmpty()) sb.append(" - ").append(m.singer);
            sb.append('\n');
        } else {
            sb.append("媒体：暂无播放内容\n");
        }

        NaviState n = DataHub.get().navi;
        if (n.showGuidance()) {
            sb.append("导航中：后续 ").append(n.nextRouteName.isEmpty() ? "路段" : n.nextRouteName)
                    .append("，剩余 ").append(n.remainDistance.isEmpty() ? "未知" : n.remainDistance).append('\n');
        }

        WeatherState w = DataHub.get().weather;
        if (w.hasData) {
            sb.append("天气：").append(w.cityName).append(' ').append(w.weatherTxt)
                    .append(' ').append(w.currentTmp).append("℃");
            if (w.maxTmp != 0 || w.minTmp != 0) {
                sb.append('（').append(w.minTmp).append('~').append(w.maxTmp).append("℃）");
            }
            sb.append('\n');
        } else {
            sb.append("天气：暂无数据\n");
        }
        return sb.toString();
    }

    /**
     * 组装 messages：system（人设 + 实时信息）→ 历史 3 轮 → 本轮用户。
     * 历史只参与本次请求，浮层退出后保留但不跨会话裁剪（由 VoiceAssistant 维护）。
     */
    public static JSONArray messages(String userText, List<Turn> history, boolean carAvailable)
            throws Exception {
        JSONArray arr = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", systemPrompt(carAvailable) + "\n" + liveContext());
        arr.put(sys);

        if (history != null) {
            int from = Math.max(0, history.size() - HISTORY_TURNS);
            for (int i = from; i < history.size(); i++) {
                Turn t = history.get(i);
                if (t.user != null && !t.user.isEmpty()) {
                    arr.put(new JSONObject().put("role", "user").put("content", t.user));
                }
                if (t.assistant != null && !t.assistant.isEmpty()) {
                    arr.put(new JSONObject().put("role", "assistant").put("content", t.assistant));
                }
            }
        }
        arr.put(new JSONObject().put("role", "user").put("content", userText));
        return arr;
    }

    private static String tireSummary(VehicleState v) {
        if (!v.hasTireData) return null;
        String[] pos = {"左前", "右前", "左后", "右后"};
        StringBuilder sb = new StringBuilder("胎压：");
        boolean any = false;
        for (int i = 0; i < 4; i++) {
            float kpa = v.tire_pressures[i];
            if (Float.isNaN(kpa) || kpa <= 0) continue;
            if (any) sb.append('，');
            sb.append(pos[i]).append(Math.round(kpa / 10f) / 10f).append("bar");
            any = true;
        }
        if (!any) return null;
        if (v.tirepress_warning) sb.append("（胎压告警）");
        return sb.toString();
    }

    private static String fmtTemp(float t) {
        if (Math.abs(t - Math.round(t)) < 0.01f) return ((int) t) + "度";
        return String.valueOf(t) + "度";
    }
}
