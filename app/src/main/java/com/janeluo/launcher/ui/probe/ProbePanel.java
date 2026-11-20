package com.janeluo.launcher.ui.probe;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.probe.ProbeExport;
import com.janeluo.launcher.probe.ProbeReport;
import com.janeluo.launcher.probe.ProbeServer;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.ui.HomeActivity;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.ProbeLog;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.List;

/**
 * 数据探针面板（2026-11-12）：实车联调用的「黑匣子驾驶舱」。
 *
 * 左：完整状态快照（设备/通道/权限/网络/车辆/空调/媒体/导航/天气/越野/连接/原始键值）。
 * 右：事件总线 + 原始日志双流，自动滚底。
 * 底：HTTP 服务地址 + 导出目录；顶部：刷新 / 导出 / 扫码下载。
 *
 * 打开即启用手机下载服务，关闭面板即停止；UI 每 3s 自动快照、1.5s 刷日志。
 */
public class ProbePanel extends FrameLayout {
    private static final long TICK_MS = 1500;
    private static final int GREEN = 0xFF44D7A8;
    private static final int AMBER = 0xFFF5B84B;
    private static final int RED = 0xFFF17C7C;
    private static final int GRAY = 0xFF93A4BC;

    private final HomeActivity home;
    private final boolean embedded;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ProbeServer server = ProbeServer.get();

    private TextView snapshotView, snapshotHint;
    private ScrollView snapshotScroll;
    private TextView eventView, logView;
    private ScrollView eventScroll, logScroll;
    private TextView chipAdapter, chipAptiv, chipHvac, chipAmap, chipMedia, chipNls, chipWifi, chipLoc;
    private TextView footerInfo, autoLabel;
    private Dialog qrDialog;

    private boolean autoRefresh = true;
    private int tick;
    private String lastEventText = "";
    private String lastLogText = "";
    private String lastExport = "";

    public ProbePanel(HomeActivity home) {
        this(home, false);
    }

    /**
     * @param embedded true = 作为设置页内容区子页承载：不自带关闭按钮、内边距交给宿主，
     *                 否则保持原有的全屏探针浮层形态。
     */
    public ProbePanel(HomeActivity home, boolean embedded) {
        super(home);
        this.home = home;
        this.embedded = embedded;
        setClickable(true);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A0E16, 0xFF05070C}));

        LinearLayout root = new LinearLayout(home);
        root.setOrientation(LinearLayout.VERTICAL);
        if (embedded) root.setPadding(0, 0, 0, 0);
        else root.setPadding(Ui.px(40), Ui.px(20), Ui.px(40), Ui.px(16));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(76)));

        root.addView(buildChips(), new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(44)));

        LinearLayout body = new LinearLayout(home);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = Ui.px(12);
        root.addView(body, bodyLp);

        body.addView(buildSnapshotCard(), new LinearLayout.LayoutParams(
                0, LayoutParams.MATCH_PARENT, 1.28f));

        LinearLayout right = new LinearLayout(home);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, LayoutParams.MATCH_PARENT, 1f);
        rightLp.leftMargin = Ui.px(12);
        body.addView(right, rightLp);
        right.addView(buildStreamCard("事件总线", true), new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        logLp.topMargin = Ui.px(12);
        right.addView(buildStreamCard("原始日志", false), logLp);

        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(40));
        footerLp.topMargin = Ui.px(8);
        root.addView(buildFooter(), footerLp);
    }

    // ---------------- 布局 ----------------

    private View buildHeader() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(getContext());
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(titleBox, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        TextView title = new TextView(getContext());
        title.setText("数据探针");
        Design.type(title, 34f, Theme.onDarkPrimary(), Design.light(), -0.02f);
        titleBox.addView(title);

        TextView sub = new TextView(getContext());
        sub.setText("实车联调快照 · 通道/权限/原始键值 · 事件与日志 · 扫码下载");
        Design.body(sub, 13f, Theme.onDarkSecondary());
        titleBox.addView(sub);
        if (embedded) titleBox.setVisibility(GONE);   // 设置页返回条已显示「数据探针」

        if (embedded) {
            android.view.View spacer = new android.view.View(getContext());
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        }

        row.addView(action(Icons.REFRESH, "刷新", false, v -> {
            refreshSnapshot();
            refreshStreams(true);
            home.toast("探针快照已刷新");
        }), new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.px(44)));

        LinearLayout.LayoutParams gap1 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(44));
        gap1.leftMargin = Ui.px(10);
        row.addView(action(Icons.INFO, "导出文件", false, v -> exportFiles()), gap1);

        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.px(44));
        gap2.leftMargin = Ui.px(10);
        row.addView(action(Icons.SEARCH, "扫码下载", true, v -> showQr()), gap2);

        if (embedded) return row;   // 页内子页由设置页的返回条负责关闭

        LinearLayout close = new LinearLayout(getContext());
        close.setGravity(Gravity.CENTER);
        close.setBackground(Design.ripple(Design.roundRect(0x1AFFFFFF, Ui.px(22)),
                Ui.px(22), 0x22FFFFFF));
        IconView x = new IconView(getContext());
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.onDarkPrimary()).iconScale(0.42f);
        close.addView(x, new LinearLayout.LayoutParams(Ui.px(20), Ui.px(20)));
        close.setOnClickListener(v -> home.closeOverlay());
        Design.press(close, 0.9f);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                Ui.px(44), Ui.px(44));
        closeLp.leftMargin = Ui.px(12);
        row.addView(close, closeLp);
        return row;
    }

    private View buildChips() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        chipAdapter = addChip(row, "Adapter —");
        chipAptiv = addChip(row, "Aptiv —");
        chipHvac = addChip(row, "HVAC —");
        chipAmap = addChip(row, "高德 —");
        chipMedia = addChip(row, "媒体 —");
        chipNls = addChip(row, "通知权 —");
        chipWifi = addChip(row, "WiFi —");
        chipLoc = addChip(row, "定位 —");
        return row;
    }

    private TextView addChip(LinearLayout row, String text) {
        TextView chip = new TextView(getContext());
        chip.setText(text);
        Design.label(chip, 12.5f, GRAY);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setBackground(Design.roundRect(0x12FFFFFF, Ui.px(14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(40), 1f);
        lp.rightMargin = Ui.px(8);
        row.addView(chip, lp);
        return chip;
    }

    private View buildSnapshotCard() {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.px(18), Ui.px(14), Ui.px(18), Ui.px(12));
        card.setBackground(Design.roundRect(0x14FFFFFF, Ui.px(18)));

        LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(30)));

        TextView title = new TextView(getContext());
        title.setText("实时快照");
        Design.label(title, 16f, Theme.onDarkPrimary());
        head.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        snapshotHint = new TextView(getContext());
        Design.body(snapshotHint, 11f, GRAY);
        head.addView(snapshotHint);

        snapshotScroll = new ScrollView(getContext());
        snapshotScroll.setVerticalScrollBarEnabled(false);
        snapshotView = new TextView(getContext());
        snapshotView.setText("采集中…");
        Design.type(snapshotView, 12.5f, 0xFFD7E1EE, Typeface.MONOSPACE, 0f);
        snapshotView.setLineSpacing(Ui.px(2), 1f);
        snapshotScroll.addView(snapshotView, new ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = Ui.px(6);
        card.addView(snapshotScroll, slp);
        return card;
    }

    private View buildStreamCard(String titleText, boolean events) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.px(16), Ui.px(12), Ui.px(16), Ui.px(10));
        card.setBackground(Design.roundRect(0x14FFFFFF, Ui.px(18)));

        TextView title = new TextView(getContext());
        title.setText(titleText);
        Design.label(title, 15f, Theme.onDarkPrimary());
        card.addView(title, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(24)));

        ScrollView scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        TextView view = new TextView(getContext());
        view.setText(events ? "等待事件…" : "等待日志…");
        Design.type(view, 11f, 0xFFB9C6D8, Typeface.MONOSPACE, 0f);
        view.setLineSpacing(Ui.px(2), 1f);
        scroll.addView(view, new ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = Ui.px(4);
        card.addView(scroll, lp);

        if (events) {
            eventView = view;
            eventScroll = scroll;
        } else {
            logView = view;
            logScroll = scroll;
        }
        return card;
    }

    private View buildFooter() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        footerInfo = new TextView(getContext());
        Design.body(footerInfo, 11f, GRAY);
        footerInfo.setSingleLine(true);
        footerInfo.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(footerInfo, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        autoLabel = new TextView(getContext());
        Design.label(autoLabel, 12f, Theme.accent());
        autoLabel.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
        autoLabel.setBackground(Design.ripple(Design.roundRect(Theme.accentSoft(0x26), Ui.px(14)),
                Ui.px(14), 0x22FFFFFF));
        autoLabel.setOnClickListener(v -> {
            autoRefresh = !autoRefresh;
            renderAuto();
        });
        row.addView(autoLabel);
        renderAuto();
        return row;
    }

    private View action(String icon, String label, boolean primary, OnClickListener click) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.px(16), 0, Ui.px(18), 0);
        box.setBackground(Design.ripple(Design.roundRect(
                primary ? Theme.accent() : 0x1FFFFFFF, Ui.px(22)),
                Ui.px(22), 0x33FFFFFF));
        IconView iv = new IconView(getContext());
        iv.icon(icon).stroke(1.8f)
                .color(primary ? Theme.accentInk() : Theme.onDarkPrimary())
                .iconScale(0.44f);
        box.addView(iv, new LinearLayout.LayoutParams(Ui.px(18), Ui.px(18)));
        TextView t = new TextView(getContext());
        t.setText(label);
        Design.label(t, 14f, primary ? Theme.accentInk() : Theme.onDarkPrimary());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.px(7);
        box.addView(t, tlp);
        box.setOnClickListener(click);
        Design.press(box, 0.95f);
        return box;
    }

    // ---------------- 刷新 ----------------

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!server.isRunning() && !server.start(getContext())) {
            home.toast("探针 HTTP 服务启动失败（端口被占用）");
        }
        refreshSnapshot();
        refreshStreams(true);
        handler.postDelayed(ticker, TICK_MS);
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(ticker);
        server.stop();
        if (qrDialog != null) {
            try { qrDialog.dismiss(); } catch (Throwable ignored) {}
            qrDialog = null;
        }
        super.onDetachedFromWindow();
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!autoRefresh) {
                handler.postDelayed(this, TICK_MS);
                return;
            }
            tick++;
            if (tick % 2 == 0) refreshSnapshot();
            refreshStreams(false);
            handler.postDelayed(this, TICK_MS);
        }
    };

    private void refreshSnapshot() {
        try {
            ProbeReport.Report report = ProbeReport.capture(getContext());
            int y = snapshotScroll.getScrollY();
            snapshotView.setText(report.toText());
            snapshotScroll.scrollTo(0, y);
            String time = report.generated.length() >= 23
                    ? report.generated.substring(11, 23) : report.generated;
            snapshotHint.setText("快照 " + time);
            updateChips(report);
            updateFooter();
        } catch (Throwable t) {
            L.e("probe panel snapshot", t);
            snapshotView.setText("快照生成失败: " + t);
        }
    }

    private void refreshStreams(boolean force) {
        List<String> events = ProbeLog.tailEvents(90);
        List<String> logs = ProbeLog.tailLogs(160);
        setTail(eventView, eventScroll, joinLines(events, "等待事件…"), force, true);
        setTail(logView, logScroll, joinLines(logs, "等待日志…"), force, false);
    }

    private void setTail(TextView view, ScrollView scroll, String text, boolean force,
                         boolean isEvent) {
        String last = isEvent ? lastEventText : lastLogText;
        if (!force && text.equals(last)) return;
        if (isEvent) lastEventText = text;
        else lastLogText = text;
        boolean atBottom = scroll.getScrollY() + scroll.getHeight() >= view.getHeight() - Ui.px(20);
        int y = scroll.getScrollY();
        view.setText(text);
        if (atBottom) {
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        } else {
            scroll.scrollTo(0, y);
        }
    }

    private static String joinLines(List<String> lines, String empty) {
        if (lines == null || lines.isEmpty()) return empty;
        StringBuilder sb = new StringBuilder();
        for (String s : lines) sb.append(s).append('\n');
        return sb.toString();
    }

    private void updateChips(ProbeReport.Report r) {
        boolean adapter = bool(r, "channels", "adapter_connected");
        boolean aptiv = bool(r, "channels", "aptiv_function_available");
        boolean hvac = bool(r, "channels", "hvac_real_available");
        boolean amap = bool(r, "channels", "amap_map_available");
        boolean media = bool(r, "channels", "media_real_available");
        boolean denied = bool(r, "channels", "media_access_denied");
        boolean nls = bool(r, "channels", "nls_enabled") || bool(r, "channels", "nls_connected");
        String ip = r.value("network", "ipv4_preferred");
        boolean wifi = !ip.isEmpty();
        boolean loc = "granted".equals(r.value("permissions", "android.ACCESS_FINE_LOCATION"));

        chip(chipAdapter, "Adapter " + (adapter ? "已连接" : "断开"), adapter ? GREEN : RED);
        chip(chipAptiv, "Aptiv " + (aptiv ? "可用" : "不可用"), aptiv ? GREEN : RED);
        chip(chipHvac, "HVAC " + (hvac ? "可用" : "不可用"), hvac ? GREEN : RED);
        chip(chipAmap, "高德 " + (amap ? "可用" : "不可用"), amap ? GREEN : RED);
        chip(chipMedia, "媒体 " + (media ? "可用" : denied ? "无权限" : "无会话"),
                media ? GREEN : denied ? AMBER : GRAY);
        chip(chipNls, "通知权 " + (nls ? "已开" : "未开"), nls ? GREEN : GRAY);
        chip(chipWifi, "WiFi " + (wifi ? ip : "未连接"), wifi ? GREEN : GRAY);
        chip(chipLoc, "定位 " + (loc ? "已授权" : "未授权"), loc ? GREEN : AMBER);
    }

    private void updateFooter() {
        String url = server.url();
        String serverText;
        if (server.isRunning()) {
            serverText = url != null ? "下载服务 " + url : "下载服务已启动 · 无局域网地址（先连 Wi-Fi/热点）";
        } else {
            serverText = "下载服务未启动";
        }
        footerInfo.setText(serverText + "    ·    "
                + (lastExport.isEmpty() ? "导出目录 Download/H6Probe" : "已导出 " + lastExport));
    }

    private static boolean bool(ProbeReport.Report r, String section, String key) {
        return "true".equals(r.value(section, key));
    }

    private void chip(TextView tv, String text, int color) {
        tv.setText(text);
        tv.setTextColor(color);
        tv.setBackground(Design.roundRect(Design.alpha(color, 0x1F), Ui.px(14)));
    }

    private void renderAuto() {
        autoLabel.setText(autoRefresh ? "自动刷新 · 开" : "自动刷新 · 关");
        autoLabel.setTextColor(autoRefresh ? Theme.accent() : GRAY);
        autoLabel.setBackground(Design.roundRect(
                autoRefresh ? Theme.accentSoft(0x26) : 0x12FFFFFF, Ui.px(14)));
    }

    // ---------------- 导出 / 二维码 ----------------

    private void exportFiles() {
        home.toast("正在导出探针报告…");
        final Context app = getContext().getApplicationContext();
        new Thread(() -> {
            ProbeExport.Result result = ProbeExport.exportAll(app);
            handler.post(() -> {
                if (result.ok()) {
                    lastExport = result.dir.getAbsolutePath();
                    updateFooter();
                    home.toast("已导出 " + result.txt.getName() + " · " + lastExport);
                } else {
                    home.toast("导出失败：" + result.error);
                }
            });
        }, "probe-export").start();
    }

    private void showQr() {
        if (!server.isRunning()) {
            if (!server.start(getContext())) {
                home.toast("探针 HTTP 服务启动失败（端口被占用）");
                return;
            }
        }
        final String url = server.url();
        if (url == null) {
            GlassDialog.info(getContext(), "扫码下载",
                    "未找到局域网地址。\n请先把车机连接到 Wi-Fi/热点，或开启车机热点后再扫码；"
                            + "也可以点「导出文件」后用 U 盘/ADB 取走报告。");
            return;
        }

        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(Ui.px(24), Ui.px(20), Ui.px(24), Ui.px(20));
        panel.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(28)));

        TextView title = new TextView(getContext());
        title.setText("扫码下载探针报告");
        Design.type(title, 24f, Theme.ink(), Design.medium(), 0f);
        panel.addView(title, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(getContext());
        hint.setText("手机连同一 Wi-Fi 后扫码；页面提供 TXT / JSON / 原始日志下载。");
        Design.body(hint, 13f, Theme.inkSecondary());
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.px(6), 0, Ui.px(14));
        panel.addView(hint, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        QrCodeView qr = new QrCodeView(getContext());
        boolean encoded = qr.setContent(url);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                Ui.px(300), Ui.px(300));
        panel.addView(qr, qlp);

        TextView urlText = new TextView(getContext());
        urlText.setText(url);
        Design.body(urlText, 15f, Theme.accent());
        urlText.setGravity(Gravity.CENTER);
        urlText.setTextIsSelectable(true);
        urlText.setPadding(0, Ui.px(14), 0, Ui.px(4));
        panel.addView(urlText, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        List<String> urls = server.urls();
        if (urls.size() > 1) {
            StringBuilder sb = new StringBuilder("备用地址：");
            for (int i = 0; i < urls.size(); i++) {
                if (i > 0) sb.append("  ");
                sb.append(urls.get(i));
            }
            TextView alt = new TextView(getContext());
            alt.setText(sb);
            Design.body(alt, 10.5f, Theme.inkTertiary());
            alt.setGravity(Gravity.CENTER);
            alt.setPadding(0, Ui.px(4), 0, 0);
            panel.addView(alt, new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }

        if (!encoded) {
            TextView err = new TextView(getContext());
            err.setText("二维码生成失败，请直接使用上面的链接");
            Design.body(err, 12f, AMBER);
            panel.addView(err);
        }

        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.px(52));
        blp.topMargin = Ui.px(16);
        panel.addView(buttons, blp);

        Dialog dialog = new Dialog(getContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);

        TextView copy = dialogButton("复制链接", false, () -> {
            ClipboardManager cm = (ClipboardManager) getContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("探针下载地址", url));
            home.toast("链接已复制");
        });
        buttons.addView(copy, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        TextView close = dialogButton("关闭", true, dialog::dismiss);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, LayoutParams.MATCH_PARENT, 1f);
        clp.leftMargin = Ui.px(10);
        buttons.addView(close, clp);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.65f;
            w.setAttributes(lp);
            w.setLayout(Ui.px(430), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        qrDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (qrDialog == dialog) qrDialog = null;
        });
        dialog.show();
    }

    private TextView dialogButton(String text, boolean primary, Runnable click) {
        TextView b = new TextView(getContext());
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        Design.label(b, 15f, primary ? Theme.accentInk() : Theme.ink());
        b.setBackground(Design.ripple(Design.roundRect(
                primary ? Theme.accent() : Theme.chipBg(), Ui.px(24)), Ui.px(24), 0x33FFFFFF));
        b.setOnClickListener(v -> click.run());
        Design.press(b, 0.96f);
        return b;
    }
}
