package com.janeluo.launcher.data;

import android.content.Context;

import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.util.L;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 天气桥：adapter 键 weather.forecast.{current,future_day,future_hour}（WTH-04 备份源），
 * 事件 2016/2017/2018 推送（WTH-01）；无数据 → 「暂无天气」占位，不伪造。
 * 真实路径可扩展：SmartRequestWeatherRouter 联网自取（WTH-05，需 INTERNET）。
 */
public class WeatherBridge {
    private final Context ctx;
    private final GwmAdapterClient client = GwmAdapterClient.getInstance();
    protected volatile boolean demo;
    private volatile boolean started;

    public static final String K_CURRENT = "weather.forecast.current";
    public static final String K_FUTURE_DAY = "weather.forecast.future_day";
    public static final String K_FUTURE_HOUR = "weather.forecast.future_hour";

    public WeatherBridge(Context c) { ctx = c.getApplicationContext(); }

    public void start() {
        if (started) return;
        started = true;
        client.registerDataChangeListener(new String[]{K_CURRENT, K_FUTURE_DAY, K_FUTURE_HOUR},
                new GwmAdapterClient.DataChangeListener() {
                    @Override public void onChanged(String key, String value) { onWeather(key, value); }
                    @Override public void onChanged(String key, String value, android.os.Bundle b) { onWeather(key, value); }
                });
        refresh();
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) fillDemo();
    }

    public boolean realAvailable() {
        return !DataHub.get().weather.hasData == false && !demo && hasReal();
    }

    private boolean hasReal() { return client.isServiceConnected() && client.getData(K_CURRENT) != null; }

    /** 主动刷新（组件进入/失败重试） */
    public void refresh() {
        String cur = client.getData(K_CURRENT);
        if (cur != null) onWeather(K_CURRENT, cur);
        String day = client.getData(K_FUTURE_DAY);
        if (day != null) onWeather(K_FUTURE_DAY, day);
        String hour = client.getData(K_FUTURE_HOUR);
        if (hour != null) onWeather(K_FUTURE_HOUR, hour);
    }

    protected void onWeather(String key, String value) {
        if (key == null || value == null || value.isEmpty()) return;
        WeatherState w = DataHub.get().weather;
        try {
            JSONObject o = new JSONObject(value);
            switch (key) {
                case K_CURRENT:
                    w.hasData = true;
                    w.cityName = o.optString("cityName", "");
                    w.weather = o.optInt("weather", -1);
                    w.weatherTxt = o.optString("weatherTxt", "");
                    w.currentTmp = o.optInt("currentTmp", 0);
                    w.maxTmp = o.optInt("maxTmp", 0);
                    w.minTmp = o.optInt("minTmp", 0);
                    w.air = o.optString("air", "");
                    w.airQuality = o.optString("airQuality", "");
                    w.wind = o.optString("wind", "");
                    JSONArray warns = o.optJSONArray("warnings");
                    w.warnings.clear();
                    if (warns != null) for (int i = 0; i < warns.length(); i++) w.warnings.add(warns.optString(i));
                    EventCenter.sendEvent(EventConstant.WEATHER_INFO, w);
                    break;
                case K_FUTURE_HOUR:
                    JSONArray hours = o.optJSONArray("hours");
                    w.hours.clear();
                    if (hours != null) {
                        for (int i = 0; i < hours.length() && i < 12; i++) {
                            JSONObject h = hours.optJSONObject(i);
                            WeatherState.Hour hh = new WeatherState.Hour();
                            hh.hour = h.optInt("hour", 0);
                            hh.weather = h.optInt("weather", -1);
                            hh.tmp = h.optInt("tmp", 0);
                            w.hours.add(hh);
                        }
                    }
                    EventCenter.sendEvent(EventConstant.WEATHER_HOUR, w);
                    break;
                case K_FUTURE_DAY:
                    JSONArray days = o.optJSONArray("days");
                    w.days.clear();
                    if (days != null) {
                        for (int i = 0; i < days.length() && i < 3; i++) {
                            JSONObject d = days.optJSONObject(i);
                            WeatherState.Day dd = new WeatherState.Day();
                            dd.day = d.optString("day", "");
                            dd.weather = d.optInt("weather", -1);
                            dd.maxTmp = d.optInt("maxTmp", 0);
                            dd.minTmp = d.optInt("minTmp", 0);
                            w.days.add(dd);
                        }
                    }
                    EventCenter.sendEvent(EventConstant.WEATHER_RECENT, w);
                    break;
                default: break;
            }
        } catch (Throwable t) {
            L.e("WeatherBridge parse " + key, t);
        }
    }

    /** 演示数据（字段名/单位与 api-inventory 一致） */
    private void fillDemo() {
        WeatherState w = DataHub.get().weather;
        w.hasData = true;
        w.cityName = "保定";
        w.weather = 1; w.weatherTxt = "多云";
        w.currentTmp = 22; w.maxTmp = 26; w.minTmp = 13;
        w.air = "58"; w.airQuality = "良"; w.wind = "西北风 2级";
        w.warnings.clear();
        w.hours.clear();
        int base = 22;
        for (int i = 0; i < 8; i++) {
            WeatherState.Hour h = new WeatherState.Hour();
            h.hour = (14 + i) % 24;
            h.weather = i < 3 ? 1 : 0;
            h.tmp = base - (i > 4 ? i - 4 : 0);
            w.hours.add(h);
        }
        w.days.clear();
        String[][] ds = {{"今天", "1", "26", "13"}, {"明天", "0", "27", "14"}, {"周六", "2", "24", "12"}};
        for (String[] d : ds) {
            WeatherState.Day dd = new WeatherState.Day();
            dd.day = d[0]; dd.weather = Integer.parseInt(d[1]);
            dd.maxTmp = Integer.parseInt(d[2]); dd.minTmp = Integer.parseInt(d[3]);
            w.days.add(dd);
        }
        EventCenter.sendEvent(EventConstant.WEATHER_INFO, w);
        EventCenter.sendEvent(EventConstant.WEATHER_HOUR, w);
        EventCenter.sendEvent(EventConstant.WEATHER_RECENT, w);
    }
}
