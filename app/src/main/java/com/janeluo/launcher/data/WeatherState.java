package com.janeluo.launcher.data;

import java.util.ArrayList;
import java.util.List;

/** 天气状态模型（WTH-02/03 WeatherBean/WeatherHourBean/RecentBean 字段语义）。 */
public class WeatherState {
    public boolean hasData;
    public String cityName = "";
    public int weather = -1;          // 现象码
    public String weatherTxt = "";
    public int currentTmp = 0;        // ℃
    public int maxTmp = 0, minTmp = 0;
    public String air = "";           // AQI 数值
    public String airQuality = "";    // 优/良/轻度污染…
    public String wind = "";
    public List<String> warnings = new ArrayList<>();
    public List<Hour> hours = new ArrayList<>();
    public List<Day> days = new ArrayList<>();

    /** 逐小时（WeatherHourBean） */
    public static class Hour {
        public int hour;
        public int weather = -1;
        public int tmp;
    }

    /** 多日（WeatherRecentBean$RecentBean） */
    public static class Day {
        public String day = "";       // "今天"/"周三"
        public int weather = -1;
        public int maxTmp, minTmp;
    }

    public void reset() {
        hasData = false; cityName = ""; weather = -1; weatherTxt = "";
        currentTmp = 0; maxTmp = 0; minTmp = 0; air = ""; airQuality = ""; wind = "";
        warnings.clear(); hours.clear(); days.clear();
    }
}
