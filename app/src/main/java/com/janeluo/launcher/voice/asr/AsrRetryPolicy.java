package com.janeluo.launcher.voice.asr;

import java.util.Random;

/**
 * 重试分级（契约 v1.1 §6）。纯 Java，可单测。
 *
 * 规则：
 *  - 网络类 / 超时 / 500 / 502 / 503 / 504：最多 1 次重试，退避带抖动；
 *  - 429：只有 Retry-After ≤ 2s 才重试一次，否则直接降级；
 *  - 400 / 401 / 403 / 404 / 空识别 / 本地判定失败：不重试；
 *  - 15s 是硬总预算：剩余预算不足以完成一次有意义的尝试时，不再发起重试。
 */
public final class AsrRetryPolicy {

    /** 首轮 + 1 次重试。 */
    public static final int MAX_ATTEMPTS = 2;

    public static final long NETWORK_BACKOFF_MS = 300L;
    public static final long OVERLOAD_BACKOFF_MS = 800L;
    public static final long MAX_JITTER_MS = 150L;
    public static final long DEFAULT_RATE_LIMIT_WAIT_MS = 1000L;
    /** Retry-After 超过该值就不等，直接降级。 */
    public static final long MAX_RATE_LIMIT_WAIT_MS = 2000L;
    /** 首次尝试的整体硬预算。 */
    public static final long TOTAL_BUDGET_MS = 15000L;
    /**
     * 一次重试至少要有这么多剩余预算才值得发：连接 + 推理 + 回包。
     * 首轮 12s 读超时后剩余不足，直接放弃重试。
     */
    public static final long MIN_ATTEMPT_BUDGET_MS = 4000L;

    /** 单次读超时上限（实际会再被剩余预算压缩）。 */
    public static final long READ_TIMEOUT_CAP_MS = 12000L;
    /** 单次连接超时上限（实际会再被剩余预算压缩）。 */
    public static final long CONNECT_TIMEOUT_CAP_MS = 5000L;

    private final Random random;

    public AsrRetryPolicy() {
        this(new Random());
    }

    /** 注入 Random 便于单测固定抖动。 */
    public AsrRetryPolicy(Random random) {
        this.random = random == null ? new Random() : random;
    }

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
            case SERVER:
                return true;
            case RATE_LIMIT:
                long wait = retryAfterMs >= 0 ? retryAfterMs : DEFAULT_RATE_LIMIT_WAIT_MS;
                return wait <= MAX_RATE_LIMIT_WAIT_MS;
            default:
                return false;
        }
    }

    /** 下一次尝试前的等待时长（含抖动）。 */
    public long delayMs(AsrFailure failure, long retryAfterMs) {
        if (failure == null) return 0L;
        switch (failure.kind()) {
            case RATE_LIMIT:
                return (retryAfterMs >= 0 ? retryAfterMs : DEFAULT_RATE_LIMIT_WAIT_MS)
                        + jitter(100L);
            case OVERLOADED:
            case SERVER:
                return OVERLOAD_BACKOFF_MS + jitter(MAX_JITTER_MS);
            case NETWORK:
            case TIMEOUT:
            default:
                return NETWORK_BACKOFF_MS + jitter(MAX_JITTER_MS);
        }
    }

    /** 剩余预算是否还够一次重试（扣除退避后至少还剩 MIN_ATTEMPT_BUDGET_MS）。 */
    public boolean fitsBudget(long remainingMs, long delayMs) {
        return remainingMs - delayMs >= MIN_ATTEMPT_BUDGET_MS;
    }

    private long jitter(long maxMs) {
        if (maxMs <= 0L) return 0L;
        return (long) (random.nextDouble() * maxMs);
    }
}
