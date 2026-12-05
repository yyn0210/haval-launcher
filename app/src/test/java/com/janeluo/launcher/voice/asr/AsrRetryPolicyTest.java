package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AsrRetryPolicyTest {

    /** nextDouble() 固定返回 0.5，抖动可预测：150→75、100→50。 */
    private final AsrRetryPolicy policy = new AsrRetryPolicy(new FixedRandom(0.5));

    private static final class FixedRandom extends Random {
        private final double v;

        FixedRandom(double v) { this.v = v; }

        @Override public double nextDouble() { return v; }
    }

    @Test public void retriesNetworkTimeoutAnd5xxOnce() {
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.NETWORK), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.TIMEOUT), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.OVERLOADED), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.fromHttp(500, "", ""), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.fromHttp(502, "", ""), -1));
        assertFalse("501 不在契约重试集合内",
                policy.shouldRetry(1, AsrFailure.fromHttp(501, "", ""), -1));
        assertFalse("507 不在契约重试集合内",
                policy.shouldRetry(1, AsrFailure.fromHttp(507, "", ""), -1));
    }

    @Test public void neverRetriesDeterministicFailures() {
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.AUTH), -1));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.BAD_REQUEST), -1));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.NOT_FOUND), -1));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.EMPTY), -1));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.TOO_SHORT), -1));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.UNCONFIGURED), -1));
    }

    @Test public void stopsAfterOneRetry() {
        assertFalse(policy.shouldRetry(AsrRetryPolicy.MAX_ATTEMPTS,
                AsrFailure.of(AsrFailure.Kind.NETWORK), -1));
    }

    @Test public void rateLimitHonoursRetryAfter() {
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), 1500));
        assertFalse(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), 5000));
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), -1));
    }

    @Test public void backoffIncludesJitter() {
        assertEquals(AsrRetryPolicy.NETWORK_BACKOFF_MS + 75,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.NETWORK), -1));
        assertEquals(AsrRetryPolicy.NETWORK_BACKOFF_MS + 75,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.TIMEOUT), -1));
        assertEquals(AsrRetryPolicy.OVERLOAD_BACKOFF_MS + 75,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.OVERLOADED), -1));
        assertEquals(AsrRetryPolicy.OVERLOAD_BACKOFF_MS + 75,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.SERVER), -1));
        assertEquals(1500L + 50, policy.delayMs(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), 1500));
    }

    @Test public void defaultPolicyJitterStaysWithinBounds() {
        AsrRetryPolicy p = new AsrRetryPolicy(new Random(7));
        for (int i = 0; i < 200; i++) {
            long d = p.delayMs(AsrFailure.of(AsrFailure.Kind.NETWORK), -1);
            assertTrue(d >= AsrRetryPolicy.NETWORK_BACKOFF_MS);
            assertTrue(d < AsrRetryPolicy.NETWORK_BACKOFF_MS + AsrRetryPolicy.MAX_JITTER_MS);
        }
    }

    @Test public void budgetGateRequiresRoomForMeaningfulAttempt() {
        // 首轮 12s 超时后：15s - 12s = 3s，扣除退避后不足 4s → 不再重试
        assertFalse(policy.fitsBudget(3000L, 375L));
        // 首轮 503 立刻返回：预算充足 → 重试
        assertTrue(policy.fitsBudget(15000L, 875L));
    }
}
