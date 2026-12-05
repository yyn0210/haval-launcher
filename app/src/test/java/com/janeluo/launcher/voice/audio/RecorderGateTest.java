package com.janeluo.launcher.voice.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** E1 口径：第二次按键要提交识别，不能丢掉这一轮录音。 */
public class RecorderGateTest {

    @Test public void submitKeepsCurrentGenerationValid() {
        RecorderGate gate = new RecorderGate();
        int gen = gate.start();
        gate.submit(); // stopForSubmit：不递增
        assertTrue("提交路径必须放行当前代的 onFinished", gate.accepts(gen));
        assertEquals(gen, gate.current());
    }

    @Test public void cancelInvalidatesCurrentGeneration() {
        RecorderGate gate = new RecorderGate();
        int gen = gate.start();
        gate.cancel();
        assertFalse("取消后旧录音不得提交", gate.accepts(gen));
    }

    @Test public void newStartInvalidatesPreviousGeneration() {
        RecorderGate gate = new RecorderGate();
        int first = gate.start();
        int second = gate.start();
        assertFalse(gate.accepts(first));
        assertTrue(gate.accepts(second));
    }

    @Test public void submitDoesNotReviveCancelledGeneration() {
        RecorderGate gate = new RecorderGate();
        int gen = gate.start();
        gate.cancel();
        gate.submit();
        assertFalse(gate.accepts(gen));
    }
}
