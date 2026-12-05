package com.janeluo.launcher.ui.voice;

import static org.junit.Assert.assertEquals;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.voice.asr.AsrFailure;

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

    @Test public void serviceSideFailuresAreService() {
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.AUTH)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.NOT_FOUND)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.OVERLOADED)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.of(AsrFailure.Kind.SERVER)));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.of(AsrFailure.fromHttp(500, "", "")));
    }

    @Test public void cancelledIsNoError() {
        assertEquals(VoiceState.ERR_NONE, VoiceErrorKind.of(AsrFailure.cancelled()));
    }

    @Test public void permissionIsExplicit() {
        assertEquals(VoiceState.ERR_PERM, VoiceErrorKind.recorder("需要麦克风权限"));
        assertEquals(VoiceState.ERR_SERVICE, VoiceErrorKind.recorder("麦克风不可用"));
    }
}
