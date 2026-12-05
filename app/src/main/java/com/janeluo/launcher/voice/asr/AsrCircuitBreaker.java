package com.janeluo.launcher.voice.asr;

/**
 * 云端 ASR 熔断器（契约 v1.1 §6/§7）。
 *
 * 状态机：
 *  - CLOSED：连续 {@code threshold} 次“网络/服务端暂时不可用”失败 → OPEN(now+cooldown)；
 *  - OPEN：直接跳过云端；**在途失败不会续期**，冷却结束进入半开；
 *  - HALF_OPEN：只放行一个探针请求；探针成功 → CLOSED 且计数清零；
 *    探针失败 → 立即重新 OPEN(cooldown)；探针超时未回（被取消）→ {@code probeTimeoutMs}
 *    后允许下一个探针，避免永久卡死。
 *
 * 确定性失败（400/401/空识别等）不计数，避免把配置错误误判成断网。
 */
public final class AsrCircuitBreaker {

    public static final int DEFAULT_THRESHOLD = 2;
    public static final long DEFAULT_COOLDOWN_MS = 60_000L;
    /** 探针最长占用时间；超时视为未回来，允许下一个探针（与 ASR 15s 预算对齐）。 */
    public static final long DEFAULT_PROBE_TIMEOUT_MS = 15_000L;

    private enum State { CLOSED, OPEN, HALF_OPEN }

    private final int threshold;
    private final long cooldownMs;
    private final long probeTimeoutMs;
    private final java.util.function.LongSupplier clock;

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openUntilMs;
    private long probeStartedMs;
    private AsrFailure lastFailure;

    public AsrCircuitBreaker() {
        this(DEFAULT_THRESHOLD, DEFAULT_COOLDOWN_MS, DEFAULT_PROBE_TIMEOUT_MS,
                System::currentTimeMillis);
    }

    public AsrCircuitBreaker(int threshold, long cooldownMs, java.util.function.LongSupplier clock) {
        this(threshold, cooldownMs, DEFAULT_PROBE_TIMEOUT_MS, clock);
    }

    public AsrCircuitBreaker(int threshold, long cooldownMs, long probeTimeoutMs,
                             java.util.function.LongSupplier clock) {
        this.threshold = Math.max(1, threshold);
        this.cooldownMs = Math.max(0L, cooldownMs);
        this.probeTimeoutMs = Math.max(1000L, probeTimeoutMs);
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    /**
     * 是否应跳过云端。
     *
     * 注意：本方法有副作用（OPEN 到期转 HALF_OPEN、占用探针名额），
     * 调用方应只在“准备发起请求”时调用一次，不要用于状态查询。
     */
    public synchronized boolean isOpen() {
        long now = clock.getAsLong();
        switch (state) {
            case CLOSED:
                return false;
            case OPEN:
                if (now < openUntilMs) return true;
                // 冷却结束：半开，放行且只放行这一个探针
                state = State.HALF_OPEN;
                probeStartedMs = now;
                return false;
            case HALF_OPEN:
                if (now - probeStartedMs >= probeTimeoutMs) {
                    // 上一个探针没回来（取消/卡死）：允许换一个探针
                    probeStartedMs = now;
                    return false;
                }
                return true;
            default:
                return false;
        }
    }

    public synchronized void onSuccess() {
        state = State.CLOSED;
        consecutiveFailures = 0;
        openUntilMs = 0L;
        lastFailure = null;
    }

    /**
     * 记录一次**真实发起过**的请求失败。跳过分支不要调用本方法。
     *
     * @return 调用后是否处于跳过状态
     */
    public synchronized boolean onFailure(AsrFailure failure) {
        if (failure == null || failure.kind() == AsrFailure.Kind.CANCELLED) {
            return state != State.CLOSED;
        }
        if (!failure.connectivity()) {
            // 半开探针收到 400/401/空识别这类确定性失败：服务是可达的，
            // 直接转 CLOSED，别让探针名额空占 15s。
            if (state == State.HALF_OPEN) {
                state = State.CLOSED;
                consecutiveFailures = 0;
                openUntilMs = 0L;
                lastFailure = null;
            }
            return state != State.CLOSED;
        }
        long now = clock.getAsLong();
        lastFailure = failure;
        if (state == State.HALF_OPEN) {
            // 探针失败：立即重新打开，且不依赖阈值
            state = State.OPEN;
            openUntilMs = now + cooldownMs;
            consecutiveFailures = threshold;
            return true;
        }
        if (state == State.OPEN) {
            // 熔断中收到的失败（例如在途请求晚归）：不续期
            return true;
        }
        consecutiveFailures++;
        if (consecutiveFailures >= threshold) {
            state = State.OPEN;
            openUntilMs = now + cooldownMs;
            return true;
        }
        return false;
    }

    /** 熔断前最近一次真实失败，用于跳过时沿用正确文案。 */
    public synchronized AsrFailure lastFailure() {
        return lastFailure;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized void reset() {
        state = State.CLOSED;
        consecutiveFailures = 0;
        openUntilMs = 0L;
        probeStartedMs = 0L;
        lastFailure = null;
    }
}
