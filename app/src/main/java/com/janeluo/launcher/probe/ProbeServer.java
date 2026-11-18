package com.janeluo.launcher.probe;

import android.content.Context;

import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.NetInfo;
import com.janeluo.launcher.util.ProbeLog;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 探针导出服务：车机本地起一个极简 HTTP 服务，手机扫码打开下载页。
 *
 * 不依赖 NanoHTTPD（工程零第三方依赖）：ServerSocket 顺序处理 GET/HEAD，
 * 只暴露 5 个固定路径，请求即时生成最新快照，不做文件系统目录浏览。
 * 端口默认 18765，占用时向后顺延；随探针面板关闭而停止。
 */
public final class ProbeServer {
    private static final int PORT_START = 18765;
    private static final int PORT_TRIES = 21;
    private static final int MAX_HEADER_LINES = 64;

    private static final ProbeServer sInstance = new ProbeServer();
    public static ProbeServer get() { return sInstance; }

    private Context app;
    private ServerSocket server;
    private Thread thread;
    private volatile int port = -1;
    private volatile boolean running;

    public synchronized boolean start(Context ctx) {
        if (running) return true;
        app = ctx.getApplicationContext();
        ServerSocket ss = null;
        int bound = -1;
        for (int p = PORT_START; p < PORT_START + PORT_TRIES; p++) {
            try {
                ServerSocket candidate = new ServerSocket();
                candidate.setReuseAddress(true);
                candidate.bind(new InetSocketAddress(p), 8);
                ss = candidate;
                bound = p;
                break;
            } catch (Throwable ignored) {}
        }
        if (ss == null) {
            L.w("probe server: no free port in " + PORT_START + ".." + (PORT_START + PORT_TRIES - 1));
            return false;
        }
        server = ss;
        port = bound;
        running = true;
        thread = new Thread(this::acceptLoop, "h6-probe-http");
        thread.setDaemon(true);
        thread.start();
        L.i("probe server listening on 0.0.0.0:" + port);
        return true;
    }

    public synchronized void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (Throwable ignored) {}
        server = null;
        port = -1;
    }

    public boolean isRunning() { return running; }
    public int port() { return port; }

    /** 扫码地址（优先 wlan/ap/eth）；无局域网地址时返回 null。 */
    public String url() {
        String ip = NetInfo.preferredIpv4();
        if (ip == null || port <= 0) return null;
        return "http://" + ip + ":" + port + "/";
    }

    public String localUrl() {
        return port <= 0 ? null : "http://127.0.0.1:" + port + "/";
    }

    /** 所有可用局域网地址（手机与车机可能不在首选网段时备用）。 */
    public java.util.List<String> urls() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (port <= 0) return out;
        for (String entry : NetInfo.ipv4Interfaces()) {
            String ip = NetInfo.ipOf(entry);
            if (ip != null && !ip.isEmpty()) out.add("http://" + ip + ":" + port + "/");
        }
        return out;
    }

    private void acceptLoop() {
        while (running) {
            Socket socket = null;
            try {
                socket = server.accept();
                handle(socket);
            } catch (SocketException se) {
                break;
            } catch (Throwable t) {
                if (running) L.w("probe http: " + t.getClass().getSimpleName());
            } finally {
                if (socket != null) {
                    try { socket.close(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void handle(Socket socket) throws Exception {
        socket.setSoTimeout(8000);
        InputStream in = socket.getInputStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String requestLine = reader.readLine();
        if (requestLine == null) return;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) return;
        String method = parts[0];
        String target = parts[1];
        for (int i = 0; i < MAX_HEADER_LINES; i++) {
            String line = reader.readLine();
            if (line == null || line.isEmpty()) break;
        }
        int q = target.indexOf('?');
        String path = q >= 0 ? target.substring(0, q) : target;
        ProbeLog.log("I", "probe http " + method + " " + path + " <- "
                + socket.getRemoteSocketAddress());

        int code = 200;
        String type = "text/plain; charset=utf-8";
        String disposition = null;
        byte[] body;

        switch (path) {
            case "/":
            case "/index.html":
                type = "text/html; charset=utf-8";
                body = buildIndexHtml().getBytes(StandardCharsets.UTF_8);
                break;
            case "/probe.txt":
                body = ProbeReport.capture(app).toText().getBytes(StandardCharsets.UTF_8);
                disposition = attachment("probe_" + stamp() + ".txt");
                break;
            case "/probe.json":
                body = ProbeReport.capture(app).toJson().getBytes(StandardCharsets.UTF_8);
                type = "application/json; charset=utf-8";
                disposition = attachment("probe_" + stamp() + ".json");
                break;
            case "/log.txt":
                body = ProbeLog.dumpLogs().getBytes(StandardCharsets.UTF_8);
                disposition = attachment("probe_log_" + stamp() + ".txt");
                break;
            case "/events.txt":
                body = ProbeLog.dumpEvents().getBytes(StandardCharsets.UTF_8);
                disposition = attachment("probe_events_" + stamp() + ".txt");
                break;
            case "/voice.txt":
                body = com.janeluo.launcher.voice.VoiceProbe.snapshot()
                        .getBytes(StandardCharsets.UTF_8);
                disposition = attachment("voice_" + stamp() + ".txt");
                break;
            case "/ping":
                body = "ok".getBytes(StandardCharsets.UTF_8);
                break;
            default:
                code = 404;
                body = "404 Not Found".getBytes(StandardCharsets.UTF_8);
        }
        writeResponse(socket.getOutputStream(), code, type, disposition, body,
                "HEAD".equalsIgnoreCase(method));
    }

    private void writeResponse(OutputStream out, int code, String type, String disposition,
                               byte[] body, boolean headOnly) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        PrintWriter w = new PrintWriter(new java.io.OutputStreamWriter(head, StandardCharsets.UTF_8));
        w.print("HTTP/1.1 " + code + (code == 200 ? " OK" : " Not Found") + "\r\n");
        w.print("Content-Type: " + type + "\r\n");
        w.print("Content-Length: " + body.length + "\r\n");
        w.print("Cache-Control: no-store, no-cache, must-revalidate\r\n");
        w.print("Pragma: no-cache\r\n");
        w.print("X-Content-Type-Options: nosniff\r\n");
        w.print("Connection: close\r\n");
        if (disposition != null) w.print("Content-Disposition: " + disposition + "\r\n");
        w.print("\r\n");
        w.flush();
        out.write(head.toByteArray());
        if (!headOnly) out.write(body);
        out.flush();
    }

    private String buildIndexHtml() {
        ProbeReport.Report report = ProbeReport.capture(app);
        String text = report.toText();
        String version = report.value("meta", "version_name");
        String versionCode = report.value("meta", "version_code");
        String model = report.value("meta", "device_model");
        String generated = report.generated;
        String preview = preview(text, 150);
        StringBuilder alts = new StringBuilder();
        List<String> urls = urls();
        for (String u : urls) {
            if (alts.length() > 0) alts.append(" · ");
            alts.append("<a href=\"").append(escAttr(u)).append("\">")
                    .append(escHtml(u)).append("</a>");
        }
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>H6 数据探针</title><style>"
                + ":root{color-scheme:dark}*{box-sizing:border-box}"
                + "body{margin:0;background:#070b12;color:#eaf0f8;"
                + "font:16px/1.55 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC',sans-serif}"
                + ".wrap{max-width:760px;margin:0 auto;padding:30px 20px 52px}"
                + "h1{font-size:24px;margin:0 0 6px;letter-spacing:-.02em}"
                + ".meta{color:#8fa0b8;font-size:13px;margin-bottom:22px}"
                + ".btn{display:block;padding:14px 18px;margin:12px 0;border-radius:14px;"
                + "background:#16202e;color:#eaf0f8;text-decoration:none;border:1px solid #263449}"
                + ".btn b{display:block;font-size:16px}.btn span{display:block;font-size:12px;color:#8fa0b8}"
                + ".btn.primary{background:#2563eb;border-color:#2563eb}"
                + ".btn.primary span{color:#c7dbff}"
                + "pre{background:#0e131d;border:1px solid #1e293b;border-radius:12px;padding:14px;"
                + "overflow:auto;font-size:12px;line-height:1.5;max-height:62vh;white-space:pre-wrap;"
                + "word-break:break-all}"
                + "details{margin-top:18px}summary{cursor:pointer;color:#9fb3cc;font-size:14px}"
                + ".alt{font-size:12px;color:#7f90a8;word-break:break-all;margin-top:18px}"
                + "</style></head><body><div class=\"wrap\">"
                + "<h1>H6 桌面 · 数据探针</h1>"
                + "<div class=\"meta\">生成于 " + escHtml(generated) + " · v"
                + escHtml(version) + " (" + escHtml(versionCode) + ") · " + escHtml(model) + "</div>"
                + "<a class=\"btn primary\" href=\"/probe.txt\">下载报告 TXT"
                + "<span>完整快照 · UTF-8 纯文本，适合贴回对话</span></a>"
                + "<a class=\"btn\" href=\"/probe.json\">下载报告 JSON"
                + "<span>同源数据 · 便于脚本解析</span></a>"
                + "<a class=\"btn\" href=\"/log.txt\">下载原始日志"
                + "<span>最近 500 条 L 日志（adapter/Aptiv/媒体/导航）</span></a>"
                + "<a class=\"btn\" href=\"/events.txt\">下载事件日志"
                + "<span>最近 400 条事件总线分发记录</span></a>"
                + "<details><summary>在线预览（前 150 行）</summary><pre>"
                + escHtml(preview) + "</pre></details>"
                + (alts.length() > 0 ? "<p class=\"alt\">可用地址：" + alts + "</p>" : "")
                + "</div></body></html>";
    }

    private static String preview(String text, int lines) {
        String[] all = text.split("\n", -1);
        int n = Math.min(lines, all.length);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(all[i]).append('\n');
        }
        if (all.length > n) sb.append("…（共 ").append(all.length).append(" 行，下载查看完整内容）");
        return sb.toString();
    }

    private static String attachment(String name) {
        return "attachment; filename=\"" + name + "\"";
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private static String escHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static String escAttr(String s) {
        return escHtml(s);
    }

    private ProbeServer() {}
}
