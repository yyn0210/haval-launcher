package com.janeluo.launcher.widget;

import com.janeluo.launcher.data.VehicleState;

/**
 * 胎压判读模型（2026-11-10 重构，纯逻辑、无 Android 依赖）。
 *
 * 设计要点：
 * 1. 绝对门限 + 相对偏差双通道。整车 TPMS 只上报一个全局 warning 位（tirepress_warning），
 *    无法直接定位具体车轮；四轮都在 200–300 kPa 内时，用「与四轮均值的偏差」推断嫌疑轮，
 *    避免一告警就把四个轮子全染黄、反而失去定位能力。
 * 2. 无信号（NaN）与正常数据严格区分。离线轮不参与均值/压差，也不伪造 0。
 * 3. 告警分级：warn（检查）与 alert（立即处理）分开，卡片/详情共用同一套颜色语义。
 * 4. 阈值只在这里定义，UI 层不再各自硬编码 200/300。
 *
 * 单位：压力 kPa，温度 ℃，索引顺序 [左前, 右前, 左后, 右后]（与 VehicleState 一致）。
 */
public final class TireReading {
    // ---- 车轮状态 ----
    public static final int ST_OK = 0, ST_LOW = 1, ST_HIGH = 2, ST_HOT = 3, ST_OFFLINE = 4;
    // ---- 严重度 ----
    public static final int SEV_NONE = 0, SEV_WARN = 1, SEV_ALERT = 2;

    /** 正常胎压区间（kPa）。H6 冷态常用 230–250，这里取更宽的可用区间做「需要检查」门限。 */
    public static final float NORMAL_MIN_KPA = 200f, NORMAL_MAX_KPA = 300f;
    /** 严重告警区间：超出后不再依赖整车告警位，直接标红。 */
    public static final float ALERT_MIN_KPA = 180f, ALERT_MAX_KPA = 320f;
    /** 胎温门限（℃）：65 检查、80 告警。 */
    public static final float TEMP_WARN_C = 65f, TEMP_ALERT_C = 80f;
    /** 整车告警但四轮均正常时，判定「嫌疑轮」所需的相对均值偏差（kPa）。 */
    public static final float DEVIATION_KPA = 20f;
    /** 量程条显示范围（kPa）：比硬门限更宽，让超限时指针仍在条内可见。 */
    public static final float BAND_MIN_KPA = 150f, BAND_MAX_KPA = 350f;

    public static final String[] POSITION = {"左前", "右前", "左后", "右后"};

    /** 单轮快照（不可变）。 */
    public static final class Wheel {
        public final int index;
        public final float pressure;      // kPa，NaN=无信号
        public final float temp;          // ℃，NaN=无信号
        public final float deviation;     // 相对四轮均值（kPa），无信号时 NaN
        public final int state;           // ST_*
        public final int severity;        // SEV_*
        /** 整车告警位触发、且该轮相对均值明显偏离（无法由绝对门限解释）。 */
        public final boolean suspect;

        Wheel(int index, float pressure, float temp, float deviation,
              int state, int severity, boolean suspect) {
            this.index = index;
            this.pressure = pressure;
            this.temp = temp;
            this.deviation = deviation;
            this.state = state;
            this.severity = severity;
            this.suspect = suspect;
        }

        public boolean valid() { return !Float.isNaN(pressure); }

        public boolean alert() { return severity == SEV_ALERT; }

        /** 车轮名 + 状态短标签，如「左前偏低」。 */
        public String phrase() { return POSITION[index] + stateLabel(state); }
    }

    public final Wheel[] wheels = new Wheel[4];
    public final boolean pressureWarning, tempWarning;
    /** 有效压力读数的轮数（0–4）。 */
    public final int validCount;
    /** 有效胎温读数的轮数。 */
    public final int validTempCount;
    public final float meanKpa, minKpa, maxKpa, spreadKpa, meanTempC;
    public final int minIndex, maxIndex;
    /** 最高严重度（0/1/2），用于顶部状态灯。 */
    public final int overallSeverity;
    /** 顶部一句话结论：「左前偏低」「2 轮异常」「胎压告警」「四轮正常」… */
    public final String headline;
    /** 是否存在 alert 级车轮（驱动呼吸警示）。 */
    public final boolean anyAlert;
    /** 只有整车告警位、四轮读数均未越限：详情页需要明确说明。 */
    public final boolean systemWarningOnly;
    /** 最后一次收到有效胎压信号的时间（ms），0=未知。 */
    public final long updatedAt;

    public static TireReading from(VehicleState v) {
        return new TireReading(v);
    }

    private TireReading(VehicleState v) {
        pressureWarning = v != null && v.tirepress_warning;
        tempWarning = v != null && v.tiretemp_warning;
        updatedAt = v == null ? 0 : v.tire_updated_at;

        float[] p = new float[4];
        float[] t = new float[4];
        for (int i = 0; i < 4; i++) {
            p[i] = pressureAt(v, i);
            t[i] = tempAt(v, i);
        }

        int n = 0, nt = 0;
        float sum = 0f, sumT = 0f, min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        int minI = -1, maxI = -1;
        for (int i = 0; i < 4; i++) {
            if (!Float.isNaN(p[i])) {
                n++;
                sum += p[i];
                if (p[i] < min) { min = p[i]; minI = i; }
                if (p[i] > max) { max = p[i]; maxI = i; }
            }
            if (!Float.isNaN(t[i])) { nt++; sumT += t[i]; }
        }
        validCount = n;
        validTempCount = nt;
        meanKpa = n > 0 ? sum / n : Float.NaN;
        minKpa = n > 0 ? min : Float.NaN;
        maxKpa = n > 0 ? max : Float.NaN;
        spreadKpa = n > 1 ? max - min : Float.NaN;
        meanTempC = nt > 0 ? sumT / nt : Float.NaN;
        minIndex = minI;
        maxIndex = maxI;

        int alerts = 0, warns = 0;
        String alertFirst = null, warnFirst = null;

        // 相对偏差只在「四轮都有读数且绝对门限全部正常」时启用：
        // 已有一轮明显低压时，均值会被拖动，正常轮反而被误判为「偏高」。
        boolean allAbsoluteNormal = n == 4;
        for (int i = 0; i < 4; i++) {
            if (!Float.isNaN(p[i]) && (p[i] < NORMAL_MIN_KPA || p[i] > NORMAL_MAX_KPA)) {
                allAbsoluteNormal = false;
            }
            if (!Float.isNaN(t[i]) && t[i] >= TEMP_WARN_C) allAbsoluteNormal = false;
        }

        for (int i = 0; i < 4; i++) {
            float pi = p[i], ti = t[i];
            int state = ST_OK, sev = SEV_NONE;
            boolean suspect = false;

            if (Float.isNaN(pi)) {
                state = ST_OFFLINE;
                sev = SEV_WARN;
            } else if (pi < ALERT_MIN_KPA || pi > ALERT_MAX_KPA) {
                state = pi < ALERT_MIN_KPA ? ST_LOW : ST_HIGH;
                sev = SEV_ALERT;
            } else if (pi < NORMAL_MIN_KPA || pi > NORMAL_MAX_KPA) {
                state = pi < NORMAL_MIN_KPA ? ST_LOW : ST_HIGH;
                sev = SEV_WARN;
            } else if (!Float.isNaN(ti) && ti >= TEMP_ALERT_C) {
                state = ST_HOT;
                sev = SEV_ALERT;
            } else if (!Float.isNaN(ti) && ti >= TEMP_WARN_C) {
                state = ST_HOT;
                sev = SEV_WARN;
            } else if (pressureWarning && allAbsoluteNormal
                    && Math.abs(pi - meanKpa) >= DEVIATION_KPA) {
                state = pi < meanKpa ? ST_LOW : ST_HIGH;
                sev = SEV_WARN;
                suspect = true;
            }

            float dev = (Float.isNaN(pi) || n == 0) ? Float.NaN : pi - meanKpa;
            wheels[i] = new Wheel(i, pi, ti, dev, state, sev, suspect);

            if (sev == SEV_ALERT) {
                alerts++;
                if (alertFirst == null) alertFirst = wheels[i].phrase();
            } else if (sev == SEV_WARN) {
                warns++;
                if (warnFirst == null) warnFirst = wheels[i].phrase();
            }
        }

        anyAlert = alerts > 0;
        overallSeverity = alerts > 0 ? SEV_ALERT
                : (warns > 0 || pressureWarning || tempWarning) ? SEV_WARN : SEV_NONE;
        systemWarningOnly = (pressureWarning || tempWarning) && alerts == 0 && warns == 0
                && validCount > 0;

        String head;
        if (alerts == 1) head = alertFirst;
        else if (alerts > 1) head = alerts + " 轮异常";
        else if (validCount == 0) head = "等待胎压信号";
        else if (warns == 1) head = warnFirst;
        else if (warns > 1) head = warns + " 轮异常";
        else if (pressureWarning) head = "胎压告警";
        else if (tempWarning) head = "胎温告警";
        else if (validCount < 4) head = validCount + " 轮在线";
        else head = "四轮正常";
        headline = head;
    }

    private static float pressureAt(VehicleState v, int i) {
        if (v == null || v.tire_pressures == null || i >= v.tire_pressures.length) return Float.NaN;
        float p = v.tire_pressures[i];
        // 与 VehicleBridge 的有效范围一致（50–500 kPa）；NaN 保持 NaN
        return (p >= 50f && p <= 500f) ? p : Float.NaN;
    }

    private static float tempAt(VehicleState v, int i) {
        if (v == null || v.tire_temps == null || i >= v.tire_temps.length) return Float.NaN;
        return v.tire_temps[i];
    }

    public static String stateLabel(int state) {
        switch (state) {
            case ST_LOW: return "偏低";
            case ST_HIGH: return "偏高";
            case ST_HOT: return "胎温高";
            case ST_OFFLINE: return "无信号";
            default: return "正常";
        }
    }

    /** 量程条上的归一化位置（0–1）。 */
    public static float bandFraction(float kpa) {
        float f = (kpa - BAND_MIN_KPA) / (BAND_MAX_KPA - BAND_MIN_KPA);
        return Math.max(0f, Math.min(1f, f));
    }

    public static float normalStartFraction() {
        return bandFraction(NORMAL_MIN_KPA);
    }

    public static float normalEndFraction() {
        return bandFraction(NORMAL_MAX_KPA);
    }
}
