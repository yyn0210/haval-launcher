package com.janeluo.launcher.voice.asr;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        final List<Integer> connectTimeouts = Collections.synchronizedList(new ArrayList<Integer>());
        final List<Integer> readTimeouts = Collections.synchronizedList(new ArrayList<Integer>());
        final List<Long> sleepMs = Collections.synchronizedList(new ArrayList<Long>());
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
            st.connectTimeouts.add(connectTimeoutMs);
            st.readTimeouts.add(readTimeoutMs);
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
        final long[] nowNs = {0L};
        final AsrPipeline pipeline;
        final List<String> logs = Collections.synchronizedList(new ArrayList<String>());

        Harness() {
            this("https://api.siliconflow.cn/v1/audio/transcriptions",
                    "sk-test-123456", "XingChenAGI/XingChenASR-V3.2-Ultra");
        }

        Harness(final String url, final String key, final String model) {
            pipeline = new AsrPipeline(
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
                    ms -> {
                        state.sleepMs.add(ms);
                        advanceMs(ms); // 假 sleeper 推进假时钟，模拟真实退避
                    },
                    Runnable::run,
                    (channel, detail) -> logs.add(channel + "|" + detail),
                    () -> nowNs[0]);
        }

        void advanceMs(long ms) {
            nowNs[0] += ms * 1_000_000L;
        }
    }

    private static byte[] audio(int bytes) {
        byte[] b = new byte[bytes];
        for (int i = 0; i < bytes; i++) b[i] = (byte) (i * 31);
        return b;
    }

    // ---------------- 成功路径 ----------------

    @Test public void successParsesTextAndSendsOnlyModel() {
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

    @Test public void firstAttemptUsesFullReadBudgetAndBoundedConnect() {
        Harness h = new Harness();
        h.pipeline.recognize(audio(8000), new Recorder());
        assertEquals(Integer.valueOf(12000), h.state.readTimeouts.get(0));
        assertEquals(Integer.valueOf(3000), h.state.connectTimeouts.get(0));
    }

    /** P1：退避推进后，第二次尝试的读超时必须被剩余预算压缩，而不是继续给满 12s。 */
    @Test public void retryReadTimeoutShrinksWithRemainingBudget() {
        final Harness h = new Harness();
        h.state.responders.add(i -> {
            if (i == 0) {
                h.advanceMs(5000L); // 首轮耗时 5s
                return new AsrHttpResponse(503, "{}", "", -1);
            }
            return new AsrHttpResponse(200, "{\"text\":\"ok\"}", "", -1);
        });
        h.pipeline.recognize(audio(8000), new Recorder());
        assertEquals(2, h.state.calls.get());
        int first = h.state.readTimeouts.get(0);
        int second = h.state.readTimeouts.get(1);
        assertEquals(12000, first);
        assertTrue("第二次读超时应 < 12s，实际 " + second, second < first);
        assertTrue("第二次读超时应按剩余预算压缩，实际 " + second,
                second > 8000 && second < 9000);
        assertTrue("第二次连接超时应被压到 1s 内，实际 " + h.state.connectTimeouts.get(1),
                h.state.connectTimeouts.get(1) <= 1000);
    }

    /** P1：墙钟看门狗——上传被阻塞时到点 abort，不能只靠 read timeout。 */
    @Test public void watchdogAbortsBlockingUploadAtWallClockDeadline() throws Exception {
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
                        throw new IOException("aborted");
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
                new AsrRetryPolicy(), ms -> { }, Runnable::run, (c, d) -> { },
                System::nanoTime, 1300L);

        final Recorder cb = new Recorder();
        long start = System.nanoTime();
        Thread worker = new Thread(() -> pipeline.recognize(audio(8000), cb));
        worker.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        worker.join(5000);
        long wallMs = (System.nanoTime() - start) / 1_000_000L;

        assertFalse(worker.isAlive());
        assertTrue("墙钟应在预算附近结束，实际 " + wallMs + "ms", wallMs < 4000L);
        assertEquals(1, cb.failures.size());
        assertEquals(AsrFailure.Kind.TIMEOUT, cb.failures.get(0).kind());
        long until = System.currentTimeMillis() + 1000L;
        while (aborts.get() == 0 && System.currentTimeMillis() < until) Thread.sleep(10L);
        assertTrue("看门狗必须调用 abort（异步 thread 也允许）", aborts.get() >= 1);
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

    @Test public void vendorErrorBodyOn200IsNotTreatedAsEmpty() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(200,
                "{\"code\":20012,\"message\":\"invalid audio\",\"data\":\"\"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.BAD_REQUEST, cb.failures.get(0).kind());
        assertEquals("20012", cb.failures.get(0).providerCode());
        assertEquals("保留原始 2xx 状态码", 200, cb.failures.get(0).httpCode());
    }

    /** 契约 v1.1：501/505 等其它 5xx 不重试。 */
    @Test public void otherServerErrorsAreNotRetried() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(501, "not implemented", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.SERVER, cb.failures.get(0).kind());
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
        assertEquals("语音服务繁忙", cb.failures.get(0).userMessage());
    }

    @Test public void serverError500IsRetriedOnceThenSucceeds() {
        Harness h = new Harness();
        h.state.responders.add(i -> i == 0
                ? new AsrHttpResponse(500, "{}", "", -1)
                : new AsrHttpResponse(200, "{\"text\":\"切歌\"}", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals("切歌", cb.results.get(0));
    }

    @Test public void serverError502TwiceGivesUp() {
        Harness h = new Harness();
        h.state.responders.add(i -> new AsrHttpResponse(502, "bad gateway", "", -1));
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.SERVER, cb.failures.get(0).kind());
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
        assertTrue(h.state.sleepMs.get(0) >= 1000L);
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

    /** P0：首轮吃满 12s 读超时后，剩余预算不足以完成一次有意义的请求，不再重试。 */
    @Test public void firstAttemptReadTimeoutExhaustsBudgetNoRetry() {
        final Harness h = new Harness();
        h.state.responders.add(i -> {
            h.advanceMs(12000L);
            throw new SocketTimeoutException("read timed out");
        });
        Recorder cb = new Recorder();
        long start = System.nanoTime();
        h.pipeline.recognize(audio(8000), cb);
        long wallMs = (System.nanoTime() - start) / 1_000_000L;

        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.TIMEOUT, cb.failures.get(0).kind());
        assertTrue("单测不应真的等待网络", wallMs < 2000L);
    }

    @Test public void budgetExhaustedStopsBeforeSecondRequest() {
        final Harness h = new Harness();
        h.state.responders.add(i -> {
            h.advanceMs(14_500L); // 只剩 500ms
            return new AsrHttpResponse(503, "{}", "", -1);
        });
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(1, h.state.calls.get());
        assertEquals(AsrFailure.Kind.OVERLOADED, cb.failures.get(0).kind());
        assertTrue(join(h.logs).contains("预算"));
    }

    @Test public void networkErrorIsRetriedOnceThenReported() {
        Harness h = new Harness();
        h.state.responders.add(i -> { throw new IOException("connect failed"); });
        Recorder cb = new Recorder();
        h.pipeline.recognize(audio(8000), cb);
        assertEquals(2, h.state.calls.get());
        assertEquals(AsrFailure.Kind.NETWORK, cb.failures.get(0).kind());
        assertEquals("没有网络，请用原车语音", cb.failures.get(0).userMessage());
    }

    /** P1：慢速滴流（每 150ms 一个字节）不会被 read timeout 打断，必须由墙钟看门狗掐断。 */
    @Test public void watchdogCutsSlowDripSocket() throws Exception {
        final ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread serverThread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                InputStream in = socket.getInputStream();
                int p3 = -1, p2 = -1, p1 = -1, c;
                while ((c = in.read()) >= 0) {
                    if (p3 == '\r' && p2 == '\n' && p1 == '\r' && c == '\n') break;
                    p3 = p2;
                    p2 = p1;
                    p1 = c;
                }
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                        + "Content-Length: 40\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                for (int i = 0; i < 60; i++) {
                    Thread.sleep(150L);
                    out.write(' ');
                    out.flush();
                }
            } catch (Throwable ignored) {
                // 客户端 abort 后写失败是预期
            }
        }, "drip-server");
        serverThread.setDaemon(true);
        serverThread.start();

        try {
            final String url = "http://127.0.0.1:" + server.getLocalPort()
                    + "/v1/audio/transcriptions";
            AsrPipeline pipeline = new AsrPipeline(
                    HttpAsrTransport::new,
                    new AsrPipeline.Endpoint() {
                        @Override public String url() { return url; }
                        @Override public String apiKey() { return "sk-test-123456"; }
                        @Override public String model() { return "m"; }
                    },
                    new AsrRetryPolicy(), ms -> { }, Runnable::run, (c, d) -> { },
                    System::nanoTime, 1300L);

            Recorder cb = new Recorder();
            long start = System.nanoTime();
            pipeline.recognize(audio(8000), cb);
            long wallMs = (System.nanoTime() - start) / 1_000_000L;

            assertEquals(1, cb.failures.size());
            assertEquals("滴流被掐断应归 TIMEOUT", AsrFailure.Kind.TIMEOUT,
                    cb.failures.get(0).kind());
            assertTrue("墙钟应在预算附近结束，实际 " + wallMs + "ms", wallMs < 3000L);
        } finally {
            server.close();
        }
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

    // ---------------- 解析与回调 ----------------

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

    @Test public void defaultOnFailureFallsBackToLegacyOnError() {
        final List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        AsrEngine.Callback legacy = new AsrEngine.Callback() {
            @Override public void onResult(String text) { }
            @Override public void onError(String message) { messages.add(message); }
        };
        legacy.onFailure(AsrFailure.of(AsrFailure.Kind.NETWORK));
        assertEquals(1, messages.size());
        assertEquals("没有网络，请用原车语音", messages.get(0));
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        synchronized (lines) {
            for (String l : lines) sb.append(l).append('\n');
        }
        return sb.toString();
    }
}
