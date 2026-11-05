package com.janeluo.launcher.data;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.os.UserHandle;

import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.L;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 应用数据源（APP-01/03/04）：LauncherApps 全量应用 + 使用统计最近应用 + 常用应用持久化。
 * 访客受限（LauncherApps 查询为空）时返回空列表（由 UI 显示提示空态）。
 */
public final class AppRepo {
    public static final class AppInfo {
        public String pkg = "", label = "";
        public Drawable icon;
        public long lastUsed;
    }

    private static AppRepo sRepo;
    private final Context ctx;
    private final LauncherApps launcherApps;
    private final PackageManager pm;
    private List<AppInfo> cached;

    public static AppRepo get(Context c) {
        if (sRepo == null) sRepo = new AppRepo(c.getApplicationContext());
        return sRepo;
    }

    private AppRepo(Context c) {
        ctx = c;
        pm = c.getPackageManager();
        LauncherApps la = null;
        try { la = (LauncherApps) c.getSystemService(Context.LAUNCHER_APPS_SERVICE); } catch (Throwable ignored) {}
        launcherApps = la;
    }

    /** 全量启动器应用（按名称排序） */
    public synchronized List<AppInfo> allApps() {
        if (cached != null) return cached;
        List<AppInfo> out = new ArrayList<>();
        try {
            if (launcherApps != null) {
                UserHandle user = Process.myUserHandle();
                List<LauncherActivityInfo> acts = launcherApps.getActivityList(null, user);
                for (LauncherActivityInfo ai : acts) {
                    AppInfo info = new AppInfo();
                    info.pkg = ai.getComponentName().getPackageName();
                    info.label = String.valueOf(ai.getLabel());
                    info.icon = ai.getBadgedIcon(0);
                    out.add(info);
                }
            } else {
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
                    AppInfo info = new AppInfo();
                    info.pkg = ri.activityInfo.packageName;
                    info.label = String.valueOf(ri.loadLabel(pm));
                    info.icon = ri.loadIcon(pm);
                    out.add(info);
                }
            }
        } catch (Throwable t) {
            L.e("allApps", t);
        }
        if (out.isEmpty()) {
            // LauncherApps 受限兜底：PackageManager
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
                AppInfo info = new AppInfo();
                info.pkg = ri.activityInfo.packageName;
                info.label = String.valueOf(ri.loadLabel(pm));
                info.icon = ri.loadIcon(pm);
                out.add(info);
            }
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        cached = out;
        return out;
    }

    public void invalidate() { cached = null; }

    public AppInfo find(String pkg) {
        if (pkg == null) return null;
        for (AppInfo a : allApps()) if (pkg.equals(a.pkg)) return a;
        return null;
    }

    /** 最近应用（APP-04 语义：UsageStats 按最近使用排序，剔除本桌面） */
    public List<AppInfo> recentApps(int limit) {
        Map<String, Long> recent = new TreeMap<>();
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                long now = System.currentTimeMillis();
                List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 7L * 86400_000L, now);
                if (stats != null) {
                    for (UsageStats s : stats) {
                        if (s.getLastTimeUsed() > 0 && !ctx.getPackageName().equals(s.getPackageName())) {
                            Long old = recent.get(s.getPackageName());
                            if (old == null || old < s.getLastTimeUsed()) recent.put(s.getPackageName(), s.getLastTimeUsed());
                        }
                    }
                }
            }
        } catch (Throwable t) {
            L.w("recentApps usage stats: " + t.getMessage());
        }
        List<AppInfo> out = new ArrayList<>();
        List<Map.Entry<String, Long>> entries = new ArrayList<>(recent.entrySet());
        Collections.sort(entries, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        for (Map.Entry<String, Long> e : entries) {
            AppInfo a = find(e.getKey());
            if (a != null) { a.lastUsed = e.getValue(); out.add(a); }
            if (out.size() >= limit) break;
        }
        return out;
    }

    /** 常用应用（持久化 pkg 列表） */
    public List<AppInfo> commonApps() {
        List<AppInfo> out = new ArrayList<>();
        LauncherDb db = LauncherDb.get(ctx);
        String csv = db.getSetting("common_apps", "");
        for (String pkg : csv.split(",")) {
            if (pkg.isEmpty()) continue;
            AppInfo a = find(pkg);
            if (a != null) out.add(a);
        }
        return out;
    }

    public void setCommon(String pkg, boolean common) {
        LauncherDb db = LauncherDb.get(ctx);
        String csv = db.getSetting("common_apps", "");
        List<String> keep = new ArrayList<>();
        for (String p : csv.split(",")) if (!p.isEmpty() && !p.equals(pkg)) keep.add(p);
        if (common) keep.add(pkg);
        db.putSetting("common_apps", String.join(",", keep));
    }

    public boolean isCommon(String pkg) {
        String csv = LauncherDb.get(ctx).getSetting("common_apps", "");
        for (String p : csv.split(",")) if (p.equals(pkg)) return true;
        return false;
    }

    /** 启动应用；失败 Toast */
    public void launch(Context host, String pkg) {
        try {
            Intent it = pm.getLaunchIntentForPackage(pkg);
            if (it == null) {
                it = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
            }
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(it);
        } catch (Throwable t) {
            L.e("launch " + pkg, t);
            android.widget.Toast.makeText(host, "无法启动应用", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** 应用信息页 */
    public void openAppInfo(Context host, String pkg) {
        try {
            Intent it = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", pkg, null));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(it);
        } catch (Throwable t) {
            L.e("app info", t);
        }
    }
}
