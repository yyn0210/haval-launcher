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
    public int feelTmp = Integer.MIN_VALUE; // 体感 ℃（数据源没有时为 MIN_VALUE）
    public int maxTmp = 0, minTmp = 0;
    public String air = "";           // AQI 数值
    public String airQuality = "";    // 优/良/轻度污染…
    public String wind = "";
    public int humidity = -1;         // %
    public int visibility = -1;       // km
    public int pressure = -1;         // hPa
    public int pop = -1;              // 今日降水概率 %
    public String sunrise = "";
    public String sunset = "";
    public List<String> warnings = new ArrayList<>();
    public List<Hour> hours = new ArrayList<>();
    public List<Day> days = new ArrayList<>();

    /** 逐小时（WeatherHourBean） */
    public static class Hour {
        public int hour;
        public int weather = -1;
        public String condTxt = "";
        public int tmp;
        public int pop = -1;
    }

    /** 多日（WeatherRecentBean$RecentBean） */
    public static class Day {
        public String day = "";       // "今天"/"周三"
        public int weather = -1;
        public String condTxt = "";
        public int maxTmp, minTmp;
        public int pop = -1;
        public String sunrise = "";
        public String sunset = "";
    }

    public void reset() {
        hasData = false; cityName = ""; weather = -1; weatherTxt = "";
        currentTmp = 0; feelTmp = Integer.MIN_VALUE; maxTmp = 0; minTmp = 0;
        air = ""; airQuality = ""; wind = ""; humidity = -1; visibility = -1;
        pressure = -1; pop = -1; sunrise = ""; sunset = "";
        warnings.clear(); hours.clear(); days.clear();
    }
}
