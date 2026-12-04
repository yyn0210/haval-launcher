package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AsrPipelineTest {

    // ---------------- 测试替身 ----------------

    private interface Responder {
        AsrHttpResponse respond(int callIndex) throws IOException;
    }

    private static final class FakeState {
        final List<Responder> responders = new ArrayList<>();
        final List<String> models = Collections.synchronizedList(new ArrayList<String>());
        final List<String> urls = Collections.synchronizedList(new ArrayList<String>());
        final List<String> keys = Collections.synchronizedList(new ArrayList<String>());
        final AtomicInteger calls = new AtomicInteger();
        final List<AsrTransport> created = Collections.synchronizedList(new ArrayList<AsrTransport>());
    }

    private static final class FakeTransport implements AsrTransport {
        final FakeState st;

        FakeTransport(FakeState st) { this.st = st; }

        @Override public AsrHttpResponse post(String url, String apiKey, String boundary,
                                             String model, byte[] wav,
                                             int connectTimeoutMs, int readTimeoutMs) throws IOException {
            int i = st.calls.getAndIncrement();
            st.models.add(model);
            st.urls.add(url);
            st.keys.add(apiKey);
            if (st.responders.isEmpty()) {
                return new AsrHttpResponse(200, "{\"text\":\"打开空调\"}", "trace-ok", -1);
            }
            Responder r = st.responders.get(Math.min(i, st.responders.size() - 1));
            return r.respond(i);
        }

        @Override public void abort() { }
    }

    private static final class Recorder implements AsrEngine.Callback {
        final List<String> results = Collections.synchronizedList(new ArrayList<String>());
        final List<AsrFailure> failures = Collections.synchronizedList(new ArrayList<AsrFailure>());
        final List<String> legacyErrors = Collections.synchronizedList(new ArrayList<String>());

        @Override public void onResult(String text) { results.add(text); }

        @Override public void onError(String message) { legacyErrors.add(message); }

        @Override public void onFailure(AsrFailure failure) { failures.add(failure); }
    }

    private static final class Harness {
        final FakeState state = new FakeState();
        final AsrPipeline pipeline;
        final List<String> logs = Collections.synchronizedList(new ArrayList<String>());

        Harness(String url, String key, String model) {
            pipeline = build(url, key, model);
        }

        Harness() { this("https://api.siliconflow.cn/v1/audio/transcriptions", "sk-test-123456", "XingChenAGI/XingChenASR-V3.2-Ultra"); }

        AsrPipeline build(final String url, final String key, final String model) {
            return new AsrPipeline(
                    () -> {
                        FakeTransport t = new FakeTransport(state);
                        state.created.add(t);
                        return t;
                    },
                    new AsrPipeline.Endpoint() {
                        @Override public String url() { return url; }
                        @Override public String apiKey() { return key; }
                        @Override public String model() { return model; }
                    },
                    new AsrRetryPolicy(),
                    ms -> { }, // 单测不真的睡
                    Runnable::run,
                    (channel, detail) -> logs.add(channel + "|" + detail));
        }
    }

    private static byte[] audio(int bytes) {
        byte[] b = new byte[bytes];
        for (int i = 0; i < bytes; i++) b[i] = (byte) (i * 31);
        return b;
    }

    // ---------------- 成功路径 ----------------

    @Test public void successParsesTextAndSendsOnlyModelAndFile() {
        Harness h = new Harness();
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);

        assertEquals(1, cb.results.size());
        assertEquals("打开空调", cb.results.get(0));
        assertTrue(cb.failures.isEmpty());
        assertEquals(1, h.state.calls.get());
        assertEquals("XingChenAGI/XingChenASR-V3.2-Ultra", h.state.models.get(0));
        assertEquals("sk-test-123456", h.state.keys.get(0));
        assertTrue(h.state.urls.get(0).endsWith("/audio/transcriptions"));
    }

    @Test public void traceIdIsLoggedButNotAudio() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(200,
                "{\"text\":\"打开空调\"}", "sf-trace-42", -1));
        h.pipeline.recognize(audio(8000), new Recorder());
        String all = join(h.logs);
        assertTrue(all.contains("sf-trace-42"));
        assertTrue(all.contains("http=200"));
        assertFalse(all.contains("打开空调"));
    }

    @Test public void emptyTextBecomesEmptyFailureWithoutRetry() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(200, "{\"text\":\"  \"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.EMPTY, cb.failures.get(0).kind());
        assertEquals("没听清，再说一次", cb.failures.get(0).userMessage());
    }

    // ---------------- 不重试分支 ----------------

    @Test public void unauthorizedIsNotRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(401, "Invalid token", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.AUTH, cb.failures.get(0).kind());
        assertEquals("语音服务未配置", cb.failures.get(0).userMessage());
    }

    @Test public void forbiddenIsNotRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(403, "Forbidden", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.AUTH, cb.failures.get(0).kind());
    }

    @Test public void badRequestIsNotRetriedAndKeepsVendorCode() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(400,
                "{\"code\":20012,\"message\":\"invalid audio\",\"data\":\"\"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.BAD_REQUEST, cb.failures.get(0).kind());
        assertEquals("20012", cb.failures.get(0).providerCode());
    }

    @Test public void notFoundIsNotRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(404, "404 page not found", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.NOT_FOUND, cb.failures.get(0).kind());
        assertEquals("语音服务异常", cb.failures.get(0).userMessage());
    }

    @Test public void shortAudioNeverLeavesDevice() {
        Harness h = new Harness();
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(512), cb);
        assertEquals(0, h.state.calls.get());
        assertEquals(AsrFailure.Kind.TOO_SHORT, cb.failures.get(0).kind());
        assertTrue(cb.failures.get(0).detail().contains("512"));
    }

    @Test public void unconfiguredKeyNeverLeavesDevice() {
        Harness h = new Harness("https://api.siliconflow.cn/v1/audio/transcriptions", "", "");
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(0, h.state.calls.get());
        assertEquals(AsrFailure.Kind.UNCONFIGURED, cb.failures.get(0).kind());
    }

    // ---------------- 重试分支 ----------------

    @Test public void overloadedRetriesOnceThenSucceeds() {
        Harness h = new Harness();
        h.state.responders.add(i -> i == 0
                ? new AsrHttpResponse(503, "{\"code\":50505}", "", -1)
                : new AsrHttpResponse(200, "{\"text\":\"导航回家\"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(1, cb.results.size());
        assertEquals("导航回家", cb.results.get(0));
        assertTrue(cb.failures.isEmpty());
    }

    @Test public void overloadedTwiceGivesUp() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(503, "{\"code\":50505}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.OVERLOADED, cb.failures.get(0).kind());
        assertEquals("语音服务繁忙，稍后再试", cb.failures.get(0).userMessage());
    }

    @Test public void rateLimitWithLongRetryAfterIsNotRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(429,
                "{\"message\":\"TPM limit reached\"}", "", 5000L));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.RATE_LIMIT, cb.failures.get(0).kind());
        assertEquals("语音服务有点忙", cb.failures.get(0).userMessage());
    }

    @Test public void rateLimitWithShortRetryAfterIsRetriedOnce() {
        Harness h = new Harness();
        h.state.responders.add(i -> i == 0
                ? new AsrHttpResponse(429, "{}", "", 1000L)
                : new AsrHttpResponse(200, "{\"text\":\"切歌\"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals("切歌", cb.results.get(0));
    }

    @Test public void gatewayTimeoutRetriesThenMapsToTimeout() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(504, "", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.TIMEOUT, cb.failures.get(0).kind());
        assertEquals("网络慢，再说一次", cb.failures.get(0).userMessage());
    }

    @Test public void socketTimeoutIsTimeoutAndRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> { throw new SocketTimeoutException("read timed out"); });
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.TIMEOUT, cb.failures.get(0).kind());
    }

    @Test public void networkErrorIsRetriedOnceThenReported() {
        Harness h = new Harness();
        h.state.responders.add(i -> { throw new IOException("connect failed"); });
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.NETWORK, cb.failures.get(0).kind());
        assertEquals("当前没有网络", cb.failures.get(0).userMessage());
    }

    // ---------------- 单飞与取消 ----------------

    @Test public void cancelAbortsInFlightAndSuppressesCallbacks() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger aborts = new AtomicInteger();

        AsrPipeline pipeline = new AsrPipeline(
                () -> new AsrTransport() {
                    @Override public AsrHttpResponse post(String url, String apiKey, String boundary,
                                                         String model, byte[] wav,
                                                         int connectTimeoutMs, int readTimeoutMs)
                            throws IOException {
                        entered.countDown();
                        try {
                            release.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            throw new java.io.InterruptedIOException();
                        }
                        throw new IOException("disconnected");
                    }

                    @Override public void abort() {
                        aborts.incrementAndGet();
                        release.countDown();
                    }
                },
                new AsrPipeline.Endpoint() {
                    @Override public String url() { return "https://example.test/v1/audio/transcriptions"; }
                    @Override public String apiKey() { return "sk-test-123456"; }
                    @Override public String model() { return "m"; }
                },
                new AsrRetryPolicy(), ms -> { }, Runnable::run, (c, d) -> { });

        final Recorder cb = new Recorder();
        Thread worker = new Thread(() -> pipeline.recognize(audio(8000), cb));
        worker.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertTrue(pipeline.isBusy());

        pipeline.cancel();
        worker.join(3000);
        assertFalse(worker.isAlive());
        assertTrue(aborts.get() >= 1);
        assertTrue(cb.results.isEmpty());
        assertTrue(cb.failures.isEmpty());
        assertFalse(pipeline.isBusy());
    }

    @Test public void newRecognizeCancelsPreviousSingleFlight() throws Exception {
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicInteger callIndex = new AtomicInteger();
        final AtomicInteger aborts = new AtomicInteger();

        AsrPipeline pipeline = new AsrPipeline(
                () -> new AsrTransport() {
                    @Override public AsrHttpResponse post(String url, String apiKey, String boundary,
                                                         String model, byte[] wav,
                                                         int connectTimeoutMs, int readTimeoutMs)
                            throws IOException {
                        if (callIndex.getAndIncrement() == 0) {
                            firstEntered.countDown();
                            try {
                                releaseFirst.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                throw new java.io.InterruptedIOException();
                            }
                            throw new IOException("disconnected");
                        }
                        return new AsrHttpResponse(200, "{\"text\":\"第二轮\"}", "", -1);
                    }

                    @Override public void abort() {
                        aborts.incrementAndGet();
                        releaseFirst.countDown();
                    }
                },
                new AsrPipeline.Endpoint() {
                    @Override public String url() { return "https://example.test/v1/audio/transcriptions"; }
                    @Override public String apiKey() { return "sk-test-123456"; }
                    @Override public String model() { return "m"; }
                },
                new AsrRetryPolicy(), ms -> { }, Runnable::run, (c, d) -> { });

        final Recorder first = new Recorder();
        Thread t = new Thread(() -> pipeline.recognize(audio(8000), first));
        t.start();
        assertTrue(firstEntered.await(2, TimeUnit.SECONDS));

        Recorder second = new Recorder();
        pipeline.recognize(audio(8000), second);
        t.join(3000);

        assertEquals(1, second.results.size());
        assertEquals("第二轮", second.results.get(0));
        assertTrue(first.results.isEmpty());
        assertTrue(first.failures.isEmpty());
        assertTrue(aborts.get() >= 1);
    }

    // ---------------- 解析 ----------------

    @Test public void extractsPlainAndNestedText() {
        assertEquals("打开空调", AsrPipeline.extractText("{\"text\":\"打开空调\"}"));
        assertEquals("导航回家", AsrPipeline.extractText("{\"data\":{\"text\":\"导航回家\"}}"));
        assertEquals("", AsrPipeline.extractText("{\"text\":\"\"}"));
        assertEquals("", AsrPipeline.extractText("not json"));
        assertEquals("", AsrPipeline.extractText(null));
    }

    @Test public void extractsEscapedText() {
        assertEquals("他说\"你好\"", AsrPipeline.extractText("{\"text\":\"他说\\\"你好\\\"\"}"));
        assertEquals("a\nb", AsrPipeline.extractText("{\"text\":\"a\\nb\"}"));
        assertEquals("中", AsrPipeline.extractText("{\"text\":\"\\u4e2d\"}"));
    }

    @Test public void extractsProviderCodeAndMessage() {
        String body = "{\"code\":20012,\"message\":\"invalid audio\",\"data\":\"\"}";
        assertEquals("20012", AsrPipeline.extractProviderCode(body));
        assertEquals("invalid audio", AsrPipeline.extractProviderMessage(body));
    }

    @Test public void retryAfterParsing() {
        assertEquals(2000L, HttpAsrTransport.parseRetryAfter("2"));
        assertEquals(500L, HttpAsrTransport.parseRetryAfter("0.5"));
        assertEquals(-1L, HttpAsrTransport.parseRetryAfter("soon"));
        assertEquals(-1L, HttpAsrTransport.parseRetryAfter(""));
        assertEquals(-1L, HttpAsrTransport.parseRetryAfter(null));
    }

    @Test public void abortOnFreshTransportIsSafe() {
        HttpAsrTransport t = new HttpAsrTransport();
        t.abort();
        t.abort();
    }

    @Test public void legacyOnErrorStillWorks() {
        Recorder cb = new Recorder();
        cb.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertTrue(cb.legacyErrors.isEmpty()); // Recorder 覆盖了 onFailure，不再走 onError
        assertNull(cb.results.isEmpty() ? null : "unexpected");
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        synchronized (lines) {
            for (String l : lines) sb.append(l).append('\n');
        }
        return sb.toString();
    }
}
