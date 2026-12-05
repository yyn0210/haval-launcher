package com.janeluo.launcher.voice.asr;

/** 一次 ASR HTTP 调用的原始结果（纯 Java，脱离 HttpLite 便于单测）。 */
public final class AsrHttpResponse {

    public final int code;
    public final String body;
    /** 响应头 {@code x-siliconcloud-trace-id}，仅用于诊断，可为空。 */
    public final String traceId;
    /** 429 的 Retry-After（毫秒），无法解析时为 -1。 */
    public final long retryAfterMs;

    public AsrHttpResponse(int code, String body, String traceId, long retryAfterMs) {
        this.code = code;
        this.body = body == null ? "" : body;
        this.traceId = traceId == null ? "" : traceId;
        this.retryAfterMs = retryAfterMs;
    }
}
