package com.janeluo.launcher.voice.asr;

/**
 * ASR 失败分类与车机提示映射（契约 v1.1 §7）。
 *
 * 纯 Java，无 android 依赖，便于单测。上游只允许把"状态码 + 厂商 code"传进来，
 * 不携带音频内容；detail 只在 debug 构建的日志里输出（见 {@link #setDebugDetail(boolean)}），
 * 提示文案统一 ≤14 字，不在文案里塞操作指引。
 */
public final class AsrFailure {

    private static volatile boolean debugDetail = false;

    /** 由 App 在启动时按 BuildConfig.DEBUG 设置；单测默认关闭。 */
    public static void setDebugDetail(boolean on) {
        debugDetail = on;
    }

    public static boolean debugDetail() {
        return debugDetail;
    }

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
        /** 其它 5xx（500/502 等）。 */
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
     * @param httpCode     HTTP 状态码（>=400）
     * @param providerCode 响应体里的 {@code code} 字段（可为空）
     * @param providerMsg  响应体里的 {@code message}（只入 debug 日志，不展示）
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
        if ("50505".equals(providerCode)) kind = Kind.OVERLOADED;
        return new AsrFailure(kind, httpCode, providerCode, providerMsg);
    }

    /**
     * 2xx 却带错误体（硅基流动部分网关返回 {@code {"code":20012,...}}）：
     * 按错误体处理，不能降级成"空识别"；保留原始 HTTP 状态码（200）以便追单。
     */
    public static AsrFailure fromVendorBody(int httpCode, String providerCode, String providerMsg) {
        Kind kind = "50505".equals(providerCode) ? Kind.OVERLOADED : Kind.BAD_REQUEST;
        return new AsrFailure(kind, httpCode, providerCode, providerMsg);
    }

    public Kind kind() { return kind; }

    public int httpCode() { return httpCode; }

    public String providerCode() { return providerCode; }

    /** 完整诊断串（含厂商 message），仅 debug 构建可直接输出。 */
    public String detail() { return detail; }

    /** 发布构建的日志口径：不输出厂商 message（可能含请求片段）。 */
    public String detailForLog() { return debugDetail ? detail : ""; }

    /** 是否属于"网络/服务端暂时不可用"，用于熔断与离线降级。 */
    public boolean connectivity() {
        return kind == Kind.NETWORK || kind == Kind.TIMEOUT
                || kind == Kind.OVERLOADED || kind == Kind.RATE_LIMIT
                || kind == Kind.SERVER;
    }

    /**
     * 契约 v1.1 §6：只对 500/502/503/504 与网络类重试；
     * 501/505/507 等其它 5xx 归 SERVER 但不重试。
     */
    public boolean retryable() {
        switch (kind) {
            case NETWORK:
            case TIMEOUT:
            case OVERLOADED:
            case RATE_LIMIT:
                return true;
            case SERVER:
                return httpCode == 500 || httpCode == 502;
            default:
                return false;
        }
    }

    /** 车机提示：单行、≤14 字、不弹模态框、不塞操作指引。 */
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
                return "语音服务繁忙";
            case TIMEOUT:
                return "网络慢，再说一次";
            case NETWORK:
                return "没有网络，请用原车语音";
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
        StringBuilder sb = new StringBuilder("AsrFailure{").append(kind)
                .append(", http=").append(httpCode);
        if (!providerCode.isEmpty()) sb.append(", code=").append(providerCode);
        if (debugDetail && !detail.isEmpty()) sb.append(", detail=").append(detail);
        return sb.append('}').toString();
    }

    private static String sanitize(String s) {
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > 120 ? t.substring(0, 120) + "…" : t;
    }
}
