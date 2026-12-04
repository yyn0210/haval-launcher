package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AsrRetryPolicyTest {

    private final AsrRetryPolicy policy = new AsrRetryPolicy();

    @Test public void retriesNetworkAndTimeoutOnce() {
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.NETWORK), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.TIMEOUT), -1));
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.OVERLOADED), -1));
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
        // 没有 Retry-After 时按 1s 处理，允许一次
        assertTrue(policy.shouldRetry(1, AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), -1));
    }

    @Test public void backoffPerKind() {
        assertEquals(AsrRetryPolicy.NETWORK_BACKOFF_MS,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.NETWORK), -1));
        assertEquals(AsrRetryPolicy.NETWORK_BACKOFF_MS,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.TIMEOUT), -1));
        assertEquals(AsrRetryPolicy.OVERLOAD_BACKOFF_MS,
                policy.delayMs(AsrFailure.of(AsrFailure.Kind.OVERLOADED), -1));
        assertEquals(1500L, policy.delayMs(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT), 1500));
    }
}
