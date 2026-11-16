package com.janeluo.launcher.wallpaper;

import java.util.HashMap;
import java.util.Map;

/**
 * 内置壁纸的亮/暗配对（2026-11-16 P0）。
 *
 * assets/wallpapers 里现有 5 张 light_* 与 3 张 dark_*，名字并非一一对应；
 * 这里显式建立配对表，主题切换时由 WallpaperLayer 解析对应变体，
 * 用户在选择器里每对只看到一张代表图（亮色版）。
 */
public final class WallpaperPairs {
    private static final String PREFIX = "assets://wallpapers/";

    private static final Map<String, String> LIGHT_TO_DARK = new HashMap<>();
    private static final Map<String, String> DARK_TO_LIGHT = new HashMap<>();

    static {
        pair("light_mint.png", "dark_teal.png");
        pair("light_morning.png", "dark_night.png");
        pair("light_sand.png", "dark_purple.png");
        pair("light_sky.png", "dark_teal.png");
        pair("light_warm.png", "dark_purple.png");
    }

    private static void pair(String light, String dark) {
        LIGHT_TO_DARK.put(light, dark);
        // 反向只保留第一张代表图，保证选择器/自动切换可预测
        if (!DARK_TO_LIGHT.containsKey(dark)) DARK_TO_LIGHT.put(dark, light);
    }

    public static boolean isBuiltIn(String path) {
        return path != null && path.startsWith(PREFIX);
    }

    public static String fileName(String path) {
        if (!isBuiltIn(path)) return path;
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    /** 按目标明暗解析实际文件；非内置/无配对返回原路径。 */
    public static String resolve(String path, boolean dark) {
        if (!isBuiltIn(path)) return path;
        String name = fileName(path);
        String target = dark ? LIGHT_TO_DARK.get(name) : DARK_TO_LIGHT.get(name);
        return target == null ? path : PREFIX + target;
    }

    /** 选择器代表图：暗色版统一回落到亮色版，列表里每对只出现一次。 */
    public static String representative(String path) {
        if (!isBuiltIn(path)) return path;
        String name = fileName(path);
        String light = DARK_TO_LIGHT.get(name);
        return light == null ? path : PREFIX + light;
    }

    /** 当前路径是否是“成对”的内置壁纸。 */
    public static boolean isPaired(String path) {
        if (!isBuiltIn(path)) return false;
        String name = fileName(path);
        return LIGHT_TO_DARK.containsKey(name) || DARK_TO_LIGHT.containsKey(name);
    }

    public static String label(String path) {
        String name = fileName(path);
        if (name == null) return "壁纸";
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = name.replace("light_", "").replace("dark_", "").replace('_', ' ');
        return name;
    }

    private WallpaperPairs() {}
}
