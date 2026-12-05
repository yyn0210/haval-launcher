package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class AsrCircuitBreakerTest {

    private static final long COOLDOWN = 60_000L;

    @Test public void opensAfterThresholdRealFailures() {
        long[] now = {1000L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, COOLDOWN, () -> now[0]);
        assertFalse(b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK)));
        assertFalse(b.isOpen());
        assertTrue(b.onFailure(AsrFailure.of(AsrFailure.Kind.TIMEOUT)));
        assertTrue(b.isOpen());
    }

    @Test public void nonConnectivityFailuresDoNotOpen() {
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, COOLDOWN, () -> 1000L);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.AUTH));
        b.onFailure(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST));
        b.onFailure(AsrFailure.of(AsrFailure.Kind.EMPTY));
        assertFalse(b.isOpen());
        assertFalse(b.onFailure(AsrFailure.of(AsrFailure.Kind.AUTH)));
    }

    /**
     * 回归：审查复现的“每 30s 跳过一次，t=150s 仍 open”。
     * 跳过分支不喂熔断器；即使有在途失败晚归，也不能续期。
     */
    @Test public void failuresWhileOpenDoNotExtendCooldown() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertTrue(b.isOpen());

        // 模拟 30s 时一条晚归的失败，不允许把冷却推到 90s
        now[0] = 30_000L;
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertTrue(b.isOpen());

        now[0] = 60_000L; // 原冷却到期，应允许探针
        assertFalse("熔断不应被跳过/晚归失败续期", b.isOpen());
    }

    @Test public void halfOpenAllowsExactlyOneProbe() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.OVERLOADED));

        now[0] = COOLDOWN;
        assertFalse("冷却结束放行探针", b.isOpen());
        assertTrue("探针在途时继续跳过其它请求", b.isOpen());

        b.onSuccess();
        assertFalse("探针成功即恢复", b.isOpen());
        assertFalse(b.isOpen());
    }

    /** P1：半开探针收到确定性失败（400/401/空识别）→ 服务可达，直接 CLOSED，不空占 15s。 */
    @Test public void deterministicFailureInHalfOpenClosesImmediately() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));

        now[0] = COOLDOWN;
        assertFalse("冷却结束放行探针", b.isOpen());
        assertFalse("确定性失败不应重新打开", b.onFailure(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST)));
        assertFalse("应立即恢复，而不是继续跳过 15s", b.isOpen());
        assertEquals(0, b.consecutiveFailures());
    }

    @Test public void unauthorizedProbeClosesBreakerToo() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.TIMEOUT));

        now[0] = COOLDOWN;
        assertFalse(b.isOpen()); // 放行探针
        assertFalse("401 属于确定性失败，应走同一分支转 CLOSED",
                b.onFailure(AsrFailure.fromHttp(401, "", "")));
        assertFalse(b.isOpen());
    }

    @Test public void emptyTranscriptProbeClosesBreakerToo() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));

        now[0] = COOLDOWN;
        assertFalse(b.isOpen());
        assertFalse("空识别属于确定性失败，应转 CLOSED",
                b.onFailure(AsrFailure.of(AsrFailure.Kind.EMPTY)));
        assertFalse(b.isOpen());
    }

    @Test public void failedProbeReopensImmediately() {        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));

        now[0] = COOLDOWN;
        assertFalse(b.isOpen()); // 半开，探针发出
        b.onFailure(AsrFailure.of(AsrFailure.Kind.TIMEOUT)); // 探针失败
        assertTrue(b.isOpen());
        now[0] = COOLDOWN + COOLDOWN - 1;
        assertTrue(b.isOpen());
    }

    @Test public void abandonedProbeDoesNotBlockForever() {
        long[] now = {0L};
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, 5_000L, 15_000L, () -> now[0]);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));

        now[0] = 5_000L;
        assertFalse(b.isOpen()); // 探针 1
        assertTrue(b.isOpen());  // 探针在途
        now[0] = 5_000L + 15_000L; // 探针超时未回
        assertFalse("探针超时后允许下一个", b.isOpen());
    }

    @Test public void remembersLastFailureForSkipMessage() {
        AsrCircuitBreaker b = new AsrCircuitBreaker(1, COOLDOWN, () -> 0L);
        b.onFailure(AsrFailure.fromHttp(503, "50505", "overloaded"));
        assertTrue(b.isOpen());
        assertNotNull(b.lastFailure());
        assertEquals(AsrFailure.Kind.OVERLOADED, b.lastFailure().kind());
        assertEquals("语音服务繁忙", b.lastFailure().userMessage());
    }

    @Test public void successResetsCounters() {
        AsrCircuitBreaker b = new AsrCircuitBreaker(2, COOLDOWN, () -> 1000L);
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        b.onSuccess();
        b.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertFalse(b.isOpen());
        assertEquals(1, b.consecutiveFailures());
    }
}
