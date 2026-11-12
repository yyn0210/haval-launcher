package com.janeluo.launcher.widget;

import android.graphics.Color;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;

import java.util.Calendar;

/**
 * 天气语义与配色（2026-11-11 天气重构）。
 *
 * 数据源有三条（adapter / V3 网关 / 演示），现象既有中文描述也有数字码。
 * 绘制层不直接判断字符串，统一先归一成 {@link #K_*} 语义：
 * - 图标只认语义，避免「晴转多云」「多云转晴」这类文案被拆错；
 * - 背景、光晕、AQI 配色也只认语义，后续接入新数据源无需改视图。
 */
public final class WeatherVisuals {
    public static final int K_CLEAR = 0, K_PARTLY = 1, K_CLOUDY = 2, K_OVERCAST = 3,
            K_RAIN = 4, K_STORM = 5, K_SNOW = 6, K_FOG = 7, K_HAZE = 8, K_WIND = 9,
            K_UNKNOWN = 10;

    /** 无日出日落数据时的兜底：06:00–18:59 为白天。 */
    public static boolean isNight() {
        return isNight(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), null, null);
    }

    public static boolean isNight(int hour) {
        return isNight(hour, null, null);
    }

    /** 按当天真实日出/日落判断昼夜；数据缺失时回落 06:00/19:00。 */
    public static boolean isNight(String sunrise, String sunset) {
        return isNight(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), sunrise, sunset);
    }

    public static boolean isNight(int hour, String sunrise, String sunset) {
        int rise = hourOf(sunrise, 6);
        int set = hourOf(sunset, 19);
        return hour < rise || hour >= set;
    }

    private static int hourOf(String hhmm, int def) {
        if (hhmm == null) return def;
        int colon = hhmm.indexOf(':');
        if (colon <= 0) return def;
        try {
            return Integer.parseInt(hhmm.substring(0, colon).trim());
        } catch (Throwable t) {
            return def;
        }
    }

    /** 中文描述优先；描述缺失时按常见气象码区间兜底。 */
    public static int kind(String text, int code) {
        String t = text == null ? "" : text;
        if (t.contains("雷") || t.contains("雹")) return K_STORM;
        if (t.contains("雪") || t.contains("冻雨")) return K_SNOW;
        if (t.contains("雨")) return K_RAIN;
        if (t.contains("雾")) return K_FOG;
        if (t.contains("霾") || t.contains("浮尘") || t.contains("扬沙") || t.contains("沙尘")) return K_HAZE;
        if (t.contains("阴")) return K_OVERCAST;
        if (t.contains("多云") || t.contains("少云") || t.contains("晴间")) return K_PARTLY;
        if (t.contains("云")) return K_CLOUDY;
        if (t.contains("晴")) return K_CLEAR;
        if (t.contains("风")) return K_WIND;
        if (code >= 0) {
            if (code == 302 || code == 303 || code == 304 || (code >= 200 && code < 300)) return K_STORM;
            if (code >= 400 && code < 500) return K_SNOW;
            if (code >= 300 && code < 400) return K_RAIN;
            if (code == 500 || code == 501 || code == 509 || code == 510 || code == 514 || code == 515) return K_FOG;
            if (code >= 502 && code <= 508) return K_HAZE;
            if (code == 104) return K_OVERCAST;
            if (code == 101 || code == 103 || code == 151 || code == 153) return K_PARTLY;
            if (code == 100 || code == 150) return K_CLEAR;
        }
        return t.isEmpty() ? K_UNKNOWN : K_CLOUDY;
    }

    /** 数字码 → 中文短标签（详情页逐日预报用；中文描述缺失时的兜底）。 */
    public static String codeLabel(int code) {
        switch (code) {
            case 100: case 150: return "晴";
            case 101: case 151: return "多云";
            case 102: case 152: return "少云";
            case 103: case 153: return "晴间多云";
            case 104: return "阴";
            case 300: case 350: return "阵雨";
            case 301: case 351: return "强阵雨";
            case 302: return "雷阵雨";
            case 303: return "强雷阵雨";
            case 304: return "雷阵雨伴冰雹";
            case 305: case 309: return "小雨";
            case 306: return "中雨";
            case 307: case 310: case 316: return "大雨";
            case 308: case 311: case 312: case 317: case 318: return "暴雨";
            case 313: case 314: case 315: case 399: return "冻雨";
            case 400: case 407: case 457: return "小雪";
            case 401: case 408: return "中雪";
            case 402: case 409: case 458: return "大雪";
            case 403: case 410: case 499: return "暴雪";
            case 404: case 405: case 406: case 456: return "雨夹雪";
            case 500: case 501: case 509: case 510: case 514: case 515: return "雾";
            case 502: case 511: case 512: case 513: return "霾";
            case 503: case 504: case 507: case 508: return "沙尘";
            default: return "";
        }
    }

    /** AQI 数值优先；没有数值时按 quality 文案兜底。 */
    public static int aqiColor(String air, String quality) {
        int aqi = parseInt(air, -1);
        if (aqi >= 0) {
            if (aqi <= 50) return aqiLevel(0);
            if (aqi <= 100) return aqiLevel(1);
            if (aqi <= 150) return aqiLevel(2);
            if (aqi <= 200) return aqiLevel(3);
            if (aqi <= 300) return aqiLevel(4);
            return aqiLevel(5);
        }
        String q = quality == null ? "" : quality;
        if (q.contains("优")) return aqiLevel(0);
        if (q.contains("良")) return aqiLevel(1);
        if (q.contains("轻度")) return aqiLevel(2);
        if (q.contains("中度")) return aqiLevel(3);
        if (q.contains("重度")) return aqiLevel(4);
        if (q.contains("严重")) return aqiLevel(5);
        return Theme.inkTertiary();
    }

    private static int aqiLevel(int level) {
        switch (level) {
            case 0: return Theme.isDark() ? 0xFF5BE3A6 : 0xFF0E9F62;
            case 1: return Theme.isDark() ? 0xFFC9DD63 : 0xFF7E9600;
            case 2: return Theme.isDark() ? 0xFFFFC46B : 0xFFB96E00;
            case 3: return Theme.isDark() ? 0xFFFF9A6B : 0xFFC25212;
            case 4: return Theme.isDark() ? 0xFFFF7C7C : 0xFFC22D2D;
            default: return Theme.isDark() ? 0xFFD48CFF : 0xFF7B2DA0;
        }
    }

    /** 没有 quality 时从数值推等级，保证「AQI 63 良」这类信息完整。 */
    public static String aqiLabel(String air, String quality) {
        String q = quality == null ? "" : quality.trim();
        if (!q.isEmpty()) return q;
        int aqi = parseInt(air, -1);
        if (aqi < 0) return "";
        if (aqi <= 50) return "优";
        if (aqi <= 100) return "良";
        if (aqi <= 150) return "轻度污染";
        if (aqi <= 200) return "中度污染";
        if (aqi <= 300) return "重度污染";
        return "严重污染";
    }

    /** 天气卡顶部天空色：只做氛围，不改变卡片表面的明暗层级。 */
    public static int skyTint(int kind, boolean night) {
        if (night) {
            switch (kind) {
                case K_CLEAR: return 0xFF27406E;
                case K_PARTLY: return 0xFF2E4668;
                case K_RAIN: case K_STORM: return 0xFF1E2F52;
                case K_SNOW: return 0xFF3B5578;
                default: return 0xFF33435C;
            }
        }
        switch (kind) {
            case K_CLEAR: return 0xFF4FA8F5;
            case K_PARTLY: return 0xFF7FB3E8;
            case K_CLOUDY: return 0xFF91A8C4;
            case K_OVERCAST: return 0xFF98A5B7;
            case K_RAIN: return 0xFF5C8DBF;
            case K_STORM: return 0xFF5868A0;
            case K_SNOW: return 0xFF9CC4E8;
            case K_FOG: return 0xFFA6B2C0;
            case K_HAZE: return 0xFFB7A58B;
            case K_WIND: return 0xFF91B4C8;
            default: return 0xFF90A6C0;
        }
    }

    /** 右上角光晕：晴天暖阳、雨雪冷光、雷暴琥珀。 */
    public static int glowColor(int kind, boolean night) {
        if (night) {
            return kind == K_CLEAR || kind == K_PARTLY ? 0xFFBFD4FF : 0xFF7E9BC7;
        }
        switch (kind) {
            case K_CLEAR: return 0xFFFFC85C;
            case K_PARTLY: return 0xFFFFD27A;
            case K_STORM: return 0xFFFFD479;
            case K_RAIN: case K_SNOW: return 0xFFB9DBFF;
            case K_HAZE: return 0xFFE3C58A;
            default: return 0xFFFFFFFF;
        }
    }

    /** 卡片内的天空氛围透明度：浅色主题也要一眼看出「这是一张天气卡」。 */
    public static int skyAlpha() {
        return Theme.isDark() ? 0x64 : 0x58;
    }

    public static int glowAlpha() {
        return Theme.isDark() ? 0x20 : 0x12;
    }

    /** 逐小时曲线：用天气自己的色相，而不是壁纸强调色，避免蓝天卡上出现一条绿线。 */
    public static int chartColor(int kind, boolean night) {
        if (Theme.isDark()) {
            switch (kind) {
                case K_RAIN: return 0xFF9CC8FF;
                case K_SNOW: return 0xFFCFE6FF;
                case K_STORM: return 0xFFB9C6FF;
                case K_HAZE: return 0xFFE3C58A;
                default: return 0xFF7FB9FF;
            }
        }
        switch (kind) {
            case K_RAIN: return 0xFF2F6FA8;
            case K_SNOW: return 0xFF4A86B8;
            case K_STORM: return 0xFF4E5E96;
            case K_HAZE: return 0xFF9A7A3A;
            default: return 0xFF2E86E0;
        }
    }

    /** 把天空色压进当前表面：深色主题下压暗，避免卡片被染成高饱和色块。 */
    public static int surfaceTint(int kind, boolean night) {
        int c = skyTint(kind, night);
        return Theme.isDark() ? Design.mix(c, 0xFF0B1220, 0.42f) : c;
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    private WeatherVisuals() {}
}
