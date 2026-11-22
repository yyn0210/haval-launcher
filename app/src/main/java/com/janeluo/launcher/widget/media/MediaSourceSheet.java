package com.janeluo.launcher.widget.media;

import android.app.Dialog;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.ui.GlassDialog;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 音源面板（2026-11-10）：
 * - 上半区「正在播放」列出活跃会话，可直接切换会话（不拉起 App，也不会打断另一个应用）；
 * - 下半区「打开应用」列出已安装的媒体应用，点选即拉起；
 * - 每行都带应用图标、曲名/状态，和普通文字菜单相比更接近「媒体中心」而不是设置项。
 */
public final class MediaSourceSheet {
    public static void show(Context c, MediaState s, boolean demo) {
        final Dialog[] holder = new Dialog[1];
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.px(24), Ui.px(52), Ui.px(24), Ui.px(20));

        TextView title = new TextView(c);
        title.setText("音源");
        Design.type(title, 26f, Theme.ink(), Design.medium(), 0f);
        root.addView(title);

        TextView sub = new TextView(c);
        sub.setText("切换正在播放的会话，或打开其它音乐应用");
        Design.body(sub, 16f, Theme.inkTertiary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(3);
        slp.bottomMargin = Ui.px(14);
        root.addView(sub, slp);

        int sessionCount = demo ? 0 : s.sessions.size();
        if (sessionCount > 0) {
            root.addView(section(c, "正在播放 · " + sessionCount));
            for (int i = 0; i < s.sessions.size(); i++) {
                final MediaState.SessionInfo si = s.sessions.get(i);
                String status = si.playing ? "播放中" : "已暂停";
                String detail = TextUtils.isEmpty(si.title) ? status : si.title + " · " + status;
                root.addView(row(c, si.icon, TextUtils.isEmpty(si.appName) ? si.pkg : si.appName,
                        detail, si.current, () -> {
                            DataHub.get().media().selectSession(si.pkg);
                            dismiss(holder);
                        }));
            }
            root.addView(divider(c));
        }

        root.addView(section(c, "打开应用"));
        int shown = 0;
        for (int i = 0; i < s.sources.size(); i++) {
            MediaState.MediaSource src = s.sources.get(i);
            if (TextUtils.isEmpty(src.pkg)) continue;
            final int index = i;
            root.addView(row(c, src.icon, TextUtils.isEmpty(src.name) ? "音乐" : src.name,
                    demo ? "演示音源" : "打开应用", false, () -> {
                        DataHub.get().media().setSource(index);
                        dismiss(holder);
                    }));
            shown++;
        }
        if (shown == 0) {
            TextView hint = new TextView(c);
            hint.setText("未发现可启动的音乐应用");
            Design.body(hint, 16f, Theme.inkTertiary());
            hint.setPadding(Ui.px(6), Ui.px(18), Ui.px(6), Ui.px(18));
            root.addView(hint);
        }

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int rows = sessionCount + shown;
        // 逐项核算：不分区 139 + 「打开应用」头 35 + 会话分区（头 35 + 分隔 13）+ 每行 72。
        // 旧公式 156+… 少算 18–48px，5 行时末行会贴到面板圆角上。
        int height = Math.min(600, 174 + rows * 72 + (sessionCount > 0 ? 48 : 0));
        holder[0] = GlassDialog.content(c, scroll, 620, height);
    }

    private static void dismiss(Dialog[] holder) {
        Dialog d = holder[0];
        if (d == null) return;
        try {
            android.view.Window w = d.getWindow();
            if (w == null) { d.dismiss(); return; }
            android.view.View decor = w.getDecorView();
            decor.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                    .setDuration(140).setInterpolator(Design.easeOut())
                    .withEndAction(d::dismiss).start();
        } catch (Throwable t) {
            d.dismiss();
        }
    }

    private static TextView section(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        Design.label(t, 16f, Theme.inkTertiary());
        t.setLetterSpacing(0.12f);
        t.setPadding(Ui.px(6), Ui.px(10), Ui.px(6), Ui.px(6));
        return t;
    }

    private static View row(Context c, android.graphics.Bitmap icon, String name,
                            String detail, boolean current, Runnable click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.px(72));
        row.setPadding(Ui.px(10), Ui.px(8), Ui.px(12), Ui.px(8));
        row.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(16)),
                Ui.px(16), 0x1FFFFFFF));

        AppIconView appIcon = new AppIconView(c);
        appIcon.setBitmap(icon);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40));
        ilp.rightMargin = Ui.px(12);
        row.addView(appIcon, ilp);

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView nameView = new TextView(c);
        nameView.setText(name);
        Design.type(nameView, 18f, Theme.ink(), Design.medium(), 0f);
        nameView.setMaxLines(1);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(nameView);

        TextView detailView = new TextView(c);
        detailView.setText(detail);
        Design.body(detailView, 16f, Theme.inkTertiary());
        detailView.setMaxLines(1);
        detailView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.px(2);
        text.addView(detailView, dlp);

        if (current) {
            IconView check = new IconView(c);
            check.icon(Icons.CHECK).stroke(2.2f).color(Theme.accent()).iconScale(0.5f);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24));
            clp.leftMargin = Ui.px(12);
            row.addView(check, clp);
        }
        row.setOnClickListener(v -> click.run());
        Design.press(row, 0.99f);
        return row;
    }

    private static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.topMargin = Ui.px(8);
        lp.bottomMargin = Ui.px(4);
        lp.leftMargin = Ui.px(6);
        lp.rightMargin = Ui.px(6);
        v.setLayoutParams(lp);
        return v;
    }

    private MediaSourceSheet() {}
}
