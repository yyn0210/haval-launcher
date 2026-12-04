package com.janeluo.launcher.voice.asr;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * 云端整句识别（L1）的核心：单飞、超时、分级重试、错误分类、trace 日志。
 *
 * 纯 Java（不依赖 android.*），单测直接注入假 {@link AsrTransport} 驱动；
 * {@link CloudAsrEngine} 只负责线程与主线程回调。
 *
 * 契约要点（v1.0 §2/§6/§7）：
 *  - 只发 {@code model} + {@code file}，不猜 {@code language} 等未文档化字段；
 *  - 连接 5s / 读 12s / 总预算 15s，网络类与 5xx 最多重试 1 次，429 看 Retry-After；
 *  - 401/403/400/404/空识别不重试；
 *  - 音频 < 1KB 本地判定，不发请求；
 *  - 日志只记状态码、厂商 code、trace-id 与耗时，不记音频、不记识别文本。
 */
public final class AsrPipeline {

    /** 端点与凭据的实时读取口（配置可在设置页热改）。 */
    public interface Endpoint {
        String url();

        String apiKey();

        String model();
    }

    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    public interface Logger {
        void log(String channel, String detail);
    }

    public static final int CONNECT_TIMEOUT_MS = 5000;
    public static final int READ_TIMEOUT_MS = 12000;
    /** 契约 §7：< 1KB 认为录音没起来。 */
    public static final int MIN_AUDIO_BYTES = 1024;

    private final AsrTransport.Factory transportFactory;
    private final Endpoint endpoint;
    private final AsrRetryPolicy policy;
    private final Sleeper sleeper;
    private final Executor callbacks;
    private final Logger logger;

    private final Object lock = new Object();
    private Job current;

    public AsrPipeline(AsrTransport.Factory transportFactory, Endpoint endpoint,
                       AsrRetryPolicy policy, Sleeper sleeper, Executor callbacks, Logger logger) {
        this.transportFactory = transportFactory;
        this.endpoint = endpoint;
        this.policy = policy == null ? new AsrRetryPolicy() : policy;
        this.sleeper = sleeper == null ? Thread::sleep : sleeper;
        this.callbacks = callbacks == null ? Runnable::run : callbacks;
        this.logger = logger == null ? (c, d) -> { } : logger;
    }

    /**
     * 阻塞执行一次识别。重复调用会取消上一轮在途请求（单飞）。
     * 回调通过构造时传入的 {@link Executor} 派发；被取消的轮次不回调。
     */
    public void recognize(byte[] wav, AsrEngine.Callback cb) {
        if (cb == null) return;
        Job job = new Job(cb);
        Job previous;
        synchronized (lock) {
            previous = current;
            current = job;
        }
        if (previous != null) previous.cancel();

        int bytes = wav == null ? 0 : wav.length;
        if (bytes < MIN_AUDIO_BYTES) {
            fail(job, AsrFailure.tooShort(bytes));
            return;
        }
        String url = endpoint.url();
        String key = endpoint.apiKey();
        String model = endpoint.model();
        if (isEmpty(url) || isEmpty(key) || isEmpty(model) || key.length() < 8) {
            fail(job, AsrFailure.of(AsrFailure.Kind.UNCONFIGURED, "base/key/model 未配置"));
            return;
        }

        long startNs = System.nanoTime();
        AsrFailure last = null;
        int attempts = 0;

        while (attempts < AsrRetryPolicy.MAX_ATTEMPTS) {
            attempts++;
            if (!isCurrent(job)) return;

            AsrTransport transport = transportFactory.create();
            job.transport = transport;
            AsrHttpResponse response = null;
            try {
                response = transport.post(url, key, newBoundary(), model, wav,
                        CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
                if (!isCurrent(job)) return;
                if (response.code >= 200 && response.code < 300) {
                    String text = extractText(response.body);
                    log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                            + " 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                    if (text.isEmpty()) {
                        last = AsrFailure.of(AsrFailure.Kind.EMPTY, "200 但 text 为空");
                    } else {
                        job.transport = null;
                        succeed(job, text);
                        return;
                    }
                } else {
                    String providerCode = extractProviderCode(response.body);
                    last = AsrFailure.fromHttp(response.code, providerCode,
                            extractProviderMessage(response.body));
                    log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                            + " vendor=" + dash(providerCode) + " " + last.kind()
                            + " 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                }
            } catch (SocketTimeoutException e) {
                last = AsrFailure.of(AsrFailure.Kind.TIMEOUT, e.getClass().getSimpleName());
                log(job, "TIMEOUT 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
            } catch (InterruptedIOException e) {
                last = job.cancelled ? AsrFailure.cancelled()
                        : AsrFailure.of(AsrFailure.Kind.NETWORK, "interrupted");
                if (job.cancelled) return;
                log(job, "NETWORK(中断) 尝试=" + attempts);
            } catch (IOException e) {
                if (job.cancelled || !isCurrent(job)) return;
                last = AsrFailure.of(AsrFailure.Kind.NETWORK, e.toString());
                log(job, "NETWORK 尝试=" + attempts + " " + dash(e.getClass().getSimpleName()));
            } catch (Throwable t) {
                if (job.cancelled || !isCurrent(job)) return;
                last = AsrFailure.of(AsrFailure.Kind.SERVER, t.toString());
                log(job, "SERVER 尝试=" + attempts + " " + dash(t.getClass().getSimpleName()));
            } finally {
                job.transport = null;
                try { transport.abort(); } catch (Throwable ignored) { }
            }

            if (!isCurrent(job)) return;
            long retryAfterMs = response == null ? -1L : response.retryAfterMs;
            if (last == null || !policy.shouldRetry(attempts, last, retryAfterMs)) break;
            long delay = policy.delayMs(last, retryAfterMs);
            if (elapsedMs(startNs) + delay > AsrRetryPolicy.TOTAL_BUDGET_MS) break;
            try {
                sleeper.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (!job.cancelled) fail(job, AsrFailure.of(AsrFailure.Kind.NETWORK, "interrupted"));
                return;
            }
        }

        if (!isCurrent(job)) return;
        fail(job, last == null ? AsrFailure.of(AsrFailure.Kind.SERVER, "无结果") : last);
    }

    /** 取消在途请求；被取消的轮次不再回调。 */
    public void cancel() {
        Job job;
        synchronized (lock) {
            job = current;
            current = null;
        }
        if (job != null) job.cancel();
    }

    public boolean isBusy() {
        synchronized (lock) {
            return current != null;
        }
    }

    // ---------------- 回调与日志 ----------------

    private void succeed(Job job, String text) {
        synchronized (lock) {
            if (current == job) current = null;
            else if (job.cancelled) return;
        }
        final String t = text;
        callbacks.execute(() -> {
            if (job.cancelled) return;
            job.cb.onResult(t);
        });
    }

    private void fail(Job job, AsrFailure failure) {
        synchronized (lock) {
            if (current == job) current = null;
        }
        final AsrFailure f = failure;
        callbacks.execute(() -> {
            if (job.cancelled) return;
            job.cb.onFailure(f);
        });
    }

    private void log(Job job, String detail) {
        if (job.cancelled) return;
        try {
            logger.log("ASR", detail);
        } catch (Throwable ignored) { }
    }

    private boolean isCurrent(Job job) {
        synchronized (lock) {
            return current == job && !job.cancelled;
        }
    }

    private static long elapsedMs(long startNs) {
        return (System.nanoTime() - startNs) / 1_000_000L;
    }

    private static String newBoundary() {
        return "----h6voice" + UUID.randomUUID().toString().replace("-", "");
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String dash(String s) {
        return s == null || s.isEmpty() ? "-" : s;
    }

    private static final class Job {
        final AsrEngine.Callback cb;
        volatile boolean cancelled;
        volatile AsrTransport transport;

        Job(AsrEngine.Callback cb) { this.cb = cb; }

        void cancel() {
            cancelled = true;
            AsrTransport t = transport;
            if (t != null) {
                try { t.abort(); } catch (Throwable ignored) { }
            }
        }
    }

    // ---------------- 响应解析（纯 Java，避免依赖 org.json 以便单测） ----------------

    /** 取 {@code text} 字段；兼容 {@code data.text}。响应格式异常时返回空串。 */
    public static String extractText(String body) {
        if (body == null) return "";
        int key = body.lastIndexOf("\"text\"");
        if (key < 0) return "";
        int colon = body.indexOf(':', key + 6);
        if (colon < 0) return "";
        int quote = body.indexOf('"', colon + 1);
        if (quote < 0) return "";
        StringBuilder out = new StringBuilder();
        for (int i = quote + 1; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\') {
                if (++i >= body.length()) break;
                char e = body.charAt(i);
                switch (e) {
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'u':
                        if (i + 4 < body.length()) {
                            try {
                                out.append((char) Integer.parseInt(body.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException ignored) { }
                        }
                        break;
                    default: out.append(e); break;
                }
            } else if (c == '"') {
                break;
            } else {
                out.append(c);
            }
        }
        return out.toString().trim();
    }

    /** 取响应体里的 {@code code}（硅基流动错误体：400 → 20012）。 */
    public static String extractProviderCode(String body) {
        if (body == null) return "";
        int key = body.indexOf("\"code\"");
        if (key < 0) return "";
        int colon = body.indexOf(':', key + 6);
        if (colon < 0) return "";
        int i = colon + 1;
        while (i < body.length() && Character.isWhitespace(body.charAt(i))) i++;
        int start = i;
        if (i < body.length() && (body.charAt(i) == '-' || body.charAt(i) == '+')) i++;
        while (i < body.length() && Character.isDigit(body.charAt(i))) i++;
        return body.substring(start, i);
    }

    /** 厂商 message，只进诊断日志（截断由 {@link AsrFailure} 负责）。 */
    public static String extractProviderMessage(String body) {
        if (body == null) return "";
        int key = body.indexOf("\"message\"");
        if (key < 0) return "";
        // message 在 code 之后，复用一个临时包装体提取字符串
        String sub = body.substring(key);
        int colon = sub.indexOf(':');
        if (colon < 0) return "";
        return extractText("{\"text\"" + sub.substring(colon) + "}");
    }
}
