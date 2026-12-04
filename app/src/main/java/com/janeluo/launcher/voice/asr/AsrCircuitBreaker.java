package com.janeluo.launcher.voice.asr;

/**
 * 云端 ASR 熔断器（契约 §6/§7 降级阶梯）。
 *
 * 只对"网络/服务端暂时不可用"计数（{@link AsrFailure#connectivity()}），
 * 400/401/空识别等确定性失败不计入，避免把配置错误误判成断网。
 * 连续 {@code threshold} 次失败后打开 {@code cooldownMs}，期间跳过云端直接走本地降级，
 * 冷却结束自动半开（下一次成功即清零）。
 */
public final class AsrCircuitBreaker {

    public static final int DEFAULT_THRESHOLD = 2;
    public static final long DEFAULT_COOLDOWN_MS = 60_000L;

    private final int threshold;
    private final long cooldownMs;
    private final java.util.function.LongSupplier clock;

    private int consecutiveFailures;
    private long openUntilMs;

    public AsrCircuitBreaker() {
        this(DEFAULT_THRESHOLD, DEFAULT_COOLDOWN_MS, System::currentTimeMillis);
    }

    public AsrCircuitBreaker(int threshold, long cooldownMs, java.util.function.LongSupplier clock) {
        this.threshold = Math.max(1, threshold);
        this.cooldownMs = Math.max(0L, cooldownMs);
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    /** 熔断中则跳过云端；冷却到期自动恢复。 */
    public synchronized boolean isOpen() {
        if (openUntilMs == 0L) return false;
        if (clock.getAsLong() >= openUntilMs) {
            // 半开：允许一次重试，失败会重新计数
            openUntilMs = 0L;
            consecutiveFailures = 0;
            return false;
        }
        return true;
    }

    public synchronized void onSuccess() {
        consecutiveFailures = 0;
        openUntilMs = 0L;
    }

    /** @return 失败计入后是否处于打开状态 */
    public synchronized boolean onFailure(AsrFailure failure) {
        if (failure == null || !failure.connectivity()) return openUntilMs != 0L;
        consecutiveFailures++;
        if (consecutiveFailures >= threshold) {
            openUntilMs = clock.getAsLong() + cooldownMs;
        }
        return openUntilMs != 0L;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized void reset() {
        consecutiveFailures = 0;
        openUntilMs = 0L;
    }
}
