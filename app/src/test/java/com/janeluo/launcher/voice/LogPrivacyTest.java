package com.janeluo.launcher.voice;

import com.janeluo.launcher.voice.asr.AsrFailure;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LogPrivacyTest {

    @After public void resetDebug() {
        AsrFailure.setDebugDetail(false);
    }

    @Test public void textHintNeverContainsOriginalText() {
        String hint = LogPrivacy.textHint("partial", "导航去沈阳北站");
        assertEquals("partial len=7", hint);
        assertFalse(hint.contains("沈阳"));
    }

    @Test public void nullTextIsZeroLength() {
        assertEquals("用户 len=0", LogPrivacy.textHint("用户", null));
    }

    @Test public void failureHidesVendorMessageInRelease() {
        AsrFailure f = AsrFailure.of(AsrFailure.Kind.NETWORK, "socket reset at 10.0.0.2");
        String s = LogPrivacy.failure(f);
        assertTrue(s.contains("NETWORK"));
        assertFalse(s.contains("10.0.0.2"));
    }

    @Test public void failureShowsDetailInDebugOnly() {
        AsrFailure f = AsrFailure.of(AsrFailure.Kind.NETWORK, "socket reset");
        AsrFailure.setDebugDetail(true);
        assertTrue(LogPrivacy.failure(f).contains("socket reset"));
        AsrFailure.setDebugDetail(false);
        assertFalse(LogPrivacy.failure(f).contains("socket reset"));
    }
}
