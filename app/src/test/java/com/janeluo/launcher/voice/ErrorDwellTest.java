package com.janeluo.launcher.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 错误态 5s 停留 + 任意操作可打断（项目经理 2026-12-05 决策）。
 */
public class ErrorDwellTest {

    @Test public void staysForFiveSeconds() {
        ErrorDwell d = new ErrorDwell();
        d.start(1000L);
        assertTrue(d.active());
        assertFalse("4.999s 还不能收起", d.shouldDismiss(1000L + 4999L));
        assertTrue("满 5s 允许自动收起", d.shouldDismiss(1000L + 5000L));
    }

    @Test public void anyUserActionCancelsEvenAfterDeadline() {
        ErrorDwell d = new ErrorDwell();
        d.start(0L);
        d.cancel();
        assertFalse(d.active());
        assertFalse("已打断的错误态不得自动收起", d.shouldDismiss(60_000L));
    }

    @Test public void restartingRefreshesTheWindow() {
        ErrorDwell d = new ErrorDwell();
        d.start(0L);
        d.start(4000L);
        assertFalse(d.shouldDismiss(5000L));
        assertTrue(d.shouldDismiss(9000L));
    }

    @Test public void durationMatchesDesignBaseline() {
        assertEquals(5000L, ErrorDwell.DURATION_MS);
    }
}
