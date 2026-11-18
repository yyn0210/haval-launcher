package com.janeluo.launcher.voice.skill;

import android.content.Context;

import com.janeluo.launcher.data.AppRepo;
import com.janeluo.launcher.voice.VoiceAssistant;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用与页面技能：按应用名模糊启动、回桌面/翻页、打开桌面内置面板。
 *
 * 匹配不唯一时播报候选名并结束（不猜）；未安装时提示可用名称；
 * 所有 UI 操作都 post 到主线程执行（本技能在后台线程运行）。
 */
public final class AppSkills {

    /** open_app：按名称打开应用。 */
    public static final class OpenApp extends Skill {
        private final Context ctx;

        public OpenApp(Context c) { ctx = c.getApplicationContext(); }

        @Override public String name() { return "open_app"; }

        @Override public String description() {
            return "打开车机上的应用（按名称模糊匹配），例如\"打开QQ音乐\"、\"打开蓝牙音乐\"、\"打开高德地图\"。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"name\":{\"type\":\"string\",\"description\":\"应用名，可为简称\"}"
                    + "},\"required\":[\"name\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String name = opt(a, "name", "").trim();
            if (name.isEmpty()) return "要打开哪个应用？";
            List<AppRepo.AppInfo> all = AppRepo.get(ctx).allApps();
            List<AppRepo.AppInfo> exact = new ArrayList<>();
            List<AppRepo.AppInfo> fuzzy = new ArrayList<>();
            String lower = name.toLowerCase();
            for (AppRepo.AppInfo info : all) {
                if (info.label == null) continue;
                String label = info.label.toString();
                if (label.equalsIgnoreCase(name)) exact.add(info);
                else if (label.toLowerCase().contains(lower) || lower.contains(label.toLowerCase())) fuzzy.add(info);
            }
            List<AppRepo.AppInfo> hit = !exact.isEmpty() ? exact : fuzzy;
            if (hit.isEmpty()) {
                StringBuilder sb = new StringBuilder("没找到" + name + "，可以说：");
                for (int i = 0; i < Math.min(4, all.size()); i++) {
                    if (i > 0) sb.append('、');
                    sb.append(all.get(i).label);
                }
                return sb.toString();
            }
            if (hit.size() > 1) {
                StringBuilder sb = new StringBuilder("找到多个应用：");
                for (int i = 0; i < Math.min(3, hit.size()); i++) {
                    if (i > 0) sb.append('、');
                    sb.append(hit.get(i).label);
                }
                return sb.toString();
            }
            AppRepo.AppInfo target = hit.get(0);
            // startActivity 与 AppRepo 内部的 Toast 都要求主线程，这里统一切回 UI 线程
            VoiceAssistant.get().ui(() -> AppRepo.get(ctx).launch(ctx, target.pkg));
            return "已打开" + target.label;
        }
    }

    /** open_page：回桌面、翻页、打开桌面面板。 */
    public static final class OpenPage extends Skill {
        public OpenPage(Context c) { }

        @Override public String name() { return "open_page"; }

        @Override public String description() {
            return "桌面导航：target=home 回桌面首页；page 翻到第 N 页（从1开始）；"
                    + "panel 打开桌面面板：settings 设置、hvac 空调、control_center 控制中心、apps 全部应用、gallery 组件画廊。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"target\":{\"type\":\"string\",\"enum\":[\"home\",\"page\",\"panel\"]},"
                    + "\"page\":{\"type\":\"integer\",\"description\":\"页码，从1开始\"},"
                    + "\"panel\":{\"type\":\"string\",\"enum\":[\"settings\",\"hvac\",\"control_center\",\"apps\",\"gallery\"]}"
                    + "},\"required\":[\"target\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String target = opt(a, "target", "home");
            final VoiceAssistant va = VoiceAssistant.get();
            if ("home".equals(target)) {
                va.ui(() -> { if (va.home() != null) va.home().goHome(); });
                return "已回到桌面";
            }
            if ("page".equals(target)) {
                int page = Math.max(1, optInt(a, "page", 1));
                va.ui(() -> {
                    if (va.home() != null && va.home().workspace() != null) {
                        va.home().workspace().snapToPage(page - 1);
                    }
                });
                return "已翻到第" + page + "页";
            }
            String panel = opt(a, "panel", "settings");
            String label;
            switch (panel) {
                case "hvac":
                    label = "空调";
                    va.ui(() -> { if (va.home() != null) va.home().showHvacPanel(); });
                    break;
                case "control_center":
                    label = "控制中心";
                    va.ui(() -> { if (va.home() != null) va.home().showControlCenter(); });
                    break;
                case "apps":
                    label = "全部应用";
                    va.ui(() -> { if (va.home() != null) va.home().showAllApps(); });
                    break;
                case "gallery":
                    label = "组件画廊";
                    va.ui(() -> { if (va.home() != null) va.home().showGallery(); });
                    break;
                default:
                    label = "设置";
                    va.ui(() -> { if (va.home() != null) va.home().showSettingsMenu(); });
                    break;
            }
            return "已打开" + label;
        }
    }

    private AppSkills() {}
}
