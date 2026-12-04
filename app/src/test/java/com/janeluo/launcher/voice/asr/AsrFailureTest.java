package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AsrFailureTest {

    @Test public void mapsHttpCodes() {
        assertEquals(AsrFailure.Kind.BAD_REQUEST, AsrFailure.fromHttp(400, "20012", "bad").kind());
        assertEquals(AsrFailure.Kind.AUTH, AsrFailure.fromHttp(401, "", "").kind());
        assertEquals(AsrFailure.Kind.AUTH, AsrFailure.fromHttp(403, "", "").kind());
        assertEquals(AsrFailure.Kind.NOT_FOUND, AsrFailure.fromHttp(404, "", "").kind());
        assertEquals(AsrFailure.Kind.RATE_LIMIT, AsrFailure.fromHttp(429, "", "").kind());
        assertEquals(AsrFailure.Kind.OVERLOADED, AsrFailure.fromHttp(503, "", "").kind());
        assertEquals(AsrFailure.Kind.TIMEOUT, AsrFailure.fromHttp(504, "", "").kind());
        assertEquals(AsrFailure.Kind.SERVER, AsrFailure.fromHttp(500, "", "").kind());
    }

    @Test public void vendorOverloadCodeWins() {
        assertEquals(AsrFailure.Kind.OVERLOADED, AsrFailure.fromHttp(503, "50505", "").kind());
    }

    @Test public void carPromptsAreShortAndMapped() {
        assertEquals("语音服务未配置", AsrFailure.fromHttp(401, "", "").userMessage());
        assertEquals("语音服务有点忙", AsrFailure.fromHttp(429, "", "").userMessage());
        assertEquals("语音服务繁忙，稍后再试", AsrFailure.fromHttp(503, "", "").userMessage());
        assertEquals("网络慢，再说一次", AsrFailure.fromHttp(504, "", "").userMessage());
        assertEquals("当前没有网络", AsrFailure.of(AsrFailure.Kind.NETWORK).userMessage());
        assertEquals("没听清，再说一次", AsrFailure.of(AsrFailure.Kind.EMPTY).userMessage());
        assertEquals("识别服务未配置", AsrFailure.of(AsrFailure.Kind.UNCONFIGURED).userMessage());
        // 单行提示不超过 14 字（"语音服务繁忙，稍后再试" 为 11 字）
        assertTrue(AsrFailure.fromHttp(503, "", "").userMessage().length() <= 14);
    }

    @Test public void onlyConnectivityFailuresCountForBreaker() {
        assertTrue(AsrFailure.of(AsrFailure.Kind.NETWORK).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.TIMEOUT).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.OVERLOADED).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.AUTH).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.EMPTY).connectivity());
    }

    @Test public void detailIsSanitizedAndTruncated() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append('x');
        AsrFailure f = AsrFailure.of(AsrFailure.Kind.NETWORK, "line1\nline2\r\n" + sb);
        assertFalse(f.detail().contains("\n"));
        assertTrue(f.detail().length() <= 121);
    }

    @Test public void tooShortKeepsByteCountForDiagnostics() {
        AsrFailure f = AsrFailure.tooShort(512);
        assertEquals(AsrFailure.Kind.TOO_SHORT, f.kind());
        assertTrue(f.detail().contains("512"));
        assertEquals("没听清，再说一次", f.userMessage());
    }
}
