package com.janeluo.launcher.voice.asr;

/**
 * 重试分级（契约 §6）。纯 Java，可单测。
 *
 * 规则：
 *  - 网络类 / 超时 / 过载：最多 1 次重试，退避 300ms（+抖动）/ 800ms；
 *  - 429：只有 Retry-After ≤ 2s 才重试一次，否则直接降级；
 *  - 400 / 401 / 403 / 404 / 空识别 / 本地判定失败：不重试。
 */
public final class AsrRetryPolicy {

    /** 首轮 + 1 次重试。 */
    public static final int MAX_ATTEMPTS = 2;

    public static final long NETWORK_BACKOFF_MS = 300L;
    public static final long OVERLOAD_BACKOFF_MS = 800L;
    public static final long DEFAULT_RATE_LIMIT_WAIT_MS = 1000L;
    /** Retry-After 超过该值就不等，直接降级。 */
    public static final long MAX_RATE_LIMIT_WAIT_MS = 2000L;
    /** 首次尝试的整体预算：超过即不再重试。 */
    public static final long TOTAL_BUDGET_MS = 15000L;

    /**
     * @param attemptsDone 已完成的尝试次数（1 = 首轮失败后）
     * @param retryAfterMs 429 的 Retry-After（毫秒），未知传 -1
     */
    public boolean shouldRetry(int attemptsDone, AsrFailure failure, long retryAfterMs) {
        if (failure == null || attemptsDone >= MAX_ATTEMPTS) return false;
        switch (failure.kind()) {
            case NETWORK:
            case TIMEOUT:
            case OVERLOADED:
                return true;
            case RATE_LIMIT:
                long wait = retryAfterMs >= 0 ? retryAfterMs : DEFAULT_RATE_LIMIT_WAIT_MS;
                return wait <= MAX_RATE_LIMIT_WAIT_MS;
            default:
                return false;
        }
    }

    /** 下一次尝试前的等待时长。 */
    public long delayMs(AsrFailure failure, long retryAfterMs) {
        if (failure == null) return 0L;
        switch (failure.kind()) {
            case RATE_LIMIT:
                return retryAfterMs >= 0 ? retryAfterMs : DEFAULT_RATE_LIMIT_WAIT_MS;
            case OVERLOADED:
                return OVERLOAD_BACKOFF_MS;
            case NETWORK:
            case TIMEOUT:
            default:
                return NETWORK_BACKOFF_MS;
        }
    }
}
