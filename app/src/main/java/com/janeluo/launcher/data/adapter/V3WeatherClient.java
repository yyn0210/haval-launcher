package com.janeluo.launcher.data.adapter;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import com.janeluo.launcher.util.L;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Random;

/**
 * GWM V3 天气网络客户端（WTH-05 同源，替代实车缺失的 adapter 天气键）。
 *
 * 实车（2026-11-06）无 com.gwm.android.adapter，原桌面在 V3 平台走
 * {@code WeatherV3Actor + WeatherSource}：向 beantech 网关
 * {@code /cpsp/v1/weather/getWeather} POST JSON，并按
 * {@code POST + path + 排序后的 bt-auth-* 头 + json=body + appSecret} 做
 * URLEncode + SHA-256 签名。本类逐字节对齐其签名与请求体（dayNum=7、
 * hourlyLimit=5、location=lon,lat），仅用 HttpURLConnection，不引第三方库。
 *
 * 定位（原桌面 LocationUtilV3 同源实证做法）：主动 requestLocationUpdates
 * gps/network/passive，fix 到来转 GCJ-02 并按位移刷新；其次高德导航广播
 * （KEY_TYPE=10006 GPS / 旧 EXTRA_JSON，GCJ-02，无需定位权限）；被动
 * getLastKnownLocation 兜底；均不可用时退回原桌面默认坐标（保定）。
 * 网络失败按 15s→...→5min 退避重试，成功 30min 刷新；WiFi/以太网恢复时立即重试。
 */
public final class V3WeatherClient {

    public interface Listener {
        /** 主线程：成功响应原文（含 code/data 的完整 JSON） */
        void onWeather(String json);
        /** 主线程：失败原因（仅日志/排障，不直接上屏） */
        void onError(String reason);
    }

    private static final String HOST = "https://gw-third-system.beantechyun.com";
    private static final String PATH = "/cpsp/v1/weather/getWeather";
    private static final String APP_KEY = "7075625307";
    private static final String APP_SECRET = "6f006d6d3bb109f8158b321b00d85e72";
    private static final String NONCE_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

    /** 原桌面 WeatherV3Actor.DEFAULT_LOC_INFO（保定竞秀区，GCJ-02） */
    private static final String DEFAULT_LON = "115.458671";
    private static final String DEFAULT_LAT = "38.877318";

    private static final String SP_NAME = "h6_launcher_settings";
    private static final String SP_LON = "weather.loc.lon";
    private static final String SP_LAT = "weather.loc.lat";

    private static final long OK_REFRESH_MS = 30 * 60 * 1000L;
    private static final long RETRY_MIN_MS = 15 * 1000L;
    private static final long RETRY_MAX_MS = 5 * 60 * 1000L;
    private static final long LOC_REFRESH_GAP_MS = 10 * 60 * 1000L;
    private static final long LOC_UPDATE_MIN_MS = 30 * 1000L;
    private static final float LOC_UPDATE_MIN_M = 100f;
    private static final long LOCATION_RETRY_MS = 60 * 1000L;
    private static final double LOC_MOVE_DEG = 0.05; // 约 5km

    private static final V3WeatherClient sInstance = new V3WeatherClient();
    public static V3WeatherClient get() { return sInstance; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workerThread;
    private Handler worker;
    private volatile Listener listener;
    private volatile boolean started;
    private volatile boolean inFlight;
    private Context ctx;

    private volatile String lon = DEFAULT_LON;
    private volatile String lat = DEFAULT_LAT;
    private volatile double lastLon = Double.NaN, lastLat = Double.NaN;
    private volatile long lastLocFetchMs;
    private volatile long lastSuccessMs;
    /** 高德广播坐标（GCJ-02）已到过：被动 lastKnown 不再覆盖主动 fix */
    private volatile boolean amapFix;
    private volatile long backoffMs = RETRY_MIN_MS;
    private boolean receiversRegistered;
    /** 主动定位监听已注册（不代表已收到 fix）。权限可能晚于启动授予，必须可重试。 */
    private volatile boolean locationRequested;
    /** 上一次定位注册失败原因（permission/provider），用于避免每分钟重复刷同一日志。 */
    private volatile String locationFailure;
    private volatile boolean locationRetryScheduled;

    private final Runnable autoRefresh = () -> fetch(false);

    /**
     * 权限/定位提供方晚就绪后的补偿重试。实车 2026-11-12 探针：
     * 启动时 launcher 尚无定位权限（用户/ADB 之后才 grant），
     * startLocationUpdates() 只在启动跑一次 → active_location_updates 永远 false，
     * 天气只能吃 getLastKnownLocation 的旧坐标。这里每分钟重试到注册成功为止。
     */
    private final Runnable locationRetry = () -> {
        locationRetryScheduled = false;
        startLocationUpdates();
    };

    /** 框架定位监听：对齐原桌面 LocationUtilV3，主动请求、fix 到来即采用 */
    private final android.location.LocationListener locationListener =
            new android.location.LocationListener() {
                @Override public void onLocationChanged(Location location) {
                    onFrameworkLocation(location);
                }
                @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) { }
                @Override public void onProviderEnabled(String provider) { }
                @Override public void onProviderDisabled(String provider) { }
            };

    private final BroadcastReceiver connectivityReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
                NetworkInfo info = cm == null ? null : cm.getActiveNetworkInfo();
                if (info != null && info.isConnected()) {
                    // 启动/刚成功时的粘性广播不重复请求
                    if (System.currentTimeMillis() - lastSuccessMs < 60 * 1000L) return;
                    L.i("weather v3 network available, retry now");
                    backoffMs = RETRY_MIN_MS;
                    fetch(true);
                }
            } catch (Throwable t) {
                L.e("weather v3 network state", t);
            }
        }
    };

    /** 高德导航广播中的当前坐标（GCJ-02），有导航数据时无需定位权限 */
    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            try {
                // KEY_TYPE=10006（高德 GPS 广播）：MARIOGPS_LON/LAT int ×1e6
                android.os.Bundle b = intent.getExtras();
                if (b != null && b.getInt("KEY_TYPE", -1) == 10006) {
                    double lo = b.getInt("MARIOGPS_LON", 0) / 1e6;
                    double la = b.getInt("MARIOGPS_LAT", 0) / 1e6;
                    if (lo != 0 && la != 0 && Math.abs(lo) <= 180 && Math.abs(la) <= 90) {
                        amapFix = true;
                        setFix(lo, la, "amap-10006");
                    }
                    return;
                }
                String data = intent.getStringExtra("EXTRA_JSON");
                if (data == null || data.isEmpty()) return;
                JSONObject o = new JSONObject(data);
                double lo = o.optDouble("longitude", o.optDouble("lon", Double.NaN));
                double la = o.optDouble("latitude", o.optDouble("lat", Double.NaN));
                if (Double.isNaN(lo) || Double.isNaN(la)) return;
                if (lo < -180 || lo > 180 || la < -90 || la > 90) return;
                if (lo == 0 && la == 0) return;
                amapFix = true;
                setFix(lo, la, "amap-json");
            } catch (Throwable ignored) {
                // 非坐标类导航广播（TBT/全程）正常跳过
            }
        }
    };

    private V3WeatherClient() {}

    public void setListener(Listener l) { listener = l; }

    // ---- 数据探针：定位/刷新状态（实车核对天气城市用） ----
    public String locationText() { return lon + "," + lat; }
    public boolean amapFixSeen() { return amapFix; }
    public boolean activeLocationUpdates() { return locationRequested; }
    public long lastLocationFetchMs() { return lastLocFetchMs; }
    public long lastSuccessMs() { return lastSuccessMs; }
    public long retryBackoffMs() { return backoffMs; }
    public boolean inFlight() { return inFlight; }

    /** 由 WeatherBridge 在 Application 启动时调用（幂等） */
    public void start(Context c) {
        if (started) return;
        started = true;
        ctx = c.getApplicationContext();
        loadCachedLocation();
        workerThread = new HandlerThread("weather-v3");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        registerReceivers();
        startLocationUpdates();
        // 首拉由 WeatherBridge.refresh() 触发（先应用缓存，避免重复请求）
    }

    public void release() {
        started = false;
        locationRequested = false;
        locationFailure = null;
        locationRetryScheduled = false;
        if (worker != null) {
            worker.removeCallbacks(autoRefresh);
            worker.removeCallbacks(locationRetry);
            worker = null;
        }
        if (ctx != null) {
            try {
                LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
                if (lm != null) lm.removeUpdates(locationListener);
            } catch (Throwable ignored) {}
        }
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
        }
        unregisterReceivers();
    }

    /** force=true：用户重试/网络恢复，清空退避；后台周期刷新用 false */
    public void fetch(final boolean force) {
        if (!started) return;
        if (force) backoffMs = RETRY_MIN_MS;
        final Handler w = worker;
        if (w == null) return;
        if (inFlight) return;
        inFlight = true;
        w.post(() -> {
            boolean ok = false;
            try {
                resolveLocation();
                String body = buildBody();
                L.i("weather v3 request " + body);
                String nonce = randomString(16);
                String ts = String.valueOf(System.currentTimeMillis());
                String sign = sign(body, nonce, ts);
                String response = post(body, nonce, ts, sign);
                JSONObject root = new JSONObject(response);
                if (!"000000".equals(root.optString("code"))) {
                    throw new IllegalStateException("api code " + root.optString("code")
                            + " " + root.optString("description"));
                }
                if (root.optJSONObject("data") == null) {
                    throw new IllegalStateException("empty data");
                }
                final String json = response;
                lastSuccessMs = System.currentTimeMillis();
                main.post(() -> {
                    Listener l = listener;
                    if (l != null) l.onWeather(json);
                });
                ok = true;
                L.i("weather v3 ok " + root.optString("pubTime"));
            } catch (Throwable t) {
                final String reason = t.getClass().getSimpleName() + ": " + t.getMessage();
                L.w("weather v3 failed " + reason);
                main.post(() -> {
                    Listener l = listener;
                    if (l != null) l.onError(reason);
                });
            } finally {
                inFlight = false;
                final boolean success = ok;
                Handler wh = worker;
                if (wh != null) {
                    wh.removeCallbacks(autoRefresh);
                    long delay = success ? OK_REFRESH_MS : backoffMs;
                    if (!success) backoffMs = Math.min(backoffMs * 2, RETRY_MAX_MS);
                    else backoffMs = RETRY_MIN_MS;
                    wh.postDelayed(autoRefresh, delay);
                }
            }
        });
    }

    // ---------------- 定位 ----------------

    /**
     * 持续主动请求框架定位（原桌面 LocationUtilV3 实证做法）。只被动读
     * getLastKnownLocation 时，车机 GPS 引擎常无人请求而从未产生 fix，
     * 坐标会一直停在默认保定。launcher 全生命周期持有，30s/100m 足够城市级天气。
     */
    private synchronized void startLocationUpdates() {
        if (!started || locationRequested) return;
        if (ctx == null || worker == null) return;
        try {
            if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    && ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                if (!"permission".equals(locationFailure)) {
                    locationFailure = "permission";
                    L.w("weather v3 location: launcher 无定位权限，轮询重试直到授权"
                            + "（adb shell pm grant com.janeluo.launcher android.permission.ACCESS_FINE_LOCATION）");
                }
                scheduleLocationRetry();
                return;
            }
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                scheduleLocationRetry();
                return;
            }
            boolean requested = false;
            String[] providers = {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER};
            for (String p : providers) {
                try {
                    if (!lm.isProviderEnabled(p)) continue; // 每分钟重试，不逐 provider 刷日志
                    lm.requestLocationUpdates(p, LOC_UPDATE_MIN_MS, LOC_UPDATE_MIN_M,
                            locationListener, worker.getLooper());
                    requested = true;
                } catch (Throwable t) {
                    if (!"provider".equals(locationFailure)) {
                        L.w("weather v3 location: request " + p + " failed " + t.getMessage());
                    }
                }
            }
            if (requested) {
                locationRequested = true;
                locationFailure = null;
                L.i("weather v3 location: active updates requested");
            } else {
                if (!"provider".equals(locationFailure)) {
                    locationFailure = "provider";
                    L.w("weather v3 location: no provider requestable, retry every "
                            + (LOCATION_RETRY_MS / 1000) + "s");
                }
                scheduleLocationRetry();
            }
        } catch (Throwable t) {
            L.w("weather v3 location setup failed: " + t.getMessage());
            scheduleLocationRetry();
        }
    }

    private void scheduleLocationRetry() {
        if (!started || locationRetryScheduled) return;
        Handler w = worker;
        if (w == null) return;
        locationRetryScheduled = true;
        w.postDelayed(locationRetry, LOCATION_RETRY_MS);
    }

    private void onFrameworkLocation(Location l) {
        if (l == null) return;
        double la = l.getLatitude(), lo = l.getLongitude();
        if (lo == 0 && la == 0) return;
        double[] gcj = wgs2gcj(la, lo); // WGS-84 → GCJ-02
        setFix(gcj[1], gcj[0], "loc:" + l.getProvider());
    }

    /** 写入 GCJ-02 坐标；首个 fix 或位移 >5km 时立刻刷新天气 */
    private void setFix(double lo, double la, String src) {
        lon = String.format(Locale.US, "%.6f", lo);
        lat = String.format(Locale.US, "%.6f", la);
        saveCachedLocation();
        if (Double.isNaN(lastLon) || Double.isNaN(lastLat)
                || Math.abs(lo - lastLon) > LOC_MOVE_DEG || Math.abs(la - lastLat) > LOC_MOVE_DEG) {
            lastLon = lo; lastLat = la;
            long now = System.currentTimeMillis();
            if (now - lastLocFetchMs > LOC_REFRESH_GAP_MS) {
                lastLocFetchMs = now;
                L.i("weather v3 location fix from " + src + " " + lon + "," + lat);
                fetch(true);
            }
        }
    }

    private void resolveLocation() {
        // 权限可能刚刚授予：每次请求前补一次注册（幂等，成功后不再重试）
        if (!locationRequested) startLocationUpdates();
        // 主动 fix（框架/高德广播）已给出坐标时不回退 lastKnown
        if (amapFix || locationRequested) return;
        try {
            if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                    && ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                L.w("weather v3 location: no permission, using " + lon + "," + lat);
                return;
            }
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Location best = null;
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best == null) return;
            double[] gcj = wgs2gcj(best.getLatitude(), best.getLongitude());
            lon = String.format(Locale.US, "%.6f", gcj[1]);
            lat = String.format(Locale.US, "%.6f", gcj[0]);
            lastLon = gcj[1]; lastLat = gcj[0];
            saveCachedLocation();
            L.i("weather v3 location from LocationManager");
        } catch (Throwable t) {
            L.w("weather v3 location unavailable: " + t.getMessage());
        }
    }

    private void loadCachedLocation() {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE);
            String lo = sp.getString(SP_LON, null);
            String la = sp.getString(SP_LAT, null);
            if (lo != null && la != null) {
                lon = lo; lat = la;
                lastLon = Double.parseDouble(lo); lastLat = Double.parseDouble(la);
            }
        } catch (Throwable ignored) {}
    }

    private void saveCachedLocation() {
        try {
            ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE).edit()
                    .putString(SP_LON, lon).putString(SP_LAT, lat).apply();
        } catch (Throwable ignored) {}
    }

    // ---------------- 请求/签名 ----------------

    private String buildBody() throws Exception {
        JSONObject o = new JSONObject();
        o.put("dayNum", 7);
        o.put("hourlyLimit", 5);
        o.put("location", lon + "," + lat);
        return o.toString();
    }

    private static String randomString(int len) {
        Random r = new Random();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(NONCE_CHARS.charAt(r.nextInt(NONCE_CHARS.length())));
        return sb.toString();
    }

    /** 原 GenerateSign.generateSignOfPost：POST+path+排序头+json=body+secret → URLEncode → SHA-256 */
    private static String sign(String body, String nonce, String ts) throws Exception {
        String raw = "POST" + PATH
                + "bt-auth-appkey:" + APP_KEY
                + "bt-auth-nonce:" + nonce
                + "bt-auth-timestamp:" + ts
                + "json=" + body.replaceAll("\\s", "")
                + APP_SECRET;
        raw = raw.replace(" ", "");
        String encoded = URLEncoder.encode(raw, "UTF-8");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(encoded.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    private static String post(String body, String nonce, String ts, String sign) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(HOST + PATH).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
            conn.setRequestProperty("bt-auth-appkey", APP_KEY);
            conn.setRequestProperty("bt-auth-nonce", nonce);
            conn.setRequestProperty("bt-auth-timestamp", ts);
            conn.setRequestProperty("bt-auth-sign", sign);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(is);
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("http " + code + " " + text);
            }
            return text;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---------------- 广播 ----------------

    private void registerReceivers() {
        if (receiversRegistered || ctx == null) return;
        receiversRegistered = true;
        try {
            ctx.registerReceiver(connectivityReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        } catch (Throwable t) {
            L.e("register weather network receiver", t);
        }
        try {
            ctx.registerReceiver(amapReceiver, new IntentFilter("AUTONAVI_STANDARD_BROADCAST_SEND"));
        } catch (Throwable t) {
            L.e("register weather amap receiver", t);
        }
    }

    private void unregisterReceivers() {
        if (!receiversRegistered || ctx == null) return;
        receiversRegistered = false;
        try { ctx.unregisterReceiver(connectivityReceiver); } catch (Throwable ignored) {}
        try { ctx.unregisterReceiver(amapReceiver); } catch (Throwable ignored) {}
    }

    // ---------------- WGS-84 → GCJ-02 ----------------

    private static final double PI = 3.1415926535897932384626;
    private static final double A = 6378245.0;
    private static final double EE = 0.00669342162296594323;

    private static double[] wgs2gcj(double lat, double lon) {
        if (lat < 0.8293 || lat > 55.8271 || lon < 72.004 || lon > 137.8347) {
            return new double[]{lat, lon};
        }
        double dLat = transformLat(lon - 105.0, lat - 35.0);
        double dLon = transformLon(lon - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * PI;
        double magic = Math.sin(radLat);
        magic = 1 - EE * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI);
        dLon = (dLon * 180.0) / (A / sqrtMagic * Math.cos(radLat) * PI);
        return new double[]{lat + dLat, lon + dLon};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLon(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0;
        return ret;
    }
}
