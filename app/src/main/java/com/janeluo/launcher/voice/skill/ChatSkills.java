package com.janeluo.launcher.voice.skill;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.WeatherState;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 闲聊兜底（天气/时间）：无网络或未配置模型时，仍能回答这两类高频问题。
 *
 * 天气读 DataHub 里由 V3WeatherClient / 原车天气源填充的真实数据；没有数据就说"暂无"，
 * 不编造温度（与 system prompt 的约束一致）。
 */
public final class ChatSkills {

    public static String weatherText() {
        WeatherState w = DataHub.get().weather;
        if (!w.hasData) return "暂无天气数据";
        StringBuilder sb = new StringBuilder();
        if (!w.cityName.isEmpty()) sb.append(w.cityName);
        if (!w.weatherTxt.isEmpty()) sb.append(' ').append(w.weatherTxt);
        sb.append(" 当前").append(w.currentTmp).append("度");
        if (w.minTmp != 0 || w.maxTmp != 0) {
            sb.append("，今天").append(w.minTmp).append("到").append(w.maxTmp).append("度");
        }
        if (!w.airQuality.isEmpty()) sb.append("，空气质量").append(w.airQuality);
        return sb.toString();
    }

    public static String timeText() {
        SimpleDateFormat fmt = new SimpleDateFormat("HH点mm分", Locale.CHINA);
        return "现在是" + fmt.format(new Date());
    }

    /** 命中闲聊兜底时返回 true 并写入 out[0]。 */
    public static boolean localAnswer(String text, String[] out) {
        if (text == null) return false;
        String t = text.trim();
        if (t.contains("天气")) {
            out[0] = weatherText();
            return true;
        }
        if (t.contains("几点") || t.contains("时间") || t.contains("现在")) {
            if (t.length() <= 8 && !t.contains("现在怎么样")) {
                out[0] = timeText();
                return true;
            }
        }
        return false;
    }

    private ChatSkills() {}
}
