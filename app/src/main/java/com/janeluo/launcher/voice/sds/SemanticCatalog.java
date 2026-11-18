package com.janeluo.launcher.voice.sds;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 语义通道的枚举与可覆盖映射（实车校正用）。
 *
 * 契约来源：AptivSds.apk 内 PlatformClientListener javadoc（focus/rawText + 按 focus 变化的标签）
 * 与 SpeechHMI 的 localSematic.cfg 56 条真实样本（focus=musicX/mapU/carControl/airControl/viewCmd/radio）。
 * 最终取值以实车受理结果为准，因此这里的所有映射都允许运行时覆盖（设置页 JSON）。
 *
 * 组装模式（{@link com.janeluo.launcher.voice.VoiceConfig#semanticMode()}）：
 *  - slots：{"focus":..,"rawText":..,"slots":{..}}
 *  - flat ：{"focus":..,"rawText":.., <slots 键平铺>}
 *  - both ：两者都带（默认）——AptivSds 字符串池里同时存在 "slots" 与平铺标签，
 *           两种实现都能解析，代价只是请求体多一点。
 */
public final class SemanticCatalog {
    // focus（业务场景名）
    public static final String FOCUS_APP = "app";
    public static final String FOCUS_CMD = "cmd";
    public static final String FOCUS_MUSIC = "music";
    public static final String FOCUS_MUSIC_X = "musicX";
    public static final String FOCUS_MAP = "mapU";
    public static final String FOCUS_CAR = "carControl";
    public static final String FOCUS_AIR = "airControl";
    public static final String FOCUS_VIEW = "viewCmd";

    // 曲目控制类别（javadoc 示例固定为"曲目控制"）
    public static final String CATEGORY_TRACK = "曲目控制";
    public static final String CATEGORY_VOLUME = "音量控制";

    public static final String CURRENT_LOC = "CURRENT_ORI_LOC";

    private static volatile String sOverride = "";

    private SemanticCatalog() {}

    /** 运行时覆盖 JSON：{"focus":"模板"}，为空表示用内置默认。 */
    public static void setOverride(String json) { sOverride = json == null ? "" : json; }

    public static String override() { return sOverride; }

    /** 覆盖里是否有该 focus 的模板（有则优先使用，便于实车免编译纠正）。 */
    public static JSONObject template(String focus) {
        if (sOverride.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(sOverride);
            return o.optJSONObject(focus);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 校验 focus 是否在已知集合内（未知 focus 直接拒绝，避免无效请求）。 */
    public static boolean isKnownFocus(String focus) {
        if (focus == null) return false;
        switch (focus) {
            case FOCUS_APP:
            case FOCUS_CMD:
            case FOCUS_MUSIC:
            case FOCUS_MUSIC_X:
            case FOCUS_MAP:
            case FOCUS_CAR:
            case FOCUS_AIR:
            case FOCUS_VIEW:
                return true;
            default:
                return false;
        }
    }

    /** 诊断用：当前生效的 focus 列表。 */
    public static String describe() {
        return "[app,cmd,music,musicX,mapU,carControl,airControl,viewCmd]"
                + (sOverride.isEmpty() ? " 无覆盖" : " 覆盖=" + sOverride.length() + "B");
    }

    /** 把 slots 平铺到顶层（"endLoc.ori_loc" 这种点号键）；嵌套对象保持对象。 */
    static void flattenInto(JSONObject target, JSONObject slots, String prefix) throws Exception {
        JSONArray names = slots.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.getString(i);
            Object v = slots.get(k);
            String key = prefix == null || prefix.isEmpty() ? k : prefix + "." + k;
            if (v instanceof JSONObject) {
                target.put(key, v);
            } else {
                target.put(key, v);
            }
        }
    }
}
