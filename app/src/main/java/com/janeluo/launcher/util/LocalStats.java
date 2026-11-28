package com.janeluo.launcher.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 本地使用统计（2026-11-16 P2）：只写本机 SharedPreferences，不上传、不读内容。
 *
 * 用于判断哪些入口真的被用（Dock/车控/导航/媒体/编辑），以及后续布局默认值。
 * 设置里可一键关闭；关闭后所有 bump 直接返回。
 */
public final class LocalStats {
    private static final String SP = "h6_local_stats";
    private static final String K_ENABLED = "enabled";

    private static final String[][] LABELS = {
            {"dock_home", "Dock · 主页"},
            {"dock_nav", "Dock · 导航"},
            {"dock_music", "Dock · 音乐"},
            {"dock_apps", "Dock · 应用"},
            {"dock_settings", "Dock · 设置"},
            {"hvac_temp", "车控 · 温度"},
            {"hvac_fan", "车控 · 风量"},
            {"hvac_cycle", "车控 · 循环"},
            {"hvac_air", "车控 · 风向"},
            {"hvac_auto", "车控 · 自动"},
            {"hvac_panel", "车控 · 空调面板"},
            {"nav_home", "导航 · 回家"},
            {"nav_company", "导航 · 公司"},
            {"nav_search", "导航 · 搜索"},
            {"nav_map", "导航 · 打开地图"},
            {"media_play", "媒体 · 播放/暂停"},
            {"edit_enter", "编辑桌面"},
            {"layout_preset", "布局预设"},
            {"gallery_add", "画廊 · 添加组件"},
            {"cc_quick", "控制中心 · 快捷开关"},
            {"cc_driving_mode", "控制中心 · 驾驶模式"},
            {"cc_eps_steering", "控制中心 · 方向盘力度"},
            {"cc_seat_memory", "控制中心 · 座椅记忆"},
    };

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return sp(c).getBoolean(K_ENABLED, true);
    }

    public static void setEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_ENABLED, on).apply();
    }

    public static void bump(Context c, String key) {
        if (c == null || key == null || !enabled(c)) return;
        SharedPreferences p = sp(c);
        p.edit().putInt(key, p.getInt(key, 0) + 1).apply();
    }

    public static void clear(Context c) {
        SharedPreferences p = sp(c);
        boolean on = p.getBoolean(K_ENABLED, true);
        p.edit().clear().putBoolean(K_ENABLED, on).apply();
    }

    public static String summary(Context c) {
        SharedPreferences p = sp(c);
        Map<String, ?> all = p.getAll();
        List<Map.Entry<String, Integer>> rows = new ArrayList<>();
        for (String[] pair : LABELS) {
            Object v = all.get(pair[0]);
            if (v instanceof Integer && (Integer) v > 0) {
                rows.add(new java.util.AbstractMap.SimpleEntry<>(pair[1], (Integer) v));
            }
        }
        if (rows.isEmpty()) return "暂无统计。使用 Dock/车控/导航/媒体后会在这里累计。";
        Collections.sort(rows, new Comparator<Map.Entry<String, Integer>>() {
            @Override public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                return Integer.compare(b.getValue(), a.getValue());
            }
        });
        StringBuilder sb = new StringBuilder("仅存本机，不上传；关闭开关后立即停止记录。\n\n");
        int n = Math.min(10, rows.size());
        for (int i = 0; i < n; i++) {
            Map.Entry<String, Integer> e = rows.get(i);
            sb.append(e.getKey()).append("  ").append(e.getValue()).append(" 次\n");
        }
        return sb.toString().trim();
    }

    private LocalStats() {}
}
