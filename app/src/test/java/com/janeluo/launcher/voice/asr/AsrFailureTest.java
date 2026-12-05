package com.janeluo.launcher.voice.asr;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AsrFailureTest {

    @After public void resetDebug() {
        AsrFailure.setDebugDetail(false);
    }

    @Test public void mapsHttpCodes() {
        assertEquals(AsrFailure.Kind.BAD_REQUEST, AsrFailure.fromHttp(400, "20012", "bad").kind());
        assertEquals(AsrFailure.Kind.AUTH, AsrFailure.fromHttp(401, "", "").kind());
        assertEquals(AsrFailure.Kind.AUTH, AsrFailure.fromHttp(403, "", "").kind());
        assertEquals(AsrFailure.Kind.NOT_FOUND, AsrFailure.fromHttp(404, "", "").kind());
        assertEquals(AsrFailure.Kind.RATE_LIMIT, AsrFailure.fromHttp(429, "", "").kind());
        assertEquals(AsrFailure.Kind.OVERLOADED, AsrFailure.fromHttp(503, "", "").kind());
        assertEquals(AsrFailure.Kind.TIMEOUT, AsrFailure.fromHttp(504, "", "").kind());
        assertEquals(AsrFailure.Kind.SERVER, AsrFailure.fromHttp(500, "", "").kind());
        assertEquals(AsrFailure.Kind.SERVER, AsrFailure.fromHttp(502, "", "").kind());
    }

    @Test public void vendorOverloadCodeWins() {
        assertEquals(AsrFailure.Kind.OVERLOADED, AsrFailure.fromHttp(503, "50505", "").kind());
    }

    @Test public void vendorErrorBodyIsNotTreatedAsEmpty() {
        AsrFailure f = AsrFailure.fromVendorBody(200, "20012", "invalid audio");
        assertEquals(AsrFailure.Kind.BAD_REQUEST, f.kind());
        assertEquals("没听清，再说一次", f.userMessage());
        assertEquals("保留原始 2xx 状态码", 200, f.httpCode());
        assertEquals(AsrFailure.Kind.OVERLOADED,
                AsrFailure.fromVendorBody(200, "50505", "overloaded").kind());
    }

    @Test public void retryableFollowsContractSet() {
        assertTrue(AsrFailure.fromHttp(500, "", "").retryable());
        assertTrue(AsrFailure.fromHttp(502, "", "").retryable());
        assertTrue(AsrFailure.fromHttp(503, "", "").retryable());
        assertTrue(AsrFailure.fromHttp(504, "", "").retryable());
        assertFalse(AsrFailure.fromHttp(501, "", "").retryable());
        assertFalse(AsrFailure.fromHttp(505, "", "").retryable());
        assertFalse(AsrFailure.fromHttp(507, "", "").retryable());
        assertFalse(AsrFailure.of(AsrFailure.Kind.AUTH).retryable());
        assertFalse(AsrFailure.of(AsrFailure.Kind.EMPTY).retryable());
        assertFalse(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST).retryable());
    }

    @Test public void carPromptsAreShortAndMapped() {
        assertEquals("语音服务未配置", AsrFailure.fromHttp(401, "", "").userMessage());
        assertEquals("语音服务有点忙", AsrFailure.fromHttp(429, "", "").userMessage());
        assertEquals("语音服务繁忙", AsrFailure.fromHttp(503, "", "").userMessage());
        assertEquals("网络慢，再说一次", AsrFailure.fromHttp(504, "", "").userMessage());
        assertEquals("没有网络，请用原车语音", AsrFailure.of(AsrFailure.Kind.NETWORK).userMessage());
        assertEquals("没听清，再说一次", AsrFailure.of(AsrFailure.Kind.EMPTY).userMessage());
        assertEquals("识别服务未配置", AsrFailure.of(AsrFailure.Kind.UNCONFIGURED).userMessage());
    }

    @Test public void everyCarPromptFitsSingleLineBudget() {
        for (AsrFailure.Kind k : AsrFailure.Kind.values()) {
            if (k == AsrFailure.Kind.CANCELLED || k == AsrFailure.Kind.NONE) continue;
            String msg = AsrFailure.of(k).userMessage();
            assertTrue(k + " 文案过长: " + msg + " (" + msg.length() + ")",
                    msg.length() <= 14);
        }
    }

    @Test public void onlyConnectivityFailuresCountForBreaker() {
        assertTrue(AsrFailure.of(AsrFailure.Kind.NETWORK).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.TIMEOUT).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.OVERLOADED).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.RATE_LIMIT).connectivity());
        assertTrue(AsrFailure.of(AsrFailure.Kind.SERVER).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.BAD_REQUEST).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.AUTH).connectivity());
        assertFalse(AsrFailure.of(AsrFailure.Kind.EMPTY).connectivity());
    }

    @Test public void detailIsHiddenUnlessDebugBuild() {
        AsrFailure f = AsrFailure.of(AsrFailure.Kind.NETWORK, "connect reset by peer");
        assertFalse(f.toString().contains("connect reset"));
        assertTrue(f.detailForLog().isEmpty());

        AsrFailure.setDebugDetail(true);
        assertTrue(f.toString().contains("connect reset"));
        assertEquals("connect reset by peer", f.detailForLog());

        AsrFailure.setDebugDetail(false);
        assertFalse(f.toString().contains("connect reset"));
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
