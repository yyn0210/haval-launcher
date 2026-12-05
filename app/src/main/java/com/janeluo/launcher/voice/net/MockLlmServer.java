package com.janeluo.launcher.voice.net;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 演示/自检用的本地 mock LLM 端点（A5）：在 127.0.0.1 上起一个极小的
 * OpenAI 兼容 {@code /v1/chat/completions}，返回真实 SSE 流（含 tool_calls）。
 *
 * 这样演示模式走的是**同一个** LlmClient（SSE 解析、工具调用、结果回填、第二轮回复），
 * 而不是绕过网络层另写一条本地分支，验收时能把协议链路跑通。
 *
 * 只监听回环地址、只服务 127.0.0.1，不对外暴露。
 */
public final class MockLlmServer {
    private ServerSocket server;
    private Thread thread;
    private volatile boolean running;
    private int port;

    public synchronized boolean start() {
        if (running) return true;
        try {
            server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            port = server.getLocalPort();
            running = true;
            thread = new Thread(this::loop, "voice-mock-llm");
            thread.setDaemon(true);
            thread.start();
            VoiceProbe.log("LLM", "mock 端点已启动 127.0.0.1:" + port);
            return true;
        } catch (Throwable t) {
            VoiceProbe.log("LLM", "mock 端点启动失败: " + t);
            return false;
        }
    }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Throwable ignored) {}
        server = null;
        thread = null;
    }

    public String baseUrl() { return "http://127.0.0.1:" + port + "/v1"; }

    public boolean running() { return running; }

    private void loop() {
        while (running) {
            Socket s = null;
            try {
                s = server.accept();
                handle(s);
            } catch (Throwable t) {
                if (running) VoiceProbe.log("LLM", "mock 连接异常: " + t);
            } finally {
                try { if (s != null) s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void handle(Socket socket) throws Exception {
        socket.setSoTimeout(4000);
        InputStream in = socket.getInputStream();
        String headers = readHeaders(in);
        int length = 0;
        for (String line : headers.split("\r\n")) {
            if (line.toLowerCase().startsWith("content-length:")) {
                length = Integer.parseInt(line.substring(15).trim());
            }
        }
        byte[] body = readBody(in, length);
        String request = new String(body, StandardCharsets.UTF_8);
        JSONObject req;
        try {
            req = new JSONObject(request);
        } catch (Throwable t) {
            req = new JSONObject();
        }
        // 演示端点故意留 450ms"思考时间"：让 THINKING / "AI 生成中" 可见，也更像真实链路
        try { Thread.sleep(450L); } catch (InterruptedException ignored) {}
        OutputStream out = socket.getOutputStream();
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/event-stream; charset=utf-8\r\n"
                + "Cache-Control: no-cache\r\n"
                + "Connection: close\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.flush();
        writeStream(out, req);
        out.flush();
    }

    /**
     * 真流式：按 10 字左右切片，每片 90ms 推一次 SSE，[DONE] 收尾。
     * 这样演示模式也能看到"逐字上屏 + 光标"，而不是一次性整段出现。
     */
    private void writeStream(OutputStream out, JSONObject req) throws Exception {
        JSONArray messages = req.optJSONArray("messages");
        boolean hasTools = req.has("tools");
        String lastRole = "";
        String userText = "";
        String toolResult = "";
        if (messages != null) {
            for (int i = 0; i < messages.length(); i++) {
                JSONObject m = messages.getJSONObject(i);
                String role = m.optString("role", "");
                lastRole = role;
                if ("user".equals(role)) userText = m.optString("content", "");
                if ("tool".equals(role)) toolResult = m.optString("content", "");
            }
        }
        if ("tool".equals(lastRole)) {
            String text = toolResult.isEmpty() ? "好了" : toolResult;
            VoiceProbe.log("LLM", "mock 第二轮 " + LogPrivacy.textHint("text", text));
            streamText(out, text);
            return;
        }
        JSONObject tool = hasTools ? pickTool(userText) : null;
        if (tool != null) {
            String name = tool.optString("name");
            String args = tool.optString("arguments", "{}");
            String frame = "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
                    + "\"id\":\"mock_" + Math.abs(name.hashCode()) + "\",\"type\":\"function\","
                    + "\"function\":{\"name\":\"" + name + "\",\"arguments\":"
                    + JSONObject.quote(args) + "}}]}}]}\n\n";
            writeChunk(out, frame);
            writeChunk(out, "data: [DONE]\n\n");
            finishChunks(out);
            VoiceProbe.log("LLM", "mock 工具调用: " + name + " " + LogPrivacy.textHint("args", args));
            return;
        }
        String content = fallbackText(userText);
        VoiceProbe.log("LLM", "mock 文本回复 " + LogPrivacy.textHint("text", content));
        streamText(out, content);
    }

    private void streamText(OutputStream out, String text) throws Exception {
        int i = 0;
        while (i < text.length()) {
            int end = Math.min(text.length(), i + 6);
            writeChunk(out, sseContent(text.substring(i, end)));
            i = end;
            if (i < text.length()) {
                try { Thread.sleep(220L); } catch (InterruptedException ignored) {}
            }
        }
        writeChunk(out, "data: [DONE]\n\n");
        finishChunks(out);
    }

    /** 读到空行（CRLF CRLF）为止：用四态机，避免"只看上一字节"永远匹配不到。 */
    private static String readHeaders(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int state = 0; // 0 期望CR 1 期望LF 2 期望CR(空行) 3 期望LF(结束)
        while (true) {
            int c = in.read();
            if (c < 0) break;
            bos.write(c);
            if (state == 0) state = (c == '\r') ? 1 : 0;
            else if (state == 1) state = (c == '\n') ? 2 : (c == '\r' ? 1 : 0);
            else if (state == 2) state = (c == '\r') ? 3 : 0;
            else { state = (c == '\n') ? 4 : 0; }
            if (state == 4) break;
            if (bos.size() > 16384) break;
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readBody(InputStream in, int length) throws Exception {
        byte[] buf = new byte[Math.max(length, 0)];
        int read = 0;
        while (read < length) {
            int n = in.read(buf, read, length - read);
            if (n < 0) break;
            read += n;
        }
        return buf;
    }

    private static String sseContent(String text) throws Exception {
        JSONObject delta = new JSONObject().put("content", text);
        JSONObject choice = new JSONObject().put("index", 0).put("delta", delta);
        JSONObject obj = new JSONObject().put("choices", new JSONArray().put(choice));
        return "data: " + obj + "\n\n";
    }

    /** 极简意图 → 工具映射（只用于演示，真实模式由真模型判断）。 */
    private static JSONObject pickTool(String text) {
        if (text == null) return null;
        String t = text.replace(" ", "");
        try {
            if (t.contains("空调") || t.contains("热") || t.contains("冷")) {
                if (t.contains("热")) {
                    return tool("set_hvac", "{\"driver_temp_delta\":-2}");
                }
                boolean off = t.contains("关");
                return tool("set_hvac", "{\"hvac_on\":" + !off + "}");
            }
            if (t.contains("天窗") || t.contains("车窗") || t.contains("后备箱") || t.contains("氛围灯")) {
                String feature = t.contains("天窗") ? "sunroof"
                        : t.contains("车窗") ? "window" : t.contains("后备箱") ? "trunk" : "ambient_light";
                String action = t.contains("关") ? "close" : "open";
                return tool("set_car_feature", "{\"feature\":\"" + feature + "\",\"action\":\"" + action + "\"}");
            }
            if (t.contains("导航") || t.startsWith("去") || t.contains("我要去")) {
                String dest = t.replaceAll(".*(?:导航去|导航到|我要去|去|到)", "").trim();
                if (t.contains("回家") || t.equals("回家")) return tool("navigate", "{\"kind\":\"home\"}");
                if (dest.isEmpty()) dest = t;
                return tool("navigate", "{\"kind\":\"poi\",\"destination\":" + JSONObject.quote(dest) + "}");
            }
            if (t.contains("歌") || t.contains("听")) {
                String rest = t.replaceAll(".*(?:来一首|来首|想听|放一首|播一首|听一首|听)", "").trim();
                String artist = "";
                String song = rest;
                int de = rest.indexOf("的");
                if (de > 0 && de < rest.length() - 1) {
                    artist = rest.substring(0, de);
                    song = rest.substring(de + 1);
                }
                if ("歌".equals(song)) song = "";
                return tool("play_music", "{\"song\":" + JSONObject.quote(song)
                        + ",\"artist\":" + JSONObject.quote(artist) + "}");
            }
            if (t.contains("下一首") || t.contains("上一首") || t.contains("暂停") || t.equals("播放")) {
                String action = t.contains("下一首") ? "next" : t.contains("上一首") ? "previous"
                        : t.contains("暂停") ? "pause" : "play";
                return tool("media_control", "{\"action\":\"" + action + "\"}");
            }
            if (t.contains("胎压") || t.contains("续航") || t.contains("油量")
                    || t.contains("电量") || t.contains("车速") || t.contains("油耗")) {
                String field = t.contains("胎压") ? "tire" : t.contains("续航") ? "range"
                        : t.contains("油量") ? "fuel" : t.contains("电量") ? "battery"
                        : t.contains("车速") ? "speed" : "consumption";
                return tool("query_vehicle", "{\"field\":\"" + field + "\"}");
            }
            if (t.contains("打开") || t.contains("启动")) {
                String name = t.replaceAll(".*(?:打开|启动)", "").trim();
                if (!name.isEmpty() && !name.contains("设置") && !name.contains("控制中心")) {
                    return tool("open_app", "{\"name\":" + JSONObject.quote(name) + "}");
                }
            }
            if (t.contains("设置")) return tool("open_page", "{\"target\":\"panel\",\"panel\":\"settings\"}");
            if (t.contains("回桌面") || t.contains("回主页")) return tool("open_page", "{\"target\":\"home\"}");
        } catch (Throwable ignored) {}
        return null;
    }

    private static JSONObject tool(String name, String args) {
        try {
            return new JSONObject().put("name", name).put("arguments", args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String fallbackText(String userText) {
        if (userText != null && (userText.contains("天气") || userText.contains("几点"))) {
            String[] out = {null};
            if (com.janeluo.launcher.voice.skill.ChatSkills.localAnswer(userText, out)) return out[0];
        }
        return "我在呢。你可以让我开空调、导航或者放首歌。";
    }

    /** SSE 必须逐块 flush：没有 Content-Length 时客户端会缓冲到 EOF，流式就退化成"最后一次性出现"。 */
    private static void writeChunk(OutputStream out, String text) throws Exception {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        out.write((Integer.toHexString(b.length) + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void finishChunks(OutputStream out) throws Exception {
        out.write("0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
