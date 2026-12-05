package com.janeluo.launcher.voice;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 语音助手配置（SharedPreferences {@code h6_voice_settings}）。
 *
 * 只保存本模块自己的配置：唤醒词不在此处（以 Settings.System 为唯一权威，见
 * {@link com.janeluo.launcher.voice.wake.WakeWordSettings}），车况/媒体数据也不缓存。
 * key 落盘为明文但界面与日志只允许脱敏形式（见 {@link #maskedKey()}）。
 */
public final class VoiceConfig {
    public static final String SP = "h6_voice_settings";

    /** 默认 OpenAI 兼容端点（识别与对话共用一个 baseUrl + key，可整体替换）。 */
    public static final String DEFAULT_BASE = "https://api.siliconflow.cn/v1";
    /** 契约 v1.0：L1 整句识别走 XingChenASR-V3.2-Ultra（非流式 /audio/transcriptions）。 */
    public static final String DEFAULT_ASR_MODEL = "XingChenAGI/XingChenASR-V3.2-Ultra";
    public static final String DEFAULT_LLM_MODEL = "Qwen/Qwen2.5-7B-Instruct";

    /** 语义 JSON 组装模式：both=slots 嵌套 + 顶层平铺（默认，兼容两种解析实现）。 */
    public static final String SEMANTIC_BOTH = "both";
    public static final String SEMANTIC_SLOTS = "slots";
    public static final String SEMANTIC_FLAT = "flat";

    private final SharedPreferences sp;

    public VoiceConfig(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() { return sp; }

    // ---------------- 总开关与入口 ----------------
    public boolean enabled() { return sp.getBoolean("enabled", true); }
    public void setEnabled(boolean v) { sp.edit().putBoolean("enabled", v).apply(); }

    public boolean screenEntry() { return sp.getBoolean("screen_entry", true); }
    public void setScreenEntry(boolean v) { sp.edit().putBoolean("screen_entry", v).apply(); }

    /** 抑制原车语音：默认关闭，用户显式开启后才向 CarInput 争用 VR 键与前台。 */
    public boolean suppressStock() { return sp.getBoolean("suppress_stock", false); }
    public void setSuppressStock(boolean v) { sp.edit().putBoolean("suppress_stock", v).apply(); }

    // ---------------- 六条唤醒通道 ----------------
    public boolean channel(int index) {
        return sp.getBoolean("ch_" + index, true);
    }

    public void setChannel(int index, boolean v) {
        sp.edit().putBoolean("ch_" + index, v).apply();
    }

    // ---------------- 后端 ----------------
    public String asrBase() { return clean(sp.getString("asr_base", DEFAULT_BASE)); }
    public String llmBase() { return clean(sp.getString("llm_base", DEFAULT_BASE)); }
    /**
     * 识别模型只读不迁移：未设置过（SP 里没有 asr_model）时直接用新默认值；
     * 用户显式选过的值原样保留。旧模型提示见 {@link #legacyAsrModelInUse()}。
     */
    public String asrModel() { return clean(sp.getString("asr_model", DEFAULT_ASR_MODEL)); }
    public String llmModel() { return clean(sp.getString("llm_model", DEFAULT_LLM_MODEL)); }
    public String key() { return sp.getString("api_key", ""); }

    public void setAsrBase(String v) { sp.edit().putString("asr_base", clean(v)).apply(); }
    public void setLlmBase(String v) { sp.edit().putString("llm_base", clean(v)).apply(); }
    public void setAsrModel(String v) { sp.edit().putString("asr_model", clean(v)).apply(); }
    public void setLlmModel(String v) { sp.edit().putString("llm_model", clean(v)).apply(); }
    public void setKey(String v) { sp.edit().putString("api_key", v == null ? "" : v.trim()).apply(); }

    public boolean hasKey() { return key().length() >= 8; }

    /** 识别链路是否具备最小配置（base + model + key），缺失时本地直接给出可读提示。 */
    public boolean asrConfigured() {
        return hasKey() && !asrBase().isEmpty() && !asrModel().isEmpty();
    }

    // ---------------- 旧识别模型提示 ----------------
    /** 仍在使用旧版 SenseVoice（老装机显式选择过，或早期配置残留）。 */
    public boolean legacyAsrModelInUse() {
        String m = asrModel();
        return m.toLowerCase(java.util.Locale.US).contains("sensevoice");
    }

    /** 用户是否已经点过"不再提示"。 */
    public boolean asrModelNoticeDismissed() {
        return sp.getBoolean("asr_model_notice_dismissed", false);
    }

    public void dismissAsrModelNotice() {
        sp.edit().putBoolean("asr_model_notice_dismissed", true).apply();
    }

    /** 界面显示用：sk-****abcd，永不回显完整 key。 */
    public String maskedKey() {
        String k = key();
        if (k.isEmpty()) return "未设置";
        if (k.length() <= 8) return "****";
        return k.substring(0, 3) + "****" + k.substring(k.length() - 4);
    }

    // ---------------- 播报 ----------------
    public boolean ttsEnabled() { return sp.getBoolean("tts_enabled", true); }
    public void setTtsEnabled(boolean v) { sp.edit().putBoolean("tts_enabled", v).apply(); }

    public float ttsRate() { return sp.getFloat("tts_rate", 1.0f); }
    public void setTtsRate(float v) { sp.edit().putFloat("tts_rate", Math.max(0.6f, Math.min(1.6f, v))).apply(); }

    // ---------------- 演示/自检 ----------------
    /** 演示模式：MockAsr 回放文本 + 本地规则回答，不访问网络与麦克风。 */
    public boolean demo() { return sp.getBoolean("demo", false); }
    public void setDemo(boolean v) { sp.edit().putBoolean("demo", v).apply(); }

    // ---------------- 对话体验 ----------------
    /** 连续对话：播报结束后保留 10s 追加聆听，最多 3 次追加。默认开启。 */
    public boolean continuous() { return sp.getBoolean("continuous", true); }
    public void setContinuous(boolean v) { sp.edit().putBoolean("continuous", v).apply(); }

    /** 空态建议词：首次使用时的可点示例。默认开启。 */
    public boolean suggestions() { return sp.getBoolean("suggestions", true); }
    public void setSuggestions(boolean v) { sp.edit().putBoolean("suggestions", v).apply(); }

    // ---------------- 动效（设计基线 §10.1） ----------------
    /** 0=完整 / 1=精简 / 2=关闭。默认完整。 */
    public int motionTier() {
        int v = sp.getInt("motion_tier", 0);
        return v < 0 || v > 2 ? 0 : v;
    }
    public void setMotionTier(int v) {
        sp.edit().putInt("motion_tier", Math.max(0, Math.min(2, v))).apply();
    }

    /** 允许按掉帧自动降级（只降不升回用户手选档位）。默认开启。 */
    public boolean autoMotion() { return sp.getBoolean("auto_motion", true); }
    public void setAutoMotion(boolean v) { sp.edit().putBoolean("auto_motion", v).apply(); }

    // ---------------- 实时字幕（流式 ASR） ----------------
    /** 实时字幕总开关；关闭时聆听仍走整句识别。 */
    public boolean realtimeEnabled() { return sp.getBoolean("realtime_enabled", true); }
    public void setRealtimeEnabled(boolean v) { sp.edit().putBoolean("realtime_enabled", v).apply(); }

    /** OpenAI Realtime 兼容 WebSocket 地址；空串表示未配置（只用整句识别）。 */
    public String realtimeWs() { return clean(sp.getString("realtime_ws", "")); }
    public void setRealtimeWs(String v) { sp.edit().putString("realtime_ws", clean(v)).apply(); }

    public String realtimeModel() { return clean(sp.getString("realtime_model", "gpt-4o-mini-transcribe")); }
    public void setRealtimeModel(String v) {
        sp.edit().putString("realtime_model",
                v == null || v.trim().isEmpty() ? "gpt-4o-mini-transcribe" : v.trim()).apply();
    }

    public String realtimeLanguage() { return clean(sp.getString("realtime_language", "zh")); }
    public void setRealtimeLanguage(String v) {
        sp.edit().putString("realtime_language",
                v == null || v.trim().isEmpty() ? "zh" : v.trim()).apply();
    }

    // ---------------- SDS 语义组装 ----------------
    public String semanticMode() {
        String m = sp.getString("semantic_mode", SEMANTIC_BOTH);
        if (!SEMANTIC_SLOTS.equals(m) && !SEMANTIC_FLAT.equals(m)) return SEMANTIC_BOTH;
        return m;
    }

    public void setSemanticMode(String m) {
        if (!SEMANTIC_SLOTS.equals(m) && !SEMANTIC_FLAT.equals(m) && !SEMANTIC_BOTH.equals(m)) m = SEMANTIC_BOTH;
        sp.edit().putString("semantic_mode", m).apply();
    }

    /** 运行时覆盖的语义映射（JSON：focus → 模板），空串表示用内置默认。 */
    public String semanticOverride() { return sp.getString("semantic_override", ""); }
    public void setSemanticOverride(String json) {
        sp.edit().putString("semantic_override", json == null ? "" : json).apply();
    }

    /** 恢复内置默认（保留唤醒词，不动 Settings.System）。 */
    public void resetDefaults() {
        String key = key();
        sp.edit().clear().apply();
        setKey(key);
    }

    private static String clean(String v) {
        if (v == null) return "";
        String t = v.trim();
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }
}
