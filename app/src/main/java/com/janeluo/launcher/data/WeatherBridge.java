package com.janeluo.launcher.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.data.adapter.V3WeatherClient;
import com.janeluo.launcher.util.L;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * 天气桥：adapter 键 weather.forecast.{current,future_day,future_hour}（WTH-04 备份源）
 * + V3 网关自取（WTH-05，实车 adapter 缺失时的主源），事件 2016/2017/2018 推送（WTH-01）；
 * 无数据 → 「暂无天气」占位，不伪造。最近一次成功响应缓存 2h，网络恢复前先显示真值。
 */
public class WeatherBridge {
    private static final String SP_CACHE = "weather.v3.cache";
    private static final String SP_CACHE_AT = "weather.v3.cache.at";
    private static final long CACHE_TTL_MS = 2 * 60 * 60 * 1000L;

    private final Context ctx;
    private final GwmAdapterClient client = GwmAdapterClient.getInstance();
    private final V3WeatherClient v3 = V3WeatherClient.get();
    protected volatile boolean demo;
    private volatile boolean wasDemo;
    private volatile boolean started;
    /** adapter 曾推送过有效天气：连通期间优先于网络源 */
    private volatile boolean adapterSeen;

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
        v3.setListener(new V3WeatherClient.Listener() {
            @Override public void onWeather(String json) { applyV3Weather(json, false); }
            @Override public void onError(String reason) { L.w("weather v3: " + reason); }
        });
        v3.start(ctx);
        applyCache();
        refresh();
    }

    public void setDemo(boolean d) {
        boolean leaving = wasDemo && !d;
        wasDemo = d;
        demo = d;
        if (d) fillDemo();
        else if (leaving) {
            if (!DataHub.get().weather.hasData) applyCache();
            refresh();
        }
    }

    public boolean realAvailable() {
        return !demo && DataHub.get().weather.hasData;
    }

    /** 数据探针：adapter 是否推过有效天气（区分 adapter 源 / V3 网络源）。 */
    public boolean adapterSourceSeen() { return adapterSeen; }

    /** 主动刷新（组件进入/失败重试）：adapter 有值用 adapter，否则走 V3 网络源 */
    public void refresh() {
        String cur = client.getData(K_CURRENT);
        if (cur != null) onWeather(K_CURRENT, cur);
        String day = client.getData(K_FUTURE_DAY);
        if (day != null) onWeather(K_FUTURE_DAY, day);
        String hour = client.getData(K_FUTURE_HOUR);
        if (hour != null) onWeather(K_FUTURE_HOUR, hour);
        if (demo) return;
        if (adapterSeen && client.isServiceConnected()) return;
        if (!DataHub.get().weather.hasData) applyCache();
        v3.fetch(true);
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
                    w.feelTmp = o.optInt("feelTmp", o.optInt("feelsLike",
                            o.optInt("feel", Integer.MIN_VALUE)));
                    w.maxTmp = o.optInt("maxTmp", 0);
                    w.minTmp = o.optInt("minTmp", 0);
                    w.air = o.optString("air", "");
                    w.airQuality = o.optString("airQuality", "");
                    w.wind = o.optString("wind", "");
                    w.humidity = o.optInt("humidity", -1);
                    w.visibility = o.optInt("visibility", o.optInt("vis", -1));
                    w.pressure = o.optInt("pressure", -1);
                    w.pop = o.optInt("pop", -1);
                    w.sunrise = o.optString("sunrise", "");
                    w.sunset = o.optString("sunset", "");
                    JSONArray warns = o.optJSONArray("warnings");
                    w.warnings.clear();
                    if (warns != null) for (int i = 0; i < warns.length(); i++) w.warnings.add(warns.optString(i));
                    adapterSeen = true;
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
                            hh.condTxt = h.optString("condTxt", "");
                            hh.tmp = h.optInt("tmp", 0);
                            hh.pop = h.optInt("pop", -1);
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
                            dd.condTxt = d.optString("condTxt", "");
                            dd.maxTmp = d.optInt("maxTmp", 0);
                            dd.minTmp = d.optInt("minTmp", 0);
                            dd.pop = d.optInt("pop", -1);
                            dd.sunrise = d.optString("sunrise", "");
                            dd.sunset = d.optString("sunset", "");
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

    // ================= V3 网络天气（实车主源） =================

    /** 解析 /cpsp/v1/weather/getWeather 响应（字段语义对齐 WeatherDataExt.kt toWeatherBean） */
    private void applyV3Weather(String json, boolean fromCache) {
        if (demo) return;
        if (adapterSeen && client.isServiceConnected()) return;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject data = root.optJSONObject("data");
            if (data == null) return;
            JSONObject now = data.optJSONObject("now");
            if (now == null) return;

            WeatherState w = DataHub.get().weather;
            JSONObject basic = data.optJSONObject("basic");
            if (basic != null) {
                // 原桌面 ClockWeatherWidget/灵控球大卡都用城市名（cname），区县名只作兜底
                String city = basic.optString("cname", "");
                if (city.isEmpty()) city = basic.optString("dcname", "");
                if (!city.isEmpty()) w.cityName = city;
            }
            w.weather = parseInt(now.optString("condCode", ""), -1);
            w.weatherTxt = now.optString("condTxt", "");
            w.currentTmp = parseInt(now.optString("temp", ""), 0);
            w.feelTmp = parseInt(now.optString("feel", ""), Integer.MIN_VALUE);
            w.air = now.optString("aqi", "");
            w.airQuality = now.optString("qlty", "");
            w.wind = buildWind(now.optString("windDir", ""), now.optString("windLevel", ""));
            w.humidity = parseInt(now.optString("humidity", ""), -1);
            w.visibility = parseInt(now.optString("vis", ""), -1);
            w.pressure = parseInt(now.optString("pressure", ""), -1);
            w.warnings.clear();
            JSONArray alarms = data.optJSONArray("alarm");
            if (alarms == null) alarms = data.optJSONArray("alarms");
            if (alarms != null) {
                for (int i = 0; i < alarms.length() && w.warnings.size() < 3; i++) {
                    JSONObject a = alarms.optJSONObject(i);
                    if (a == null) continue;
                    String t = a.optString("title", a.optString("txt",
                            a.optString("content", "")));
                    if (!t.isEmpty()) w.warnings.add(t);
                }
            }

            JSONArray daily = data.optJSONArray("daily");
            w.days.clear();
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            int todayIdx = -1;
            if (daily != null) {
                for (int i = 0; i < daily.length(); i++) {
                    JSONObject d = daily.optJSONObject(i);
                    if (d != null && today.equals(d.optString("date", ""))) { todayIdx = i; break; }
                }
            }
            // 网关 daily[0] 通常是昨天；找不到“今天”时沿用原桌面做法从 index 1 起取
            int dayStart = todayIdx >= 0 ? todayIdx : (daily != null && daily.length() > 1 ? 1 : 0);
            if (daily != null && dayStart < daily.length()) {
                JSONObject td = daily.optJSONObject(dayStart);
                if (td != null) {
                    w.pop = parseInt(td.optString("pop", ""), -1);
                    w.sunrise = td.optString("sr", "");
                    w.sunset = td.optString("ss", "");
                    if (w.humidity < 0) w.humidity = parseInt(td.optString("humidity", ""), -1);
                }
            }
            if (daily != null) {
                for (int i = dayStart; i < daily.length() && w.days.size() < 3; i++) {
                    JSONObject d = daily.optJSONObject(i);
                    if (d == null) continue;
                    WeatherState.Day dd = new WeatherState.Day();
                    int offset = i - dayStart;
                    dd.day = offset == 0 ? "今天" : offset == 1 ? "明天" : weekday(d.optString("date", ""));
                    dd.weather = parseInt(d.optString("condCodeD", ""), -1);
                    dd.condTxt = d.optString("condTxtD", "");
                    dd.maxTmp = parseInt(d.optString("tempMax", ""), 0);
                    dd.minTmp = parseInt(d.optString("tempMin", ""), 0);
                    dd.pop = parseInt(d.optString("pop", ""), -1);
                    dd.sunrise = d.optString("sr", "");
                    dd.sunset = d.optString("ss", "");
                    w.days.add(dd);
                }
            }
            if (!w.days.isEmpty()) {
                w.maxTmp = w.days.get(0).maxTmp;
                w.minTmp = w.days.get(0).minTmp;
            } else if (daily != null && daily.length() > 0) {
                JSONObject d = daily.optJSONObject(0);
                if (d != null) {
                    w.maxTmp = parseInt(d.optString("tempMax", ""), 0);
                    w.minTmp = parseInt(d.optString("tempMin", ""), 0);
                }
            }

            JSONArray hourly = data.optJSONArray("hourly");
            w.hours.clear();
            if (hourly != null) {
                for (int i = 0; i < hourly.length() && w.hours.size() < 12; i++) {
                    JSONObject h = hourly.optJSONObject(i);
                    if (h == null) continue;
                    WeatherState.Hour hh = new WeatherState.Hour();
                    hh.hour = parseHour(h.optString("time", ""));
                    hh.weather = parseInt(h.optString("condCode", ""), -1);
                    hh.condTxt = h.optString("condTxt", "");
                    hh.tmp = parseInt(h.optString("temp", ""), 0);
                    hh.pop = parseInt(h.optString("pop", ""), -1);
                    w.hours.add(hh);
                }
            }

            w.hasData = true;
            if (!fromCache) cache(json);
            EventCenter.sendEvent(EventConstant.WEATHER_INFO, w);
            EventCenter.sendEvent(EventConstant.WEATHER_HOUR, w);
            EventCenter.sendEvent(EventConstant.WEATHER_RECENT, w);
            L.i("weather v3 applied " + w.cityName + " " + w.weatherTxt + " " + w.currentTmp + "°");
        } catch (Throwable t) {
            L.e("WeatherBridge parse v3", t);
        }
    }

    private void cache(String json) {
        try {
            ctx.getSharedPreferences("h6_launcher_settings", Context.MODE_PRIVATE).edit()
                    .putString(SP_CACHE, json)
                    .putLong(SP_CACHE_AT, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {}
    }

    /** 启动/重试时先显示 2h 内的真值响应，避免等网络期间一直是「暂无天气」 */
    private void applyCache() {
        if (demo) return;
        if (DataHub.get().weather.hasData) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences("h6_launcher_settings", Context.MODE_PRIVATE);
            long at = sp.getLong(SP_CACHE_AT, 0);
            String json = sp.getString(SP_CACHE, null);
            if (json == null || System.currentTimeMillis() - at > CACHE_TTL_MS) return;
            applyV3Weather(json, true);
        } catch (Throwable t) {
            L.w("weather cache: " + t.getMessage());
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isEmpty() || "null".equals(s)) return def;
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    private static int parseHour(String time) {
        if (time == null) return 0;
        int sp = time.indexOf(' ');
        int colon = time.indexOf(':', sp >= 0 ? sp : 0);
        if (colon <= 0) return 0;
        int start = sp >= 0 ? sp + 1 : Math.max(0, colon - 2);
        try { return Integer.parseInt(time.substring(start, colon)); } catch (Throwable t) { return 0; }
    }

    private static String weekday(String date) {
        if (date == null || date.isEmpty()) return "";
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date);
            if (d == null) return date;
            Calendar c = Calendar.getInstance();
            c.setTime(d);
            String[] names = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
            return names[c.get(Calendar.DAY_OF_WEEK) - 1];
        } catch (Throwable t) {
            return date;
        }
    }

    private static String buildWind(String dir, String level) {
        String d = dir == null ? "" : dir.trim();
        String l = level == null ? "" : level.trim();
        if (l.isEmpty()) return d;
        String lv = l.endsWith("级") ? l : l + "级";
        return d.isEmpty() ? lv : d + " " + lv;
    }

    /** 演示数据（字段名/单位与 api-inventory 一致） */
    private void fillDemo() {
        WeatherState w = DataHub.get().weather;
        w.hasData = true;
        w.cityName = "保定";
        w.weather = 1; w.weatherTxt = "多云";
        w.currentTmp = 22; w.feelTmp = 21; w.maxTmp = 26; w.minTmp = 13;
        w.air = "58"; w.airQuality = "良"; w.wind = "西北风 2级";
        w.humidity = 56; w.visibility = 18; w.pressure = 1016; w.pop = 10;
        w.sunrise = "06:55"; w.sunset = "17:07";
        w.warnings.clear();
        w.hours.clear();
        int base = 22;
        for (int i = 0; i < 8; i++) {
            WeatherState.Hour h = new WeatherState.Hour();
            h.hour = (14 + i) % 24;
            h.weather = i < 3 ? 1 : 0;
            h.condTxt = h.weather == 0 ? "晴" : "多云";
            h.tmp = base - (i > 4 ? i - 4 : 0);
            h.pop = i < 3 ? 10 : 0;
            w.hours.add(h);
        }
        w.days.clear();
        String[][] ds = {{"今天", "1", "26", "13"}, {"明天", "0", "27", "14"}, {"周六", "2", "24", "12"}};
        String[] conds = {"多云", "晴", "阴"};
        int[] pops = {10, 0, 20};
        for (int i = 0; i < ds.length; i++) {
            String[] d = ds[i];
            WeatherState.Day dd = new WeatherState.Day();
            dd.day = d[0]; dd.weather = Integer.parseInt(d[1]);
            dd.condTxt = conds[i]; dd.pop = pops[i];
            dd.maxTmp = Integer.parseInt(d[2]); dd.minTmp = Integer.parseInt(d[3]);
            dd.sunrise = "06:55"; dd.sunset = "17:07";
            w.days.add(dd);
        }
        EventCenter.sendEvent(EventConstant.WEATHER_INFO, w);
        EventCenter.sendEvent(EventConstant.WEATHER_HOUR, w);
        EventCenter.sendEvent(EventConstant.WEATHER_RECENT, w);
    }
}
