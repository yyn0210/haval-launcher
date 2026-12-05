package com.janeluo.launcher.voice.net;

import com.janeluo.launcher.voice.LogPrivacy;
import com.janeluo.launcher.voice.VoiceProbe;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 演示/自检用的本地实时识别 mock 服务（127.0.0.1）。
 *
 * 跑的是完整的 WebSocket + OpenAI Realtime 转写语义：会话建立后等待
 * {@code input_audio_buffer.commit}/{@code finish}，再按 250ms 间隔回流
 * {@code conversation.item.input_audio_transcription.delta}，最后
 * {@code ...completed}。这样模拟器验收覆盖的是同一条协议链路，
 * 而不是 UI 层伪造 partial。
 *
 * 只监听回环地址，只服务一个客户端；随演示模式启停。
 */
public final class MockRealtimeServer {
    private ServerSocket server;
    private Thread acceptThread;
    private volatile boolean running;
    private int port;
    private volatile String text = "打开空调";

    public synchronized boolean start() {
        if (running) return true;
        try {
            server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            port = server.getLocalPort();
            running = true;
            acceptThread = new Thread(this::acceptLoop, "voice-mock-asr");
            acceptThread.setDaemon(true);
            acceptThread.start();
            VoiceProbe.log("实时识别", "mock 实时服务已启动 127.0.0.1:" + port);
            return true;
        } catch (Throwable t) {
            VoiceProbe.log("实时识别", "mock 实时服务启动失败: " + t);
            return false;
        }
    }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Throwable ignored) {}
        server = null;
        acceptThread = null;
    }

    public boolean running() { return running; }

    public String url() { return "ws://127.0.0.1:" + port + "/v1/realtime"; }

    /** 本次演示要说的话（由 MockAsrEngine 的预设文本驱动）。 */
    public void setText(String t) {
        text = t == null || t.trim().isEmpty() ? "打开空调" : t.trim();
    }

    private void acceptLoop() {
        while (running) {
            Socket s = null;
            try {
                s = server.accept();
                final Socket conn = s;
                Thread t = new Thread(() -> handle(conn), "voice-mock-asr-conn");
                t.setDaemon(true);
                t.start();
            } catch (Throwable t) {
                if (running) VoiceProbe.log("实时识别", "mock 接受连接失败: " + t);
                try { if (s != null) s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void handle(Socket socket) {
        OutputStream out = null;
        Thread emitter = null;
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            String head = WebSocketLite.readHttpHead(in);
            String key = WebSocketLite.headerValue(head, "Sec-WebSocket-Key");
            if (key == null) {
                socket.close();
                return;
            }
            String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + WebSocketLite.acceptKey(key) + "\r\n\r\n";
            out.write(resp.getBytes(StandardCharsets.UTF_8));
            out.flush();
            send(out, "{\"type\":\"session.created\",\"session\":{\"type\":\"transcription\"}}");

            while (running && !socket.isClosed()) {
                WebSocketLite.Frame f = WebSocketLite.readFrame(in);
                if (f == null) break;
                if (f.opcode == 0x8) break; // close
                if (f.opcode != 0x1) continue; // 只处理文本控制帧，音频分片忽略
                String msg = new String(f.payload, StandardCharsets.UTF_8);
                String type = typeOf(msg);
                if ("session.update".equals(type)) {
                    send(out, "{\"type\":\"session.updated\"}");
                } else if ("input_audio_buffer.commit".equals(type)
                        || "input_audio_buffer.finish".equals(type)
                        || "finish".equals(type)) {
                    if (emitter == null || !emitter.isAlive()) {
                        final OutputStream os = out;
                        emitter = new Thread(() -> emit(os, text), "voice-mock-asr-emit");
                        emitter.setDaemon(true);
                        emitter.start();
                    }
                } else if ("session.cancel".equals(type) || "cancel".equals(type)) {
                    break;
                }
            }
        } catch (Throwable t) {
            if (running) VoiceProbe.log("实时识别", "mock 连接异常: " + t);
        } finally {
            try { socket.close(); } catch (Throwable ignored) {}
        }
    }

    private void emit(OutputStream out, String full) {
        try {
            StringBuilder acc = new StringBuilder();
            // 约 6 个分片、每 250ms 一片，长句也能在 1.5s 内完成，避免等待超时回退
            int step = Math.max(1, (full.length() + 5) / 6);
            for (int i = 0; i < full.length(); i += step) {
                if (!running) return;
                acc.append(full, i, Math.min(full.length(), i + step));
                JSONObject o = new JSONObject();
                o.put("type", "conversation.item.input_audio_transcription.delta");
                o.put("delta", full.substring(i, Math.min(full.length(), i + step)));
                send(out, o.toString());
                Thread.sleep(250L);
            }
            JSONObject done = new JSONObject();
            done.put("type", "conversation.item.input_audio_transcription.completed");
            done.put("transcript", full);
            done.put("audio_duration_ms", Math.max(800, full.length() * 180));
            send(out, done.toString());
            VoiceProbe.log("实时识别", "mock 完成 " + LogPrivacy.textHint("text", full));
        } catch (Throwable t) {
            if (running) VoiceProbe.log("实时识别", "mock 回流失败: " + t);
        }
    }

    private static void send(OutputStream out, String text) {
        try {
            synchronized (out) {
                out.write(WebSocketLite.encodeFrame(0x1, text.getBytes(StandardCharsets.UTF_8), false));
                out.flush();
            }
        } catch (Throwable ignored) {}
    }

    private static String typeOf(String json) {
        try {
            return new JSONObject(json).optString("type", "");
        } catch (Throwable t) {
            return "";
        }
    }
}
