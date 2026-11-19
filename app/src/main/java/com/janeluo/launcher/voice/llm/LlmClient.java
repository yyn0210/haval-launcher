package com.janeluo.launcher.voice.llm;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.janeluo.launcher.voice.VoiceProbe;
import com.janeluo.launcher.voice.net.HttpLite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * OpenAI 兼容 {@code POST {base}/chat/completions}，SSE 流式。
 *
 * 解析 delta.content 与 delta.tool_calls；工具调用执行后由调用方把 tool 消息回填再请求一轮。
 * 超时策略（A5）：首字 8s、单轮总时长 30s，超时立刻中止并按"超时"播报。
 */
public final class LlmClient {
    public static final class ToolCall {
        public String id = "";
        public String name = "";
        public String arguments = "";
    }

    public interface Callback {
        /** 已生成的文本（累计），用于首句提前播报。 */
        void onPartial(String textSoFar);
        /** 模型要求调用工具；content 可能为空串。 */
        void onToolCalls(List<ToolCall> calls, String content);
        /** 纯文本回答结束。 */
        void onDone(String content);
        void onError(String message);
    }

    private final LlmConfig cfg;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "voice-llm");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean cancelled;

    public LlmClient(LlmConfig c) { cfg = c; }

    public void cancel() { cancelled = true; }

    /**
     * @param messages   完整消息数组（含 system / 历史 / 本轮）
     * @param toolsJson  工具定义 JSON 数组字符串；null 表示不允许工具（第二轮回复用）
     */
    public void chat(JSONArray messages, String toolsJson, Callback cb) {
        cancelled = false;
        if (!cfg.usable()) {
            main.post(() -> cb.onError("未配置对话服务"));
            return;
        }
        io.execute(() -> {
            long start = SystemClock.elapsedRealtime();
            StringBuilder content = new StringBuilder();
            Map<Integer, ToolCall> calls = new TreeMap<>();
            String[] abortReason = {null};
            String lastError = null;
            try {
                String body = buildBody(messages, toolsJson);
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", "Bearer " + cfg.apiKey);
                final long[] firstTokenAt = {0L};
                // 读超时 8s：SSE 正常回流时每行都会重置超时，
                // 完全静默（首字迟迟不来）就是首字超时，按 Spec 中止
                int lines = HttpLite.postJsonStream(cfg.baseUrl + "/chat/completions",
                        headers, body, 5000, (int) LlmConfig.FIRST_TOKEN_TIMEOUT_MS, line -> {
                            if (cancelled) return false;
                            long now = SystemClock.elapsedRealtime();
                            if (firstTokenAt[0] == 0 && now - start > LlmConfig.FIRST_TOKEN_TIMEOUT_MS) {
                                abortReason[0] = "首字超时";
                                return false;
                            }
                            if (now - start > LlmConfig.TOTAL_TIMEOUT_MS) {
                                abortReason[0] = "总时长超时";
                                return false;
                            }
                            if (line == null || line.isEmpty() || line.startsWith(":")) return true;
                            if (!line.startsWith("data:")) return true;
                            String payload = line.substring(5).trim();
                            if ("[DONE]".equals(payload)) return true;
                            try {
                                JSONObject o = new JSONObject(payload);
                                JSONArray choices = o.optJSONArray("choices");
                                if (choices == null || choices.length() == 0) return true;
                                JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                                if (delta == null) return true;
                                // Android 的 optString 会把 JSON null 变成字符串 "null"：
                                // 流式尾包常见 "content": null，必须按类型判断，否则回答末尾会出现 nullnull
                                Object rawContent = delta.opt("content");
                                String piece = rawContent instanceof String ? (String) rawContent : "";
                                if (!piece.isEmpty()) {
                                    if (firstTokenAt[0] == 0) firstTokenAt[0] = now;
                                    content.append(piece);
                                    final String soFar = content.toString();
                                    main.post(() -> cb.onPartial(soFar));
                                }
                                JSONArray tc = delta.optJSONArray("tool_calls");
                                if (tc != null) {
                                    for (int i = 0; i < tc.length(); i++) {
                                        JSONObject c = tc.getJSONObject(i);
                                        int idx = c.optInt("index", i);
                                        ToolCall call = calls.get(idx);
                                        if (call == null) {
                                            call = new ToolCall();
                                            calls.put(idx, call);
                                        }
                                        Object idRaw = c.opt("id");
                                        String id = idRaw instanceof String ? (String) idRaw : "";
                                        if (!id.isEmpty()) call.id = id;
                                        JSONObject fn = c.optJSONObject("function");
                                        if (fn != null) {
                                            Object nmRaw = fn.opt("name");
                                            String nm = nmRaw instanceof String ? (String) nmRaw : "";
                                            if (!nm.isEmpty()) call.name = nm;
                                            Object argRaw = fn.opt("arguments");
                                            if (argRaw instanceof String) call.arguments += (String) argRaw;
                                        }
                                    }
                                }
                            } catch (Throwable t) {
                                VoiceProbe.log("LLM", "解析 SSE 行失败: " + t);
                            }
                            return true;
                        });
                VoiceProbe.log("LLM", "SSE 结束 lines=" + lines + " chars=" + content.length()
                        + " tools=" + calls.size() + " " + (now() - start) + "ms");
            } catch (Throwable e) {
                lastError = String.valueOf(e);
                VoiceProbe.log("LLM", "请求失败: " + e);
            }

            if (cancelled) return;
            if (abortReason[0] != null) {
                final String reason = abortReason[0];
                main.post(() -> cb.onError(reason));
                return;
            }
            if (lastError != null) {
                final String msg = lastError;
                main.post(() -> cb.onError("网络异常：" + msg));
                return;
            }
            if (!calls.isEmpty()) {
                final List<ToolCall> list = new ArrayList<>(calls.values());
                final String text = content.toString();
                main.post(() -> cb.onToolCalls(list, text));
                return;
            }
            final String text = content.toString();
            if (text.trim().isEmpty()) {
                main.post(() -> cb.onError("模型没有返回内容"));
            } else {
                main.post(() -> cb.onDone(text));
            }
        });
    }

    private String buildBody(JSONArray messages, String toolsJson) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", cfg.model);
        body.put("messages", messages);
        body.put("stream", true);
        body.put("temperature", cfg.temperature);
        if (toolsJson != null && !toolsJson.isEmpty()) {
            body.put("tools", new JSONArray(toolsJson));
            body.put("tool_choice", "auto");
        }
        return body.toString();
    }

    private static long now() { return SystemClock.elapsedRealtime(); }
}
