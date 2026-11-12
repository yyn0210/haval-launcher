package com.janeluo.launcher.widget;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * 胎压显示单位（2026-11-10）：kPa / bar / psi。
 *
 * - 数据层永远是 kPa，换算只发生在显示层；
 * - 偏好写入 h6_launcher_settings，卡片、详情页、下次冷启动保持一致；
 * - 页面/浮层不各自格式化，统一走 {@link #format(float, int)} / {@link #formatDelta(float, int)}。
 */
public final class TireUnit {
    public static final int KPA = 0, BAR = 1, PSI = 2;

    private static final String SP = "h6_launcher_settings";
    private static final String KEY = "tire_unit";
    private static final float KPA_PER_PSI = 6.894757f;

    private static int sCached = -1;

    public static int load(Context c) {
        if (sCached >= 0) return sCached;
        int u = KPA;
        try {
            SharedPreferences sp = c.getApplicationContext()
                    .getSharedPreferences(SP, Context.MODE_PRIVATE);
            u = sp.getInt(KEY, KPA);
        } catch (Throwable ignored) {
        }
        sCached = normalize(u);
        return sCached;
    }

    public static void save(Context c, int unit) {
        sCached = normalize(unit);
        try {
            c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE)
                    .edit().putInt(KEY, sCached).apply();
        } catch (Throwable ignored) {
        }
    }

    public static int normalize(int u) {
        return (u == BAR || u == PSI) ? u : KPA;
    }

    public static String label(int unit) {
        switch (normalize(unit)) {
            case BAR: return "bar";
            case PSI: return "psi";
            default: return "kPa";
        }
    }

    /** 压力显示：kPa/psi 取整，bar 保留 1 位小数（与 OEM 仪表一致）。 */
    public static String format(float kpa, int unit) {
        if (Float.isNaN(kpa)) return "—";
        switch (normalize(unit)) {
            case BAR:
                return String.format(Locale.US, "%.1f", kpa / 100f);
            case PSI:
                return String.valueOf(Math.round(kpa / KPA_PER_PSI));
            default:
                return String.valueOf(Math.round(kpa));
        }
    }

    /** 偏差显示：psi/kPa 取整；bar 需要 2 位小数，否则 ±3 kPa 会全部显示成 0.0。 */
    public static String formatDelta(float deltaKpa, int unit) {
        if (Float.isNaN(deltaKpa)) return "—";
        float abs = Math.abs(deltaKpa);
        switch (normalize(unit)) {
            case BAR:
                return String.format(Locale.US, "%.2f", abs / 100f);
            case PSI:
                return String.valueOf(Math.round(abs / KPA_PER_PSI));
            default:
                return String.valueOf(Math.round(abs));
        }
    }

    /** 带符号偏差，例如 +5 / -0.02；0 附近返回「0」。 */
    public static String signedDelta(float deltaKpa, int unit) {
        if (Float.isNaN(deltaKpa)) return "—";
        if (Math.abs(deltaKpa) < 0.5f) return "0";
        String sign = deltaKpa > 0 ? "+" : "-";
        return sign + formatDelta(deltaKpa, unit);
    }

    public static String withUnit(float kpa, int unit) {
        String v = format(kpa, unit);
        return "—".equals(v) ? v : v + " " + label(unit);
    }

    private TireUnit() {}
}
