package com.janeluo.launcher.voice.skill;

import org.json.JSONObject;

/**
 * 一个语音技能：LLM 通过 function calling 调用，或由本地快表直接调用。
 *
 * execute 在后台线程执行，返回"要播报的一句话"；失败也返回可读原因（禁止静默）。
 */
public abstract class Skill {
    public abstract String name();

    /** 给模型看的中文说明（越具体，参数填得越准）。 */
    public abstract String description();

    /** JSON Schema（object）字符串，直接拼进 tools[].function.parameters。 */
    public abstract String parametersJson();

    /** 执行；args 一定非空（可能为空对象）。 */
    public abstract String execute(JSONObject args) throws Exception;

    protected static String opt(JSONObject o, String key, String def) {
        if (o == null) return def;
        String v = o.optString(key, def);
        return v == null || v.isEmpty() ? def : v;
    }

    protected static float optFloat(JSONObject o, String key, float def) {
        if (o == null || !o.has(key)) return def;
        return (float) o.optDouble(key, def);
    }

    protected static int optInt(JSONObject o, String key, int def) {
        if (o == null || !o.has(key)) return def;
        return o.optInt(key, def);
    }
}
