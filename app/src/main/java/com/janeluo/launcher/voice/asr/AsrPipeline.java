package com.janeluo.launcher.voice.asr;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/**
 * 云端整句识别（L1）的核心：单飞、15s 硬预算、分级重试、错误分类、trace 日志。
 *
 * 纯 Java（不依赖 android.*），单测注入假 {@link AsrTransport} 与假时钟驱动；
 * {@link CloudAsrEngine} 只负责线程与主线程回调。
 *
 * 契约 v1.1 要点：
 *  - 只发 {@code model} + {@code file}；
 *  - 连接/读超时由剩余预算反算，15s 是硬上限，预算耗尽不再发请求；
 *  - 网络类 / 500 / 502 / 503 / 504 最多重试 1 次（带抖动）；
 *  - 429 看 Retry-After（>2s 直接降级）；
 *  - 401/403/400/404/空识别不重试；
 *  - 2xx 但带 {@code code} 的错误体按错误处理；
 *  - 日志只记状态码、厂商 code、trace-id 与耗时，不记音频、识别文本、Key。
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

    /** 契约 §7：< 1KB 认为录音没起来。 */
    public static final int MIN_AUDIO_BYTES = 1024;

    /** 到点必须能放弃请求：单次请求跑在独立线程，`get(timeout)` 到点后 abort 并丢弃。 */
    private static final ExecutorService REQUEST_RUNNER =
            Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "voice-asr-request");
                t.setDaemon(true);
                return t;
            });

    /** abort 可能因底层 close 阻塞：放到独立线程，不能拖住会话。 */
    private static final ExecutorService ABORTER =
            Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "voice-asr-abort");
                t.setDaemon(true);
                return t;
            });

    private final AsrTransport.Factory transportFactory;
    private final Endpoint endpoint;
    private final AsrRetryPolicy policy;
    private final Sleeper sleeper;
    private final Executor callbacks;
    private final Logger logger;
    private final LongSupplier nanoClock;
    private final long totalBudgetMs;

    private final Object lock = new Object();
    private Job current;

    public AsrPipeline(AsrTransport.Factory transportFactory, Endpoint endpoint,
                       AsrRetryPolicy policy, Sleeper sleeper, Executor callbacks, Logger logger) {
        this(transportFactory, endpoint, policy, sleeper, callbacks, logger,
                System::nanoTime, AsrRetryPolicy.TOTAL_BUDGET_MS);
    }

    public AsrPipeline(AsrTransport.Factory transportFactory, Endpoint endpoint,
                       AsrRetryPolicy policy, Sleeper sleeper, Executor callbacks, Logger logger,
                       LongSupplier nanoClock) {
        this(transportFactory, endpoint, policy, sleeper, callbacks, logger,
                nanoClock, AsrRetryPolicy.TOTAL_BUDGET_MS);
    }

    public AsrPipeline(AsrTransport.Factory transportFactory, Endpoint endpoint,
                       AsrRetryPolicy policy, Sleeper sleeper, Executor callbacks, Logger logger,
                       LongSupplier nanoClock, long totalBudgetMs) {
        this.transportFactory = transportFactory;
        this.endpoint = endpoint;
        this.policy = policy == null ? new AsrRetryPolicy() : policy;
        this.sleeper = sleeper == null ? Thread::sleep : sleeper;
        this.callbacks = callbacks == null ? Runnable::run : callbacks;
        this.logger = logger == null ? (c, d) -> { } : logger;
        this.nanoClock = nanoClock == null ? System::nanoTime : nanoClock;
        this.totalBudgetMs = totalBudgetMs > 0 ? totalBudgetMs : AsrRetryPolicy.TOTAL_BUDGET_MS;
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
        if (previous != null) cancelJob(previous);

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

        long startNs = nanoClock.getAsLong();
        long deadlineNs = startNs + totalBudgetMs * 1_000_000L;
        AsrFailure last = null;
        int attempts = 0;

        while (attempts < AsrRetryPolicy.MAX_ATTEMPTS) {
            long remainingMs = remainingMs(deadlineNs);
            if (remainingMs < 1200L) {
                // 剩余预算连一次最小请求都不够，直接停，保证 15s 是硬上限
                log(job, "预算耗尽，停止尝试 尝试=" + attempts);
                break;
            }
            if (!isCurrent(job)) return;
            attempts++;

            AsrTransport transport = transportFactory.create();
            synchronized (lock) {
                // 检查与绑定放在同一把锁里，避免 cancel 读到 null transport 的 TOCTOU
                if (current != job || job.cancelled) {
                    transport.abort();
                    return;
                }
                job.transport = transport;
            }

            long attemptBudget = remainingMs;
            // 先保读超时（契约上限 12s），连接超时吃掉剩余部分；两者共享本轮预算
            long readBudget = Math.min(AsrRetryPolicy.READ_TIMEOUT_CAP_MS,
                    Math.max(1000L, attemptBudget - 1000L));
            long connectBudget = Math.min(AsrRetryPolicy.CONNECT_TIMEOUT_CAP_MS,
                    Math.max(200L, attemptBudget - readBudget));
            int connectTimeout = (int) connectBudget;
            int readTimeout = (int) readBudget;

            AsrHttpResponse response = null;
            // 墙钟看门狗：请求跑在独立线程，get(deadline) 到点 abort 并放弃，
            // 上传阻塞 / 慢速滴流都不能拖住主流程。
            final long waitMs = Math.max(1L, remainingMs(deadlineNs));
            final int ct = connectTimeout;
            final int rt = readTimeout;
            Future<AsrHttpResponse> future = REQUEST_RUNNER.submit(
                    () -> transport.post(url, key, newBoundary(), model, wav, ct, rt));
            boolean abandoned = false;
            try {
                response = future.get(waitMs, TimeUnit.MILLISECONDS);
                if (!isCurrent(job)) return;
                if (remainingMs(deadlineNs) <= 0L) {
                    // abort 可能让 read 返回 EOF 而不抛异常：到点后别把截断响应当成功
                    last = AsrFailure.of(AsrFailure.Kind.TIMEOUT, "watchdog deadline");
                    log(job, "WATCHDOG 到点中止(响应已回) 尝试=" + attempts
                            + " 耗时=" + elapsedMs(startNs) + "ms");
                } else if (response.code >= 200 && response.code < 300) {
                    String text = extractText(response.body);
                    if (!text.isEmpty()) {
                        log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                                + " 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                        job.transport = null;
                        succeed(job, text);
                        return;
                    }
                    String providerCode = extractProviderCode(response.body);
                    if (!providerCode.isEmpty()) {
                        // 2xx 却带错误体：按错误处理，不能降级成"没听清"
                        last = AsrFailure.fromVendorBody(response.code, providerCode,
                                extractProviderMessage(response.body));
                        log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                                + " vendor=" + providerCode + " " + last.kind()
                                + " 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                    } else {
                        last = AsrFailure.of(AsrFailure.Kind.EMPTY, "200 但 text 为空");
                        log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                                + " EMPTY 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                    }
                } else {
                    String providerCode = extractProviderCode(response.body);
                    last = AsrFailure.fromHttp(response.code, providerCode,
                            extractProviderMessage(response.body));
                    log(job, "trace=" + dash(response.traceId) + " http=" + response.code
                            + " vendor=" + dash(providerCode) + " " + last.kind()
                            + " 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                }
            } catch (TimeoutException te) {
                abandoned = true;
                future.cancel(true);
                last = AsrFailure.of(AsrFailure.Kind.TIMEOUT, "watchdog deadline");
                log(job, "WATCHDOG 到点中止 尝试=" + attempts
                        + " 耗时=" + elapsedMs(startNs) + "ms");
            } catch (ExecutionException ee) {
                if (job.cancelled || !isCurrent(job)) return;
                Throwable cause = ee.getCause() == null ? ee : ee.getCause();
                if (cause instanceof SocketTimeoutException
                        || remainingMs(deadlineNs) <= 0L) {
                    last = AsrFailure.of(AsrFailure.Kind.TIMEOUT, cause.toString());
                    log(job, "TIMEOUT 尝试=" + attempts + " 耗时=" + elapsedMs(startNs) + "ms");
                } else if (cause instanceof InterruptedIOException) {
                    last = AsrFailure.of(AsrFailure.Kind.NETWORK, "interrupted");
                    log(job, "NETWORK(中断) 尝试=" + attempts);
                } else if (cause instanceof IOException) {
                    last = AsrFailure.of(AsrFailure.Kind.NETWORK, cause.toString());
                    log(job, "NETWORK 尝试=" + attempts + " " + dash(cause.getClass().getSimpleName()));
                } else {
                    last = AsrFailure.of(AsrFailure.Kind.SERVER, cause.toString());
                    log(job, "SERVER 尝试=" + attempts + " " + dash(cause.getClass().getSimpleName()));
                }
            } catch (InterruptedException ie) {
                future.cancel(true);
                abandoned = true;
                Thread.currentThread().interrupt();
                if (!job.cancelled) fail(job, AsrFailure.of(AsrFailure.Kind.NETWORK, "interrupted"));
                return;
            } finally {
                job.transport = null;
                final AsrTransport t = transport;
                if (abandoned) {
                    // 到点/中断：abort 交给独立线程，避免底层 close 阻塞会话
                    try {
                        ABORTER.execute(() -> {
                            try { t.abort(); } catch (Throwable ignored) { }
                        });
                    } catch (Throwable ignored) { }
                } else {
                    try { transport.abort(); } catch (Throwable ignored) { }
                }
            }

            if (!isCurrent(job)) return;
            long retryAfterMs = response == null ? -1L : response.retryAfterMs;
            if (last == null || !policy.shouldRetry(attempts, last, retryAfterMs)) break;
            long delay = policy.delayMs(last, retryAfterMs);
            long remaining = remainingMs(deadlineNs);
            if (!policy.fitsBudget(remaining, delay)) {
                log(job, "剩余预算 " + remaining + "ms 不足，不重试（" + last.kind() + "）");
                break;
            }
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
        if (job != null) cancelJob(job);
    }

    public boolean isBusy() {
        synchronized (lock) {
            return current != null;
        }
    }

    // ---------------- 内部 ----------------

    private void cancelJob(Job job) {
        AsrTransport transport;
        synchronized (lock) {
            job.cancelled = true;
            transport = job.transport;
        }
        if (transport != null) {
            try { transport.abort(); } catch (Throwable ignored) { }
        }
    }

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

    private long remainingMs(long deadlineNs) {
        return (deadlineNs - nanoClock.getAsLong()) / 1_000_000L;
    }

    private long elapsedMs(long startNs) {
        return (nanoClock.getAsLong() - startNs) / 1_000_000L;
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

    /** 厂商 message，只进 debug 日志（截断由 {@link AsrFailure} 负责）。 */
    public static String extractProviderMessage(String body) {
        if (body == null) return "";
        int key = body.indexOf("\"message\"");
        if (key < 0) return "";
        String sub = body.substring(key);
        int colon = sub.indexOf(':');
        if (colon < 0) return "";
        return extractText("{\"text\"" + sub.substring(colon) + "}");
    }
}
