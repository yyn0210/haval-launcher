package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AsrCircuitBreakerTest {

    @Test public void opensAfterThresholdConnectivityFailures() {
        long[] now = {1000L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, 60_000L, () -> now[0]);
        assertFalse(b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK)));
        assertFalse(b.isOpen());
        assertTrue(b.onFailure(AsrFailure.of(AsrFailure.Kind.TIMEOUT)));
        assertTrue(b.isOpen());
    }

    @Test public void nonConnectivityFailuresDoNotOpen() {
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, 60_000L, () -> 1000L);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.AUTH));
        b.onFailure(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST));
        b.onFailure(AsrFailure.of(AsrFailure.Kind.EMPTY));
        assertFalse(b.isOpen());
        assertFalse(b.onFailure(AsrFailure.of(AsrFailure.Kind.AUTH)));
    }

    @Test public void cooldownReopensToHalfOpen() {
        long[] now = {1000L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, 5_000L, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertTrue(b.isOpen());
        now[0] += 4_999L;
        assertTrue(b.isOpen());
        now[0] += 2L; // 冷却到期
        assertFalse(b.isOpen());
        assertFalse(b.isOpen());
    }

    @Test public void successResetsCounters() {
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, 60_000L, () -> 1000L);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        b.onSuccess();
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertFalse(b.isOpen());
    }
}
