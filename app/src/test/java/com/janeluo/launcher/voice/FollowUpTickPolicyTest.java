package com.janeluo.launcher.voice;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.janeluo.launcher.data.VoiceState;

import org.junit.Test;

/** E8：追加窗口不能被瞬态阶段作废；无人声必须静默收起。 */
public class FollowUpTickPolicyTest {

    @Test public void thinkingOrSpeakingDoNotAbortWindow() {
        assertFalse(FollowUpTickPolicy.aborted(VoiceState.THINKING));
        assertFalse(FollowUpTickPolicy.aborted(VoiceState.SPEAKING));
        assertFalse(FollowUpTickPolicy.aborted(VoiceState.WAKING));
        assertFalse(FollowUpTickPolicy.aborted(VoiceState.LISTENING));
    }

    @Test public void idleOrErrorAbortWindow() {
        assertTrue(FollowUpTickPolicy.aborted(VoiceState.IDLE));
        assertTrue(FollowUpTickPolicy.aborted(VoiceState.ERROR));
    }

    @Test public void deadlineExpires() {
        assertFalse(FollowUpTickPolicy.expired(1000L, 2000L));
        assertTrue(FollowUpTickPolicy.expired(2000L, 2000L));
        assertTrue(FollowUpTickPolicy.expired(2001L, 2000L));
    }

    @Test public void noSpeechInFollowUpClosesSilently() {
        assertTrue(FollowUpTickPolicy.silentCloseOnNoSpeech(true));
        assertFalse(FollowUpTickPolicy.silentCloseOnNoSpeech(false));
    }
}
