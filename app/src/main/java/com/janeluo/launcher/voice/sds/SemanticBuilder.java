package com.janeluo.launcher.voice.sds;

import com.janeluo.launcher.voice.VoiceConfig;

import org.json.JSONObject;

/**
 * 语义 JSON 构造器：把技能参数组装成 {@code PlatformAidlService.onNLPResult} 接受的报文。
 *
 * 样本依据（localSematic.cfg）：
 *  - 我要听王菲的传奇 → musicX: slots{artist,song}
 *  - 我想去中国人民大学 → mapU: slots{endLoc{ori_loc,topic}, startLoc{ori_loc}}
 *  - 打开天窗         → carControl: slots{name} + operation=OPEN
 *  - 空调调至26度     → airControl: slots{device,temperature{direct,offset,ref,type}} + operation=SET
 */
public final class SemanticBuilder {
    private final String mode;

    public SemanticBuilder(VoiceConfig cfg) { this.mode = cfg.semanticMode(); }

    /** 打开应用：{"focus":"app","rawText":..,"operation":"launch","name":..} */
    public String app(String rawText, String name) throws Exception {
        JSONObject slots = new JSONObject().put("name", name);
        return wrap(SemanticCatalog.FOCUS_APP, rawText, "launch", slots);
    }

    /** 曲目控制：{"focus":"cmd","rawText":..,"category":"曲目控制","name":"暂停"} */
    public String cmd(String rawText, String category, String name) throws Exception {
        JSONObject slots = new JSONObject().put("category", category).put("name", name);
        return wrap(SemanticCatalog.FOCUS_CMD, rawText, "INSTRUCTION", slots);
    }

    /** 点歌：musicX.play，slots{song/artist/album/category/source} */
    public String music(String rawText, String song, String artist, String album,
                        String category, String source) throws Exception {
        JSONObject slots = new JSONObject();
        if (notEmpty(song)) slots.put("song", song);
        if (notEmpty(artist)) slots.put("artist", artist);
        if (notEmpty(album)) slots.put("album", album);
        if (notEmpty(category)) slots.put("category", category);
        if (notEmpty(source)) slots.put("mediaSource", source);
        return wrap(SemanticCatalog.FOCUS_MUSIC_X, rawText, "PLAY", slots);
    }

    /** 导航：mapU.query，slots{endLoc{ori_loc,topic},startLoc{ori_loc}} */
    public String navigation(String rawText, String destination, boolean nearest) throws Exception {
        JSONObject end = new JSONObject()
                .put("ori_loc", destination)
                .put("topic", "others");
        JSONObject slots = new JSONObject()
                .put("endLoc", end)
                .put("startLoc", new JSONObject().put("ori_loc", SemanticCatalog.CURRENT_LOC));
        if (nearest) slots.put("distanceDescr", "NEAREST");
        return wrap(SemanticCatalog.FOCUS_MAP, rawText, "QUERY", slots);
    }

    /** 车控：carControl，operation=OPEN/CLOSE/SET，slots{name, value?} */
    public String carControl(String rawText, String name, String operation, String value) throws Exception {
        JSONObject slots = new JSONObject().put("name", name);
        if (notEmpty(value)) slots.put("value", value);
        return wrap(SemanticCatalog.FOCUS_CAR, rawText,
                operation == null ? "OPEN" : operation, slots);
    }

    /** 空调：airControl，operation=SET，slots{device,temperature{direct,offset,ref,type}} */
    public String airControl(String rawText, String device, float temperature, String direct) throws Exception {
        JSONObject temp = new JSONObject()
                .put("direct", direct == null ? "=" : direct)
                .put("offset", formatTemp(temperature))
                .put("ref", "ZERO")
                .put("type", "SPOT");
        JSONObject slots = new JSONObject()
                .put("device", device == null ? "空调" : device)
                .put("temperature", temp);
        return wrap(SemanticCatalog.FOCUS_AIR, rawText, "SET", slots);
    }

    /**
     * 统一封装：focus / rawText / operation 三个必备标签，slots 按配置模式输出。
     * 覆盖模板命中时先以模板为底，再补 focus/rawText（模板可覆盖任何标签）。
     */
    private String wrap(String focus, String rawText, String operation, JSONObject slots) throws Exception {
        JSONObject o = new JSONObject();
        JSONObject tpl = SemanticCatalog.template(focus);
        if (tpl != null) {
            java.util.Iterator<String> it = tpl.keys();
            while (it.hasNext()) {
                String k = it.next();
                o.put(k, tpl.get(k));
            }
        }
        o.put("focus", focus);
        // 实车原车语义样本（SpeechHMI assets/cfg/localSematic.cfg）顶层键是 service，
        // 例如 {"service":"mapU","operation":"QUERY","slots":{...}}、
        // {"service":"musicX","operation":"PLAY","slots":{"artist":"刘若英"}}。
        // 只发 focus 时 SDS 返回空串；两个键都发以兼容两代解析实现。
        o.put("service", focus);
        if (rawText != null) o.put("rawText", rawText);
        o.put("operation", operation);
        if (!VoiceConfig.SEMANTIC_FLAT.equals(mode)) {
            o.put("slots", slots);
        }
        if (!VoiceConfig.SEMANTIC_SLOTS.equals(mode)) {
            boolean hadSlots = tpl != null && tpl.has("slots");
            SemanticCatalog.flattenInto(o, slots, "");
            if (hadSlots && o.has("slots")) o.remove("slots");
        }
        return o.toString();
    }

    private static boolean notEmpty(String s) { return s != null && !s.trim().isEmpty(); }

    private static String formatTemp(float t) {
        if (Math.abs(t - Math.round(t)) < 0.01f) return String.valueOf(Math.round(t));
        return String.valueOf(t);
    }
}
