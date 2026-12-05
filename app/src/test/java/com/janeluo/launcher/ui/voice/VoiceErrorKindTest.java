package com.janeluo.launcher.ui.voice;

import static org.junit.Assert.assertEquals;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.voice.asr.AsrFailure;
import com.janeluo.launcher.voice.audio.RecorderFailure;

import org.junit.Test;

/** 显式错误映射：不依赖任何提示文案。 */
public class VoiceErrorKindTest {

    @Test public void networkAndTimeoutAreNetwork() {
        assertEquals(VoiceState.ERR_NET, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.NETWORK)));
        assertEquals(VoiceState.ERR_NET, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.TIMEOUT)));
    }

    @Test public void asrLocalFailuresAreNotRecognized() {
        assertEquals(VoiceState.ERR_ASR, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.EMPTY)));
        assertEquals(VoiceState.ERR_ASR, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.TOO_SHORT)));
        assertEquals(VoiceState.ERR_ASR, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST)));
    }

    @Test public void configFailuresGoToSettingsNotRetry() {
        assertEquals(VoiceState.ERR_CONFIG, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.AUTH)));
        assertEquals(VoiceState.ERR_CONFIG,
                VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.UNCONFIGURED)));
        assertEquals(VoiceState.ERR_CONFIG,
                VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.NOT_FOUND)));
    }

    @Test public void serviceSideFailuresAreService() {
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.OVERLOADED)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.SERVER)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.fromHttp(500, "", "")));
    }

    @Test public void noneAndCancelledAreNoError() {
        assertEquals(VoiceState.ERR_NONE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.NONE)));
        assertEquals(VoiceState.ERR_NONE, VoiceErrorKind.of(AsrFailure.cancelled()));
    }

    @Test public void recorderUsesStructuredReason() {
        assertEquals(VoiceState.ERR_PERM, VoiceErrorKind.recorder(RecorderFailure.NO_PERMISSION));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.recorder(RecorderFailure.MIC_UNAVAILABLE));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.recorder(RecorderFailure.START_FAILED));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.recorder(null));
    }
}
