package com.janeluo.launcher.voice.audio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** F9 pending-grant：grant 前 cancel，grant 回来必须立刻失效。 */
public class RecordFocusGateTest {

    @Test public void cancelBeforeGrantInvalidatesPendingRequest() {
        RecordFocusGate gate = new RecordFocusGate();
        int req = gate.begin();
        gate.cancel();                 // 用户在 grant 返回前关闭/打断
        assertFalse("迟到的 grant 必须被拒绝", gate.grant(req));
        assertFalse("焦点不能留在手里", gate.holds());
    }

    @Test public void nextStartCanAcquireAfterCancelledPendingGrant() {
        RecordFocusGate gate = new RecordFocusGate();
        int first = gate.begin();
        gate.cancel();
        assertFalse(gate.grant(first));

        int second = gate.begin();
        assertTrue(gate.grant(second));
        assertTrue(gate.holds());
    }

    @Test public void normalGrantThenReleaseIsIdempotent() {
        RecordFocusGate gate = new RecordFocusGate();
        int req = gate.begin();
        assertTrue(gate.grant(req));
        gate.cancel();
        gate.cancel();
        assertFalse(gate.holds());
    }

    @Test public void newerRequestInvalidatesOlderGrant() {
        RecordFocusGate gate = new RecordFocusGate();
        int first = gate.begin();
        int second = gate.begin();
        assertFalse("旧请求的 grant 不得生效", gate.grant(first));
        assertTrue(gate.grant(second));
    }
}
