package com.janeluo.launcher.probe;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;

import com.janeluo.launcher.data.ConnectivityState;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.NaviBridge;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.data.OffroadState;
import com.janeluo.launcher.data.VehicleState;
import com.janeluo.launcher.data.WeatherState;
import com.janeluo.launcher.data.adapter.AdbWifiClient;
import com.janeluo.launcher.data.adapter.AmapMapClient;
import com.janeluo.launcher.data.adapter.AptivFunctionClient;
import com.janeluo.launcher.data.adapter.AptivHvacClient;
import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.data.adapter.V3WeatherClient;
import com.janeluo.launcher.service.MediaNotificationListener;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.NetInfo;
import com.janeluo.launcher.util.ProbeLog;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 数据探针报告：把实车联调需要核对的东西一次性收齐——
 * 设备/版本、通道可用性、权限、网络、七大状态模型、adapter 原始键值、
 * Aptiv function 原始值/state、最近事件与日志。
 *
 * 输出两种形态，供面板预览与手机扫码下载：
 *  - toText(): 稳定 key=value 文本，便于 grep / 贴回对话；
 *  - toJson(): 同源数据，便于脚本解析。
 *
 * 状态读取统一回主线程执行（HTTP 线程调用时 post + 等待），避免遍历
 * MediaState.sessions 等可变集合时与 UI 更新竞争。
 */
public final class ProbeReport {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US);

    public static final class Report {
        public final String generated;
        public final long generatedAt;
        private final List<Section> sections;

        Report(String generated, long at, List<Section> sections) {
            this.generated = generated;
            this.generatedAt = at;
            this.sections = sections;
        }

        public String toText() {
            StringBuilder sb = new StringBuilder(24576);
            sb.append("H6 LAUNCHER PROBE REPORT\n");
            sb.append("generated=").append(generated).append("\n");
            for (Section s : sections) {
                sb.append('\n').append('[').append(s.name).append("]\n");
                for (Map.Entry<String, Object> e : s.values.entrySet()) {
                    sb.append(e.getKey()).append('=').append(textValue(e.getValue())).append('\n');
                }
            }
            return sb.toString();
        }

        /** 取某区块的字段文本（供下载页展示版本/通道摘要）。 */
        public String value(String section, String key) {
            for (Section s : sections) {
                if (!s.name.equals(section)) continue;
                Object v = s.values.get(key);
                return v == null ? "" : textValue(v);
            }
            return "";
        }

        public String toJson() {
            StringBuilder sb = new StringBuilder(32768);
            sb.append('{');
            sb.append("\"generated\":\"").append(esc(generated)).append('"');
            sb.append(",\"generated_at\":").append(generatedAt);
            for (Section s : sections) {
                sb.append(",\"").append(esc(s.name)).append("\":{");
                boolean first = true;
                for (Map.Entry<String, Object> e : s.values.entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    sb.append('"').append(esc(e.getKey())).append("\":");
                    jsonValue(sb, e.getValue());
                }
                sb.append('}');
            }
            sb.append('}');
            return sb.toString();
        }
    }

    private static final class Section {
        final String name;
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();

        Section(String name) { this.name = name; }

        Section put(String key, Object value) {
            values.put(key, value);
            return this;
        }
    }

    private interface Block { void fill(Section s); }

    public static Report capture(Context ctx) {
        if (Looper.myLooper() == Looper.getMainLooper()) return captureNow(ctx);
        final Report[] holder = new Report[1];
        final CountDownLatch latch = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                holder[0] = captureNow(ctx);
            } catch (Throwable t) {
                L.e("probe capture", t);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(2500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (holder[0] != null) return holder[0];
        // 主线程极端卡顿时仍返回可用报告：字段级读取，宁可个别集合不一致
        return captureNow(ctx);
    }

    private static Report captureNow(Context ctx) {
        Context app = ctx.getApplicationContext();
        long now = System.currentTimeMillis();
        String generated;
        synchronized (TIME) { generated = TIME.format(new Date(now)); }
        List<Section> list = new ArrayList<>();
        add(list, "meta", s -> fillMeta(s, app, generated));
        add(list, "channels", s -> fillChannels(s, app));
        add(list, "permissions", s -> fillPermissions(s, app));
        add(list, "network", s -> fillNetwork(s, app));
        add(list, "settings", s -> fillSettings(s, app));
        add(list, "vehicle", ProbeReport::fillVehicle);
        add(list, "hvac", ProbeReport::fillHvac);
        add(list, "media", ProbeReport::fillMedia);
        add(list, "navi", ProbeReport::fillNavi);
        add(list, "weather", ProbeReport::fillWeather);
        add(list, "offroad", ProbeReport::fillOffroad);
        add(list, "connectivity", ProbeReport::fillConnectivity);
        add(list, "adapter_raw", ProbeReport::fillAdapterRaw);
        add(list, "aptiv_raw", ProbeReport::fillAptivRaw);
        add(list, "aptiv_hvac_raw", ProbeReport::fillAptivHvacRaw);
        add(list, "weather_v3", ProbeReport::fillWeatherV3);
        add(list, "recent_events", ProbeReport::fillRecentEvents);
        add(list, "recent_logs", ProbeReport::fillRecentLogs);
        return new Report(generated, now, list);
    }

    private static void add(List<Section> list, String name, Block block) {
        Section s = new Section(name);
        try {
            block.fill(s);
        } catch (Throwable t) {
            s.put("error", t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        list.add(s);
    }

    // ---------------- 各区块 ----------------

    private static void fillMeta(Section s, Context app, String generated) {
        s.put("generated", generated);
        s.put("uptime_ms", SystemClock.elapsedRealtime());
        s.put("wall_time_ms", System.currentTimeMillis());
        s.put("package", app.getPackageName());
        try {
            PackageManager pm = app.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(app.getPackageName(), 0);
            ApplicationInfo ai = app.getApplicationInfo();
            s.put("version_name", pi.versionName == null ? "" : pi.versionName);
            s.put("version_code", pi.versionCode);
            s.put("build_type", (ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 ? "debug" : "release");
            s.put("first_install_ms", pi.firstInstallTime);
            s.put("last_update_ms", pi.lastUpdateTime);
        } catch (Throwable t) {
            s.put("version_error", t.getClass().getSimpleName());
        }
        s.put("device_brand", Build.BRAND);
        s.put("device_manufacturer", Build.MANUFACTURER);
        s.put("device_model", Build.MODEL);
        s.put("device_name", Build.DEVICE);
        s.put("device_product", Build.PRODUCT);
        s.put("device_hardware", Build.HARDWARE);
        s.put("build_id", Build.ID);
        s.put("build_display", Build.DISPLAY);
        s.put("build_fingerprint", Build.FINGERPRINT);
        s.put("android_release", Build.VERSION.RELEASE);
        s.put("sdk", Build.VERSION.SDK_INT);
        s.put("security_patch", Build.VERSION.SECURITY_PATCH);
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        s.put("display_px", dm.widthPixels + "x" + dm.heightPixels);
        s.put("density_dpi", dm.densityDpi);
        s.put("density", dm.density);
        s.put("font_scale", dm.scaledDensity / Math.max(0.01f, dm.density));
        s.put("design_scale", Ui.scale);
        s.put("locale", Locale.getDefault().toString());
        s.put("timezone", TimeZone.getDefault().getID());
        s.put("theme_override", Theme.override());
        s.put("theme_dark", Theme.isDark());
        s.put("default_home", isDefaultHome(app));
        s.put("notification_listener_enabled", isNotificationListenerEnabled(app));
        s.put("notification_listener_connected", MediaNotificationListener.connected);
    }

    private static void fillChannels(Section s, Context app) {
        DataHub hub = DataHub.get();
        s.put("demo_mode", hub.demoMode());
        s.put("demo_active", hub.demoActive());
        s.put("car_available", hub.carAvailable());
        s.put("driving_locked", hub.drivingLocked());
        s.put("adapter_connected", GwmAdapterClient.getInstance().isServiceConnected());
        s.put("adapter_active_server", GwmAdapterClient.getInstance().activeServer());
        s.put("aptiv_function_available", AptivFunctionClient.get().available());
        s.put("aptiv_hvac_available", AptivHvacClient.get().available());
        s.put("amap_map_available", AmapMapClient.get().available());
        s.put("amap_map_service_present", AmapMapClient.get().servicePresent());
        s.put("media_real_available", hub.media().realAvailable());
        s.put("media_access_denied", hub.media.accessDenied);
        s.put("media_access_mode", hub.media().accessMode());
        s.put("vehicle_real_available", hub.vehicle().realAvailable());
        s.put("hvac_real_available", hub.hvac().realAvailable());
        s.put("weather_real_available", hub.weather().realAvailable());
        s.put("weather_adapter_source_seen", hub.weather().adapterSourceSeen());
        s.put("navi_real_available", hub.navi().realAvailable());
        s.put("offroad_real_available", hub.offroad().realAvailable());
        s.put("nls_enabled", isNotificationListenerEnabled(app));
        s.put("nls_connected", MediaNotificationListener.connected);
        s.put("adb_wifi_supported", AdbWifiClient.available());
        s.put("adb_wifi_configured", AdbWifiClient.configured());
        s.put("adb_wifi_port", AdbWifiClient.PORT);
        s.put("aptiv_watched_functions",
                joinIds(AptivFunctionClient.get().watchedFunctionIds()));
    }

    private static void fillPermissions(Section s, Context app) {
        String[] perms = {
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.ACCESS_WIFI_STATE",
                "android.permission.CHANGE_WIFI_STATE",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.READ_PHONE_STATE",
                "android.permission.READ_PRIVILEGED_PHONE_STATE",
                "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.WRITE_EXTERNAL_STORAGE",
                "android.permission.SET_WALLPAPER",
                "android.permission.MEDIA_CONTENT_CONTROL",
                "android.permission.QUERY_ALL_PACKAGES",
                "android.permission.INJECT_EVENTS",
                "android.permission.STATUS_BAR_SERVICE",
                "android.permission.INTERNAL_SYSTEM_WINDOW",
                "android.permission.SET_PREFERRED_APPLICATIONS",
                "android.permission.WRITE_SECURE_SETTINGS",
                "android.permission.BLUETOOTH",
                "android.permission.BLUETOOTH_ADMIN",
                "android.permission.VIBRATE",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.FOREGROUND_SERVICE",
                "android.car.permission.CAR_VENDOR_EXTENSION",
                "android.car.permission.CONTROL_CAR_CLIMATE",
                "android.car.permission.CAR_EXTERIOR_ENVIRONMENT",
                "android.car.permission.CAR_POWERTRAIN",
                "com.gwm.android.adapter.permission.GET_DATA",
                "com.gwm.android.adapter.permission.SET_DATA",
        };
        for (String p : perms) {
            String label = p.replace("android.permission.", "android.")
                    .replace("android.car.permission.", "car.")
                    .replace("com.gwm.android.adapter.permission.", "gwm_adapter.");
            s.put(label, checkPerm(app, p));
        }
    }

    private static void fillNetwork(Section s, Context app) {
        s.put("ipv4_interfaces", NetInfo.ipv4Interfaces());
        s.put("ipv4_preferred", NetInfo.preferredIpv4());
        WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            s.put("wifi_manager", "null");
            return;
        }
        s.put("wifi_enabled", wm.isWifiEnabled());
        s.put("wifi_state", wm.getWifiState());
        s.put("hotspot_enabled", wifiApEnabled(wm));
        try {
            WifiInfo info = wm.getConnectionInfo();
            if (info != null) {
                s.put("wifi_ssid", info.getSSID());
                s.put("wifi_bssid", info.getBSSID());
                s.put("wifi_rssi", info.getRssi());
                s.put("wifi_link_speed_mbps", info.getLinkSpeed());
                s.put("wifi_frequency_mhz", info.getFrequency());
                int ip = info.getIpAddress();
                s.put("wifi_ip", (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "."
                        + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF));
            }
        } catch (Throwable t) {
            s.put("wifi_info_error", t.getClass().getSimpleName());
        }
    }

    private static void fillSettings(Section s, Context app) {
        DataHub hub = DataHub.get();
        s.put("pull_system_panel", hub.pullSystemPanel());
        s.put("demo_mode", hub.demoMode());
        s.put("theme_override", Theme.override());
        try {
            s.put("time_12_24", Settings.System.getString(app.getContentResolver(), "time_12_24"));
            s.put("home_widget_hvac_create",
                    Settings.System.getString(app.getContentResolver(), "home_widget_hvac_create"));
            s.put("hvac_guard_installed",
                    com.janeluo.launcher.data.HvacWidgetBridge.guardInstalled(app));
            s.put("hvac_guard_ok",
                    com.janeluo.launcher.data.HvacWidgetBridge.lastOk());
            s.put("hvac_guard_path",
                    com.janeluo.launcher.data.HvacWidgetBridge.lastPath());
            s.put("hvac_guard_last_value",
                    com.janeluo.launcher.data.HvacWidgetBridge.lastValue());
            s.put("screen_brightness",
                    Settings.System.getInt(app.getContentResolver(), "screen_brightness", -1));
        } catch (Throwable t) {
            s.put("settings_error", t.getClass().getSimpleName());
        }
        s.put("adb_tcp_port", GwmAdapterClient.sysProp("service.adb.tcp.port", ""));
        s.put("amap_map_running", AmapMapClient.get().isMapRunning());
        s.put("amap_foreground", AmapMapClient.get().isForeground());
        s.put("amap_surface_attached", AmapMapClient.get().surfaceAttached());
        s.put("amap_frames", AmapMapClient.get().frameCount());
        s.put("amap_last_frame_age_ms", AmapMapClient.get().lastFrameAgeMs());
        s.put("amap_stall_recoveries", AmapMapClient.get().stallRecoveries());
        s.put("wifi_adb_configured", AdbWifiClient.configured());
    }

    private static void fillVehicle(Section s) {        VehicleState v = DataHub.get().vehicle;
        s.put("hasData", v.hasData);
        s.put("vehicle_speed_kmh", v.vehicle_speed);
        s.put("gear_status", v.gear_status);
        s.put("gear_valid", v.gearValid);
        s.put("power_mode", v.power_mode);
        s.put("remain_odometer_km", v.remain_odometer);
        s.put("remain_valid", v.remainValid);
        s.put("ev_remain_odometer_km", v.electric_mode_remain_odometer);
        s.put("ev_range_valid", v.evRangeValid);
        s.put("fuel_remain_odometer_km", v.fuel_mode_remain_odometer);
        s.put("fuel_range_valid", v.fuelRangeValid);
        s.put("soc_percent", v.cur_battery_power_percentage);
        s.put("soc_valid", v.socValid);
        s.put("total_odometer_km", v.total_odometer);
        s.put("total_odo_valid", v.totalOdoValid);
        s.put("journey_odometer_km_x10", v.cur_journey_odometer);
        s.put("journey_valid", v.journeyValid);
        s.put("avg_fuel_l_per_100km", v.avg_fuel_hundred_km_consumption);
        s.put("avg_fuel_valid", v.avgFuelValid);
        s.put("avg_ev_kwh_per_100km", v.avg_ev_hundred_km_consumption);
        s.put("remain_fuel_percent", v.remain_fuel_percentage);
        s.put("outside_temp_c", v.outside_temp);
        s.put("outside_temp_valid", v.outsideTempValid);
        s.put("bt_connected", v.bt_connected);
        s.put("bt_device_name", v.bt_device_name);
        s.put("low_beam_known", v.lowBeamKnown);
        s.put("low_beam_on", v.lowBeamOn);
        s.put("night_known", v.nightKnown);
        s.put("night_on", v.nightOn);
        s.put("has_tire", v.hasTire);
        s.put("has_tire_data", v.hasTireData);
        s.put("tire_pressures_kpa", v.tire_pressures);
        s.put("tire_temps_c", v.tire_temps);
        s.put("tire_pressure_warning", v.tirepress_warning);
        s.put("tire_temp_warning", v.tiretemp_warning);
        s.put("tire_updated_at_ms", v.tire_updated_at);
        s.put("tire_age_s", v.tire_updated_at <= 0 ? -1
                : Math.max(0, (SystemClock.elapsedRealtime() - v.tire_updated_at) / 1000));
    }

    private static void fillHvac(Section s) {
        HvacState h = DataHub.get().hvac;
        s.put("supported", h.supported);
        s.put("hvac_on", h.hvacOn);
        s.put("ac_on", h.acOn);
        s.put("auto_mode", h.autoMode);
        s.put("driver_temp_c", h.driverTemp);
        s.put("passenger_temp_c", h.passTemp);
        s.put("dual_sync", h.dualSync);
        s.put("fan_speed", h.fanSpeed);
        s.put("front_defrost", h.frontDefrost);
        s.put("rear_defrost", h.rearDefrost);
        s.put("seat_heat_driver", h.seatHeatDriver);
        s.put("seat_heat_passenger", h.seatHeatPass);
        s.put("seat_vent_driver", h.seatVentDriver);
        s.put("seat_vent_passenger", h.seatVentPass);
        s.put("cycle", h.cycle);
        s.put("pending_key", h.pendingKey == null ? "" : h.pendingKey);
        s.put("pending_age_ms", h.pendingSinceMs <= 0 ? -1
                : Math.max(0, SystemClock.elapsedRealtime() - h.pendingSinceMs));
    }

    private static void fillMedia(Section s) {
        MediaState m = DataHub.get().media;
        s.put("hasData", m.hasData);
        s.put("playing", m.playing);
        s.put("buffering", m.buffering);
        s.put("error", m.error);
        s.put("error_message", m.errorMessage);
        s.put("name", m.name);
        s.put("singer", m.singer);
        s.put("album", m.album);
        s.put("source_type", m.sourceType);
        s.put("source_name", m.sourceName);
        s.put("source_pkg", m.sourcePkg);
        s.put("duration_ms", m.duration);
        s.put("progress_ms", m.progress);
        s.put("buffered_ms", m.buffered);
        s.put("seekable", m.seekable);
        s.put("is_radio", m.isRadio);
        s.put("lrc_line", m.lrcLine);
        s.put("can_play", m.canPlay);
        s.put("can_pause", m.canPause);
        s.put("can_prev", m.canPrev);
        s.put("can_next", m.canNext);
        s.put("cover_path", m.coverPath);
        s.put("cover_key", m.coverKey);
        s.put("cover_is_icon", m.coverIsIcon);
        s.put("cover_size", m.cover == null ? "null"
                : m.cover.getWidth() + "x" + m.cover.getHeight());
        s.put("app_icon_size", m.appIcon == null ? "null"
                : m.appIcon.getWidth() + "x" + m.appIcon.getHeight());
        s.put("palette", String.format(Locale.US, "#%08X", m.palette));
        s.put("sources_count", m.sources.size());
        for (int i = 0; i < m.sources.size(); i++) {
            MediaState.MediaSource src = m.sources.get(i);
            s.put("source_" + i, src.mediaType + "|" + src.name + "|" + src.pkg);
        }
        s.put("sessions_count", m.sessions.size());
        for (int i = 0; i < m.sessions.size(); i++) {
            MediaState.SessionInfo si = m.sessions.get(i);
            s.put("session_" + i, si.pkg + "|" + si.appName + "|" + si.title + "|"
                    + si.artist + "|playing=" + si.playing + "|current=" + si.current);
        }
    }

    private static void fillNavi(Section s) {
        NaviState n = DataHub.get().navi;
        s.put("navigating", n.navigating);
        // 失鲜降级（PRODUCT-23）：navigating 仍为真但引导数据静默过久，UI 不展示旧读数
        s.put("guidance_stale", n.guidanceStale);
        NaviBridge bridge = DataHub.get().navi();
        s.put("guidance_age_ms", bridge == null ? -1L : bridge.guidanceAgeMs());
        s.put("turn_type", n.turnType);
        s.put("turn_bitmap", n.turnBitmap == null ? "null"
                : n.turnBitmap.getWidth() + "x" + n.turnBitmap.getHeight());
        s.put("next_route_name", n.nextRouteName);
        s.put("residue_distance", n.residueDistance);
        s.put("remain_distance", n.remainDistance);
        s.put("arrive_time", n.arriveTime);
        s.put("altitude", n.altitude);
        s.put("home_address", n.homeAddress);
        s.put("company_address", n.companyAddress);
        s.put("has_home", n.hasHome);
        s.put("has_company", n.hasCompany);
    }

    private static void fillWeather(Section s) {
        WeatherState w = DataHub.get().weather;
        s.put("hasData", w.hasData);
        s.put("city", w.cityName);
        s.put("weather_code", w.weather);
        s.put("weather_text", w.weatherTxt);
        s.put("current_temp_c", w.currentTmp);
        s.put("feel_temp_c", w.feelTmp == Integer.MIN_VALUE ? "MIN" : w.feelTmp);
        s.put("max_temp_c", w.maxTmp);
        s.put("min_temp_c", w.minTmp);
        s.put("air", w.air);
        s.put("air_quality", w.airQuality);
        s.put("wind", w.wind);
        s.put("humidity_percent", w.humidity);
        s.put("visibility_km", w.visibility);
        s.put("pressure_hpa", w.pressure);
        s.put("pop_percent", w.pop);
        s.put("sunrise", w.sunrise);
        s.put("sunset", w.sunset);
        s.put("warnings", w.warnings);
        s.put("hours_count", w.hours.size());
        for (int i = 0; i < w.hours.size(); i++) {
            WeatherState.Hour h = w.hours.get(i);
            s.put("hour_" + i, h.hour + "|" + h.weather + "|" + h.condTxt
                    + "|" + h.tmp + "|pop=" + h.pop);
        }
        s.put("days_count", w.days.size());
        for (int i = 0; i < w.days.size(); i++) {
            WeatherState.Day d = w.days.get(i);
            s.put("day_" + i, d.day + "|" + d.weather + "|" + d.condTxt
                    + "|" + d.minTmp + "~" + d.maxTmp + "|pop=" + d.pop);
        }
    }

    private static void fillOffroad(Section s) {
        OffroadState o = DataHub.get().offroad;
        s.put("hasData", o.hasData);
        s.put("available", o.available);
        s.put("slope_valid", o.slopeValid);
        s.put("slope_deg", o.slope);
        s.put("roll_valid", o.rollValid);
        s.put("roll_deg", o.roll);
        s.put("bearing_valid", o.bearingValid);
        s.put("bearing_deg", o.bearing);
        s.put("altitude_valid", o.altitudeValid);
        s.put("altitude_m", o.altitude);
        s.put("baro_valid", o.baroValid);
        s.put("baro_hpa", o.baroHpa);
        s.put("driving_mode_valid", o.drivingModeValid);
        s.put("driving_mode", o.drivingMode);
        s.put("driving_mode_label", OffroadState.driveModeLabel(o.drivingMode));
        s.put("driving_mode_option", o.drivingModeOption);
        s.put("engine_torque_valid", o.engineTorqueValid);
        s.put("engine_torque_nm", o.engineTorqueNm);
        s.put("estimated_torque_valid", o.estimatedTorqueValid);
        s.put("estimated_torque_pct", o.estimatedTorquePct);
        s.put("engine_rpm_valid", o.engineRpmValid);
        s.put("engine_rpm", o.engineRpm);
        s.put("front_axle_torque_valid", o.frontAxleTorqueValid);
        s.put("front_axle_torque_pct", o.frontAxleTorque);
        s.put("rear_axle_torque_valid", o.rearAxleTorqueValid);
        s.put("rear_axle_torque_pct", o.rearAxleTorque);
        s.put("torque_valid", o.torqueValid);
        s.put("torque_source", OffroadState.torqueSourceLabel(o));
        s.put("torque_unit", o.torqueUnit);
        s.put("torque_value", o.torqueValue);
        s.put("torque_fraction", o.torqueFraction);
    }

    private static void fillConnectivity(Section s) {
        ConnectivityState c = DataHub.get().connectivity;
        s.put("wifi_enabled", c.wifiEnabled);
        s.put("wifi_connected", c.wifiConnected);
        s.put("wifi_level", c.wifiLevel);
        s.put("bt_enabled", c.btEnabled);
        s.put("bt_connected", c.btConnected);
        s.put("bt_phone_connected", c.btPhoneConnected);
        s.put("bt_device_name", c.btDeviceName);
        s.put("mobile_available", c.mobileAvailable);
        s.put("mobile_registered", c.mobileRegistered);
        s.put("mobile_level", c.mobileLevel);
        s.put("mobile_type", c.mobileType);
    }

    private static void fillAdapterRaw(Section s) {
        Map<String, String> raw = GwmAdapterClient.rawKeyValues();
        s.put("keys_count", raw.size());
        for (Map.Entry<String, String> e : raw.entrySet()) {
            s.put(e.getKey(), e.getValue());
        }
    }

    private static void fillAptivRaw(Section s) {
        Map<Integer, int[]> raw = AptivFunctionClient.get().rawFunctionSnapshot();
        s.put("functions_count", raw.size());
        for (Map.Entry<Integer, int[]> e : raw.entrySet()) {
            int[] v = e.getValue();
            int state = v[1] == Integer.MIN_VALUE ? -1 : v[1] >> 4;
            int reason = v[1] == Integer.MIN_VALUE ? -1 : v[1] & 0xF;
            s.put("fn_" + e.getKey(), "value=" + v[0] + " statePacked=" + v[1]
                    + " state=" + state + " reason=" + reason);
        }
    }

    private static void fillAptivHvacRaw(Section s) {
        s.put("linkage_failed", AptivHvacClient.get().linkageFailed());
        AptivHvacClient.Snapshot h = AptivHvacClient.get().lastSnapshot();
        if (h == null) {
            s.put("snapshot", "null");
            return;
        }
        s.put("valid", h.valid);
        s.put("hvac_on", h.hvacOnValid ? String.valueOf(h.hvacOn) : "invalid");
        s.put("ac_on", h.acOnValid ? String.valueOf(h.acOn) : "invalid");
        s.put("auto_mode", h.autoValid ? String.valueOf(h.autoMode) : "invalid");
        s.put("driver_temp_c", h.driverTempValid ? h.driverTemp : "invalid");
        s.put("passenger_temp_c", h.passTempValid ? h.passTemp : "invalid");
        s.put("fan", h.fanValid ? h.fan : "invalid");
        s.put("cycle", h.cycleValid ? h.cycle : "invalid");
        s.put("front_defrost", h.frontDefrostValid ? h.frontDefrost : "invalid");
        s.put("rear_defrost", h.rearDefrostValid ? h.rearDefrost : "invalid");
        s.put("dual_zone", h.dualZoneValid ? h.dualZone : "invalid");
        s.put("seat_heat_driver", h.seatHeatDValid ? h.seatHeatD : "invalid");
        s.put("seat_heat_passenger", h.seatHeatPValid ? h.seatHeatP : "invalid");
        s.put("seat_vent_driver", h.seatVentDValid ? h.seatVentD : "invalid");
        s.put("seat_vent_passenger", h.seatVentPValid ? h.seatVentP : "invalid");
    }

    private static void fillWeatherV3(Section s) {
        V3WeatherClient w = V3WeatherClient.get();
        long now = System.currentTimeMillis();
        s.put("location", w.locationText());
        s.put("amap_fix_seen", w.amapFixSeen());
        s.put("active_location_updates", w.activeLocationUpdates());
        s.put("last_location_fetch_ms", w.lastLocationFetchMs());
        s.put("last_location_fetch_age_s", w.lastLocationFetchMs() <= 0 ? -1
                : Math.max(0, (now - w.lastLocationFetchMs()) / 1000));
        s.put("last_success_ms", w.lastSuccessMs());
        s.put("last_success_age_s", w.lastSuccessMs() <= 0 ? -1
                : Math.max(0, (now - w.lastSuccessMs()) / 1000));
        s.put("retry_backoff_ms", w.retryBackoffMs());
        s.put("in_flight", w.inFlight());
    }

    private static void fillRecentEvents(Section s) {        List<String> events = ProbeLog.tailEvents(120);
        s.put("count", events.size());
        for (int i = 0; i < events.size(); i++) {
            s.put("e" + pad(i), events.get(i));
        }
    }

    private static void fillRecentLogs(Section s) {
        List<String> logs = ProbeLog.tailLogs(180);
        s.put("count", logs.size());
        for (int i = 0; i < logs.size(); i++) {
            s.put("l" + pad(i), logs.get(i));
        }
    }

    // ---------------- 工具 ----------------

    private static String pad(int i) {
        if (i < 10) return "00" + i;
        if (i < 100) return "0" + i;
        return String.valueOf(i);
    }

    private static String checkPerm(Context c, String perm) {
        try {
            return c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
                    ? "granted" : "denied";
        } catch (Throwable t) {
            return "error:" + t.getClass().getSimpleName();
        }
    }

    private static boolean isDefaultHome(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = c.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null
                    && c.getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isNotificationListenerEnabled(Context c) {
        try {
            String s = Settings.Secure.getString(c.getContentResolver(),
                    "enabled_notification_listeners");
            return s != null && s.contains(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean wifiApEnabled(WifiManager wm) {
        try {
            Object r = WifiManager.class.getMethod("isWifiApEnabled").invoke(wm);
            return r instanceof Boolean && (Boolean) r;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String joinIds(List<Integer> ids) {
        StringBuilder sb = new StringBuilder();
        for (Integer id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    private static String textValue(Object v) {
        if (v == null) return "";
        if (v instanceof float[]) {
            float[] a = (float[]) v;
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < a.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(fmt(a[i]));
            }
            return sb.append(']').toString();
        }
        if (v instanceof int[]) {
            return Arrays.toString((int[]) v);
        }
        if (v instanceof List) {
            StringBuilder sb = new StringBuilder("[");
            List<?> l = (List<?>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(String.valueOf(l.get(i)));
            }
            return sb.append(']').toString();
        }
        if (v instanceof Float || v instanceof Double) {
            return fmt(((Number) v).doubleValue());
        }
        return String.valueOf(v);
    }

    private static String fmt(double d) {
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Inf" : "-Inf";
        if (d == Math.rint(d) && Math.abs(d) < 1e9) return String.valueOf((long) d);
        return String.format(Locale.US, "%.2f", d);
    }

    private static void jsonValue(StringBuilder sb, Object v) {
        if (v == null) { sb.append("null"); return; }
        if (v instanceof Boolean) { sb.append(v); return; }
        if (v instanceof Float || v instanceof Double) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
            else sb.append(d);
            return;
        }
        if (v instanceof Number) { sb.append(v); return; }
        if (v instanceof int[]) {
            int[] a = (int[]) v;
            sb.append('[');
            for (int i = 0; i < a.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(a[i]);
            }
            sb.append(']');
            return;
        }
        if (v instanceof float[]) {
            float[] a = (float[]) v;
            sb.append('[');
            for (int i = 0; i < a.length; i++) {
                if (i > 0) sb.append(',');
                double d = a[i];
                if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
                else sb.append(a[i]);
            }
            sb.append(']');
            return;
        }
        if (v instanceof List) {
            sb.append('[');
            List<?> l = (List<?>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(String.valueOf(l.get(i)))).append('"');
            }
            sb.append(']');
            return;
        }
        sb.append('"').append(esc(String.valueOf(v))).append('"');
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    private ProbeReport() {}
}
