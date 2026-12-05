package com.janeluo.launcher.voice.skill;

import android.content.Context;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.sds.SemanticBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 技能注册表：把 8 类能力暴露成 LLM function calling 工具，同时供本地快表复用。
 *
 * 工具定义在这里统一拼装（不引入三方 JSON schema 库）；执行失败返回可读原因，
 * 由会话层决定是否再让模型改写话术。
 */
public final class SkillRegistry {
    private final Map<String, Skill> skills = new LinkedHashMap<>();

    public SkillRegistry(Context c, SemanticBuilder semantic) {
        register(new CarControlSkills.Hvac(c));
        register(new CarControlSkills.Feature(c, semantic));
        register(new NavigationSkills.Navigate(c, semantic));
        register(new MediaSkills.PlayMusic(c));
        register(new MediaSkills.Control(c));
        register(new AppSkills.OpenApp(c));
        register(new AppSkills.OpenPage(c));
        register(new VehicleInfoSkills.Query(c));
    }

    public void register(Skill s) { skills.put(s.name(), s); }

    public boolean has(String name) { return name != null && skills.containsKey(name); }

    /** tools 数组（JSON 字符串），空注册表返回 "[]"。 */
    public String toolsJson() {
        JSONArray arr = new JSONArray();
        for (Skill s : skills.values()) {
            try {
                JSONObject fn = new JSONObject();
                fn.put("name", s.name());
                fn.put("description", s.description());
                fn.put("parameters", new JSONObject(s.parametersJson()));
                arr.put(new JSONObject().put("type", "function").put("function", fn));
            } catch (Throwable t) {
                VoiceProbe.log("技能", "工具定义失败 " + s.name() + ": " + t);
            }
        }
        return arr.toString();
    }

    /** 执行工具；返回播报文案（一定非空）。 */
    public String execute(String name, String argumentsJson) {
        Skill s = skills.get(name);
        if (s == null) return "暂不支持这个操作";
        JSONObject args;
        try {
            args = new JSONObject(argumentsJson == null || argumentsJson.trim().isEmpty()
                    ? "{}" : argumentsJson);
        } catch (Throwable t) {
            VoiceProbe.log("技能", name + " 参数解析失败: " + LogPrivacy.textHint("args", argumentsJson));
            args = new JSONObject();
        }
        long start = System.currentTimeMillis();
        try {
            String out = s.execute(args);
            VoiceProbe.log("技能", name + " -> " + LogPrivacy.textHint("out", out) + " " + (System.currentTimeMillis() - start) + "ms");
            return out == null || out.trim().isEmpty() ? "好的" : out;
        } catch (Throwable t) {
            VoiceProbe.log("技能", name + " 执行异常: " + t);
            return "这个操作没成功，稍后再试";
        }
    }
}
