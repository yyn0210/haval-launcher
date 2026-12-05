package com.janeluo.launcher.ui.ball;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.data.VehicleState;

/**
 * 悬浮球显示样式（2026-11-25）。
 *
 * 对齐灵控球 v9 设置项「悬浮球显示样式」的四项：
 * 指南针 / 海拔气压 / 车速 / 车外温度（string/ball_display_*）。
 * 数据源全部来自既有桥接：车速与车外温度走 VehicleBridge，方位/海拔/气压走 OffroadBridge。
 * 无效值统一输出「—」，不用 0 伪造。
 */
public enum BallStyle {
    COMPASS(0, "指南针"),
    PRESSURE(1, "海拔气压"),
    SPEED(2, "车速"),
    TEMPERATURE(3, "车外温度");

    public final int key;
    public final String label;

    BallStyle(int key, String label) {
        this.key = key;
        this.label = label;
    }

    public static BallStyle fromKey(int key) {
        for (BallStyle s : values()) if (s.key == key) return s;
        return SPEED;
    }

    public static String[] labels() {
        BallStyle[] all = values();
        String[] out = new String[all.length];
        for (int i = 0; i < all.length; i++) out[i] = all[i].label;
        return out;
    }

    public static int[] keys() {
        BallStyle[] all = values();
        int[] out = new int[all.length];
        for (int i = 0; i < all.length; i++) out[i] = all[i].key;
        return out;
    }

    /** 一次读数：大数值 + 小单位 + 可选副行（海拔气压样式的海拔）。 */
    public static final class Reading {
        public final String value;
        public final String unit;
        public final String sub;

        Reading(String value, String unit, String sub) {
            this.value = value;
            this.unit = unit == null ? "" : unit;
            this.sub = sub == null ? "" : sub;
        }

        public boolean hasSub() { return !sub.isEmpty(); }
    }

    private static final Reading EMPTY = new Reading("—", "", "");

    public Reading read() {
        switch (this) {
            case SPEED: {
                VehicleState v = DataHub.get().vehicle;
                if (!v.speedValid) return EMPTY;
                return new Reading(String.valueOf(v.vehicle_speed), "km/h", "");
            }
            case TEMPERATURE: {
                VehicleState v = DataHub.get().vehicle;
                if (!v.outsideTempValid) return EMPTY;
                return new Reading(String.valueOf(v.outside_temp), "℃", "");
            }
            case COMPASS: {
                OffroadState o = DataHub.get().offroad;
                if (!o.bearingValid) return EMPTY;
                float bearing = o.bearing % 360f;
                if (bearing < 0) bearing += 360f;
                int deg = Math.round(bearing) % 360;
                return new Reading(deg + "°", direction(deg), "");
            }
            case PRESSURE: {
                OffroadState o = DataHub.get().offroad;
                if (!o.baroValid && !o.altitudeValid) return EMPTY;
                String value = o.baroValid ? String.valueOf(o.baroHpa) : "—";
                String unit = o.baroValid ? "hPa" : "";
                String sub = o.altitudeValid ? "海拔 " + o.altitude + " m" : "海拔 —";
                return new Reading(value, unit, sub);
            }
            default:
                return EMPTY;
        }
    }

    /** 八方位汉字（0=北，顺时针每 45° 一档）。 */
    public static String direction(int deg) {
        int d = ((deg % 360) + 360) % 360;
        int idx = Math.round(d / 45f) % 8;
        switch (idx) {
            case 0: return "北";
            case 1: return "东北";
            case 2: return "东";
            case 3: return "东南";
            case 4: return "南";
            case 5: return "西南";
            case 6: return "西";
            default: return "西北";
        }
    }
}
