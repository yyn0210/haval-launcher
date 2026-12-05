package com.janeluo.launcher.voice.intent;

import android.content.Context;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.HvacBridge;
import com.janeluo.launcher.data.HvacState;
import com.janeluo.launcher.data.MediaBridge;
import com.janeluo.launcher.data.adapter.CarVolumeClient;
import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.skill.ChatSkills;
import com.janeluo.launcher.voice.skill.SkillRegistry;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地意图快表（A8 / D9）：高频确定性指令不走网络，零延迟且断网可用。
 *
 * 命中即执行并生成固定话术；未命中返回 null，交给 LLM。
 * 只覆盖"说法收敛"的指令，开放语义（"我有点热"这类也多见，故专门收录）留给模型。
 */
public final class IntentFastPath {
    private static final Pattern P_TEMP = Pattern.compile("(?:温度|空调)?(?:调到|调至|设为|设置成)?\\s*(1[6-9]|2[0-9]|3[0-2])(?:\\s*度|℃)?");
    private static final Pattern P_TEMP_DELTA = Pattern.compile("(?:调高|升高|高|加|降|降低|低|减)\\s*([0-9]|一|两|二|三)\\s*度");
    private static final Pattern P_FAN = Pattern.compile("(?:风量|风)\\s*(?:调到|调至|设为)?\\s*([1-7])\\s*档?");
    private static final Pattern P_SEAT = Pattern.compile("(?:座椅|座)(加热|通风)?\\s*([0-3一二三])?\\s*档?");
    private static final Pattern P_PAGE = Pattern.compile("第\\s*([0-9一二三四五六七八九十]+)\\s*(?:页|屏)");
    private static final Pattern P_APP = Pattern.compile("(?:打开|启动|运行)\\s*(.{2,12})");
    private static final Pattern P_SONG = Pattern.compile("(?:播放|放|来一首|来首|想听|放一首|播一首|听一首|听)\\s*(.{2,20})");
    private static final Pattern P_NAV = Pattern.compile("(?:导航去|导航到|带我过去?|我要去|我想去)\\s*(.{2,20})");

    private final Context ctx;
    private final SkillRegistry skills;
    private final HvacBridge hvac;
    private final MediaBridge media;
    private final CarVolumeClient volume;

    public IntentFastPath(Context c, SkillRegistry registry) {
        ctx = c.getApplicationContext();
        skills = registry;
        hvac = DataHub.get().hvac();
        media = DataHub.get().media();
        volume = new CarVolumeClient(ctx);
    }

    /** 命中返回播报文案；未命中返回 null。 */
    public String handle(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replace(" ", "");
        if (t.isEmpty()) return null;

        String hit = fast(t);
        if (hit != null) VoiceProbe.log("快表", "命中 " + LogPrivacy.textHint("input", t)
                + " -> " + LogPrivacy.textHint("answer", hit));
        return hit;
    }

    private String fast(String t) {
        // ---- 空调总开关 ----
        if (t.matches(".*(打开|开启|开)(一下)?(空调|冷气|制冷).*") || "开空调".equals(t)) {
            return switchOn(true);
        }
        if (t.matches(".*(关闭|关掉|关)(一下)?(空调|冷气|制冷).*")) {
            return switchOn(false);
        }
        if (t.matches(".*(打开|开启)(一下)?(a/c|ac|压缩机).*")) {
            return switchAc(true);
        }
        if (t.matches(".*(关闭|关掉)(一下)?(a/c|ac|压缩机).*")) {
            return switchAc(false);
        }

        // ---- 热/冷这类口语 ----
        if (t.matches(".*(有点热|好热|太热|闷).*")) {
            return stepTempVerified(-2.0f, true);
        }
        if (t.matches(".*(有点冷|好冷|太冷).*")) {
            return stepTempVerified(2.0f, false);
        }

        // ---- 温度绝对/相对 ----
        Matcher m = P_TEMP_DELTA.matcher(t);
        if (m.find()) {
            int d = cn(m.group(1));
            boolean up = m.group(0).matches(".*(调高|升高|高|加).*");
            hvac.stepDriverTemp(up ? d : -d);
            sleep(400);
            return "主驾温度现在是" + fmt(DataHub.get().hvac.driverTemp) + "度";
        }
        if (t.contains("度") || t.contains("温度")) {
            m = P_TEMP.matcher(t);
            if (m.find()) {
                float target = Float.parseFloat(m.group(1));
                boolean pass = t.contains("副驾") || t.contains("副驾驶");
                if (pass) hvac.setPassTemp(target); else hvac.setDriverTemp(target);
                sleep(450);
                HvacState s = DataHub.get().hvac;
                float actual = pass ? s.passTemp : s.driverTemp;
                if (Math.abs(actual - target) > 0.01f) {
                    return "温度没调成功，当前" + fmt(actual) + "度";
                }
                return "已设为" + fmt(actual) + "度";
            }
        }

        // ---- 风量 ----
        if (t.contains("风")) {
            m = P_FAN.matcher(t);
            if (m.find()) {
                int n = Integer.parseInt(m.group(1));
                hvac.request(HvacBridge.K_FAN, String.valueOf(n), null);
                sleep(380);
                return "风量调到" + DataHub.get().hvac.fanSpeed + "档";
            }
            if (t.matches(".*(风大|大一点|大点).*")) { hvac.stepFan(1); sleep(350); return "风量" + DataHub.get().hvac.fanSpeed + "档"; }
            if (t.matches(".*(风小|小一点|小点).*")) { hvac.stepFan(-1); sleep(350); return "风量" + DataHub.get().hvac.fanSpeed + "档"; }
        }

        // ---- 座椅加热/通风 ----
        if (t.contains("座椅")) {
            m = P_SEAT.matcher(t);
            String kind = null;
            int level = -1;
            if (m.find()) {
                kind = m.group(1);
                String lv = m.group(2);
                if (lv != null) level = Character.isDigit(lv.charAt(0)) ? lv.charAt(0) - '0' : cn(lv);
            }
            boolean heat = kind != null ? kind.contains("加热") : t.contains("加热");
            boolean vent = kind != null ? kind.contains("通风") : t.contains("通风");
            if (heat) {
                int l = level >= 0 ? level : (t.contains("关") ? 0 : 2);
                hvac.setSeatHeat(0, l); sleep(400);
                return l == 0 ? "主驾座椅加热已关闭" : "主驾座椅加热" + l + "档";
            }
            if (vent) {
                int l = level >= 0 ? level : (t.contains("关") ? 0 : 2);
                hvac.setSeatVent(0, l); sleep(400);
                return l == 0 ? "主驾座椅通风已关闭" : "主驾座椅通风" + l + "档";
            }
        }

        // ---- 媒体控制 ----
        if (t.matches("(暂停|停一下|别放了|暂停播放)")) {
            if (!media.hasControllableSession()) return "当前没有可控制的媒体";
            media.pause(); return "已暂停";
        }
        if (t.matches("(继续|继续播放|播放|放吧)")) {
            if (!media.hasControllableSession()) return "当前没有可控制的媒体，先说歌名我帮你播";
            media.play(); return "已继续播放";
        }
        if (t.matches(".*(下一首|下一曲|切歌|换一首).*")) {
            if (!media.hasControllableSession()) return "当前没有可控制的媒体";
            media.next(); return "已切换下一首";
        }
        if (t.matches(".*(上一首|上一曲|前一首).*")) {
            if (!media.hasControllableSession()) return "当前没有可控制的媒体";
            media.previous(); return "已切换上一首";
        }
        if (t.matches(".*(静音|别出声).*")) {
            volume.writePct(0); return "已静音";
        }
        if (t.matches(".*(大声|音量大|声音大|音量加|加音量).*")) {
            int n = Math.min(100, volume.readPct() + 10); volume.writePct(n); return "音量" + n + "百分之";
        }
        if (t.matches(".*(小声|音量小|声音小|音量减|减音量).*")) {
            int n = Math.max(0, volume.readPct() - 10); volume.writePct(n); return "音量" + n + "百分之";
        }

        // ---- 导航 ----
        if (t.matches("(回家|导航回家|带我回家|回家吧)")) {
            return skills.execute("navigate", "{\"kind\":\"home\"}");
        }
        if (t.matches("(去公司|导航去公司|上班|去上班)")) {
            return skills.execute("navigate", "{\"kind\":\"company\"}");
        }

        // ---- 点歌（"来一首刘若英的歌"/"我想听传奇"）----
        Matcher song = P_SONG.matcher(t);
        if (song.find()) {
            String rest = song.group(1).trim().replace("歌曲", "").replace("首歌", "");
            String artist = "";
            String title = rest;
            int de = rest.indexOf("的");
            if (de > 0 && de < rest.length() - 1) {
                artist = rest.substring(0, de).trim();
                title = rest.substring(de + 1).trim();
            }
            // “来一首刘若英的歌”：右边只剩“歌”字，视为只点了歌手
            if (title.equals("歌") || title.isEmpty()) title = "";
            if (title.endsWith("歌") && title.length() > 1) title = title.substring(0, title.length() - 1);
            title = title.trim();
            if (!title.isEmpty() || !artist.isEmpty()) {
                String args = "{\"song\":\"" + json(title) + "\",\"artist\":\"" + json(artist) + "\"}";
                return skills.execute("play_music", args);
            }
        }

        // ---- 任意目的地导航（"导航去天安门"/"我要去中国人民大学"）----
        Matcher nav = P_NAV.matcher(t);
        if (nav.find()) {
            String dest = nav.group(1).trim();
            if (dest.length() >= 2 && dest.length() <= 20) {
                return skills.execute("navigate", "{\"kind\":\"poi\",\"destination\":\"" + json(dest) + "\"}");
            }
        }

        // ---- 车况 ----
        if (t.contains("胎压")) return skills.execute("query_vehicle", "{\"field\":\"tire\"}");
        if (t.contains("续航") || t.contains("还能跑")) return skills.execute("query_vehicle", "{\"field\":\"range\"}");
        if (t.contains("油量") || t.contains("多少油")) return skills.execute("query_vehicle", "{\"field\":\"fuel\"}");
        if (t.contains("电量") || t.contains("多少电")) return skills.execute("query_vehicle", "{\"field\":\"battery\"}");
        if (t.contains("车速") || t.contains("开多快")) return skills.execute("query_vehicle", "{\"field\":\"speed\"}");
        if (t.contains("油耗")) return skills.execute("query_vehicle", "{\"field\":\"consumption\"}");

        // ---- 页面与面板 ----
        if (t.matches("(回桌面|回到桌面|回主页|返回桌面)")) {
            return skills.execute("open_page", "{\"target\":\"home\"}");
        }
        m = P_PAGE.matcher(t);
        if (m.find()) {
            int page = cn(m.group(1));
            if (page > 0) return skills.execute("open_page", "{\"target\":\"page\",\"page\":" + page + "}");
        }
        if (t.matches(".*(打开|进入)(桌面)?设置.*")) {
            return skills.execute("open_page", "{\"target\":\"panel\",\"panel\":\"settings\"}");
        }
        if (t.matches(".*(打开|进入)(控制中心|车控).*")) {
            return skills.execute("open_page", "{\"target\":\"panel\",\"panel\":\"control_center\"}");
        }
        if (t.matches(".*(打开|进入)(空调面板|空调页).*")) {
            return skills.execute("open_page", "{\"target\":\"panel\",\"panel\":\"hvac\"}");
        }
        if (t.matches(".*(打开|全部应用|应用列表).*")) {
            return skills.execute("open_page", "{\"target\":\"panel\",\"panel\":\"apps\"}");
        }

        // ---- 打开应用（放在最后，避免抢走"打开空调"这类）----
        m = P_APP.matcher(t);
        if (m.find()) {
            String name = m.group(1);
            if (!name.contains("空调") && !name.contains("设置") && !name.contains("控制中心")
                    && !name.contains("车窗") && !name.contains("天窗") && !name.contains("氛围灯")) {
                return skills.execute("open_app", "{\"name\":\"" + name + "\"}");
            }
        }

        // ---- 天气/时间（无网兜底）----
        String[] out = {null};
        if (ChatSkills.localAnswer(t, out)) return out[0];
        return null;
    }

    /** 口语"有点热/冷"：温度回读真的变化才报成功。 */
    private String stepTempVerified(float delta, boolean cool) {
        float before = DataHub.get().hvac.driverTemp;
        hvac.stepDriverTemp(delta);
        sleep(480);
        float after = DataHub.get().hvac.driverTemp;
        if (Math.abs(after - before) < 0.01f) {
            return "主驾温度没调成功，当前" + fmt(after) + "度，请用手动面板试试";
        }
        return cool
                ? "已把主驾温度降到" + fmt(after) + "度"
                : "已把主驾温度升到" + fmt(after) + "度";
    }

    /** 空调总开关：只有回读真的变化才算成功；原本就是目标状态就直说，不做假报。 */
    private String switchOn(boolean on) {
        boolean before = DataHub.get().hvac.hvacOn;
        hvac.setHvacOn(on);
        sleep(450);
        boolean after = DataHub.get().hvac.hvacOn;
        if (after != before) {
            return on ? ("空调已打开，风量" + DataHub.get().hvac.fanSpeed) : "空调已关闭";
        }
        if (before == on) return on ? "空调已经是开着的" : "空调已经是关着的";
        return "空调没有响应，请稍后再试";
    }

    private String switchAc(boolean on) {
        boolean before = DataHub.get().hvac.acOn;
        hvac.setAcOn(on);
        sleep(400);
        boolean after = DataHub.get().hvac.acOn;
        if (after != before) return on ? "A/C 已打开" : "A/C 已关闭";
        if (before == on) return on ? "A/C 已经是开着的" : "A/C 已经是关着的";
        return "A/C 没有响应，请稍后再试";
    }

    private static int cn(String s) {
        if (s == null || s.isEmpty()) return 0;
        char c = s.charAt(0);
        if (Character.isDigit(c)) return c - '0';
        switch (c) {
            case '一': return 1;
            case '两': case '二': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            case '九': return 9;
            default: return 0;
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private static String json(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String fmt(float t) {
        return Math.abs(t - Math.round(t)) < 0.01f ? String.valueOf((int) t) : String.valueOf(t);
    }
}
