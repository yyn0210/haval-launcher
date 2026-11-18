package com.janeluo.launcher.voice.llm;

import com.janeluo.launcher.voice.VoiceConfig;

/** LLM 调用参数（从 {@link VoiceConfig} 读取，不单独落盘）。 */
public final class LlmConfig {
    /** 首字超时：超过 8s 中止（A5）。 */
    public static final long FIRST_TOKEN_TIMEOUT_MS = 8000L;
    /** 单轮总时长上限 30s。 */
    public static final long TOTAL_TIMEOUT_MS = 30000L;

    public String baseUrl;
    public String apiKey;
    public String model;
    public float temperature = 0.3f;

    public static LlmConfig from(VoiceConfig cfg) {
        LlmConfig c = new LlmConfig();
        c.baseUrl = cfg.llmBase();
        c.apiKey = cfg.key();
        c.model = cfg.llmModel();
        return c;
    }

    public boolean usable() {
        return baseUrl != null && !baseUrl.isEmpty()
                && apiKey != null && apiKey.length() >= 8
                && model != null && !model.isEmpty();
    }
}
