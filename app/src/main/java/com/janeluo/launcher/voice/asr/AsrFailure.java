package com.janeluo.launcher.voice.asr;

/**
 * ASR 失败分类与车机提示映射（契约 §7）。
 *
 * 纯 Java，无 android 依赖，便于单测。上游只允许把"状态码 + 厂商 code"传进来，
 * 不携带音频内容；detail 只用于诊断日志，禁止直接展示给用户。
 */
public final class AsrFailure {

    public enum Kind {
        /** 未失败。 */
        NONE,
        /** 没配 base/model/key（本地判定，不发请求）。 */
        UNCONFIGURED,
        /** 音频过短（本地判定，不发请求）。 */
        TOO_SHORT,
        /** 401/403：Key 无效、欠费或无权限。 */
        AUTH,
        /** 400：请求体/文件不合法。 */
        BAD_REQUEST,
        /** 404：端点或模型名错。 */
        NOT_FOUND,
        /** 429：TPM/RPM 限流。 */
        RATE_LIMIT,
        /** 503 / 50505：模型过载。 */
        OVERLOADED,
        /** 504 或读超时。 */
        TIMEOUT,
        /** 连接失败、DNS、TLS 等网络类。 */
        NETWORK,
        /** 其它 5xx。 */
        SERVER,
        /** 200 但没有识别文本。 */
        EMPTY,
        /** 用户取消/会话被接管（不提示）。 */
        CANCELLED
    }

    private final Kind kind;
    private final int httpCode;
    private final String providerCode;
    private final String detail;

    private AsrFailure(Kind kind, int httpCode, String providerCode, String detail) {
        this.kind = kind;
        this.httpCode = httpCode;
        this.providerCode = providerCode == null ? "" : providerCode;
        this.detail = detail == null ? "" : sanitize(detail);
    }

    public static AsrFailure of(Kind kind) {
        return new AsrFailure(kind, 0, "", "");
    }

    public static AsrFailure of(Kind kind, String detail) {
        return new AsrFailure(kind, 0, "", detail);
    }

    /** 本地判定：音频不足 1KB（约 32ms），录音没起来或全静音。 */
    public static AsrFailure tooShort(int bytes) {
        return new AsrFailure(Kind.TOO_SHORT, 0, "", "bytes=" + bytes);
    }

    public static AsrFailure cancelled() {
        return new AsrFailure(Kind.CANCELLED, 0, "", "");
    }

    /**
     * HTTP 状态码 → 失败分类。
     *
     * @param httpCode   HTTP 状态码（>=400）
     * @param providerCode 响应体里的 {@code code} 字段（可为空）
     * @param providerMsg  响应体里的 {@code message}（只入诊断，不展示）
     */
    public static AsrFailure fromHttp(int httpCode, String providerCode, String providerMsg) {
        Kind kind;
        switch (httpCode) {
            case 400:
                kind = Kind.BAD_REQUEST;
                break;
            case 401:
            case 403:
                kind = Kind.AUTH;
                break;
            case 404:
                kind = Kind.NOT_FOUND;
                break;
            case 429:
                kind = Kind.RATE_LIMIT;
                break;
            case 503:
                kind = Kind.OVERLOADED;
                break;
            case 504:
                kind = Kind.TIMEOUT;
                break;
            default:
                kind = httpCode >= 500 ? Kind.SERVER : Kind.BAD_REQUEST;
                break;
        }
        // 厂商用 200 包错误体时由调用方转 400，这里只看 50505 作为过载补充
        if ("50505".equals(providerCode)) kind = Kind.OVERLOADED;
        return new AsrFailure(kind, httpCode, providerCode, providerMsg);
    }

    public Kind kind() { return kind; }

    public int httpCode() { return httpCode; }

    public String providerCode() { return providerCode; }

    /** 诊断日志用（已截断、去换行），不得直接展示给用户。 */
    public String detail() { return detail; }

    /** 是否属于"网络/服务端暂时不可用"，用于熔断与离线降级。 */
    public boolean connectivity() {
        return kind == Kind.NETWORK || kind == Kind.TIMEOUT
                || kind == Kind.OVERLOADED || kind == Kind.RATE_LIMIT
                || kind == Kind.SERVER;
    }

    /** 车机提示：单行、≤14 字、不弹模态框。 */
    public String userMessage() {
        switch (kind) {
            case UNCONFIGURED:
                return "识别服务未配置";
            case AUTH:
                return "语音服务未配置";
            case NOT_FOUND:
                return "语音服务异常";
            case RATE_LIMIT:
                return "语音服务有点忙";
            case OVERLOADED:
                return "语音服务繁忙，稍后再试";
            case TIMEOUT:
                return "网络慢，再说一次";
            case NETWORK:
                return "当前没有网络";
            case SERVER:
                return "语音服务异常";
            case EMPTY:
            case TOO_SHORT:
            case BAD_REQUEST:
                return "没听清，再说一次";
            case CANCELLED:
                return "";
            case NONE:
            default:
                return "刚才没处理成功";
        }
    }

    /** 是否需要"再说一次"式重试引导（错误态卡片）。 */
    public boolean retryableByVoice() {
        return kind != Kind.CANCELLED && kind != Kind.UNCONFIGURED && kind != Kind.AUTH;
    }

    @Override public String toString() {
        return "AsrFailure{" + kind + ", http=" + httpCode
                + (providerCode.isEmpty() ? "" : ", code=" + providerCode)
                + (detail.isEmpty() ? "" : ", detail=" + detail) + "}";
    }

    private static String sanitize(String s) {
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > 120 ? t.substring(0, 120) + "…" : t;
    }
}
