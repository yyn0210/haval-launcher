package com.janeluo.launcher.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 座舱玻璃对话框（2026-11-09）：替代平台 AlertDialog 的灰色小行高弹窗。
 *
 * 统一 72px 行高、18px 正文、36px 图标位与 220ms 缩放入场；
 * 菜单/确认/信息/自定义内容四种形态，供应用抽屉、媒体音源、关于、首启、详情页共用。
 */
public final class GlassDialog {
    public interface OnItem { void onItem(int index); }

    public static Dialog menu(Context c, String title, String[] items, int checked, OnItem cb) {
        LinearLayout root = panel(c);
        if (title != null && !title.isEmpty()) {
            TextView t = new TextView(c);
            t.setText(title);
            Design.label(t, 14f, Theme.inkTertiary());
            t.setPadding(Ui.px(22), Ui.px(10), Ui.px(22), Ui.px(10));
            root.addView(t, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout rows = new LinearLayout(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.px(22), 0, Ui.px(18), 0);
            row.setMinimumHeight(Ui.px(72));
            row.setBackground(Design.ripple(Design.roundRect(0x00000000, Ui.px(16)),
                    Ui.px(16), 0x1FFFFFFF));

            TextView label = new TextView(c);
            label.setText(items[i]);
            Design.body(label, 18f, Theme.ink());
            label.setMaxLines(2);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (i == checked) {
                IconView check = new IconView(c);
                check.icon(Icons.CHECK).stroke(2.2f).color(Theme.accent()).iconScale(0.52f);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(24), Ui.px(24));
                clp.leftMargin = Ui.px(12);
                row.addView(check, clp);
            }
            row.setOnClickListener(v -> {
                if (holder[0] != null) dismissAnimated(holder[0]);
                if (cb != null) cb.onItem(idx);
            });
            Design.press(row, 0.99f);
            rows.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (i < items.length - 1) addDivider(rows);
        }
        Dialog d = base(c, root, 560, 0);
        holder[0] = d;
        return d;
    }

    public static Dialog confirm(Context c, String title, String message, String confirmText, Runnable onConfirm) {
        LinearLayout root = panel(c);
        TextView t = new TextView(c);
        t.setText(title);
        Design.type(t, 24f, Theme.ink(), Design.medium(), 0f);
        t.setPadding(Ui.px(26), Ui.px(24), Ui.px(26), Ui.px(8));
        root.addView(t);

        TextView m = new TextView(c);
        m.setText(message);
        Design.body(m, 16f, Theme.inkSecondary());
        m.setLineSpacing(Ui.px(4), 1f);
        m.setPadding(Ui.px(26), Ui.px(4), Ui.px(26), Ui.px(20));
        root.addView(m);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.px(20), Ui.px(6), Ui.px(20), Ui.px(18));
        root.addView(row);

        final Dialog[] holder = new Dialog[1];
        TextView cancel = button(c, "取消", false, () -> {
            if (holder[0] != null) dismissAnimated(holder[0]);
        });
        row.addView(cancel, new LinearLayout.LayoutParams(0, Ui.px(56), 1f));
        TextView ok = button(c, confirmText == null ? "确定" : confirmText, true, () -> {
            if (holder[0] != null) dismissAnimated(holder[0]);
            if (onConfirm != null) onConfirm.run();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, Ui.px(56), 1f);
        okLp.leftMargin = Ui.px(12);
        row.addView(ok, okLp);

        Dialog d = base(c, root, 640, 0);
        holder[0] = d;
        return d;
    }

    public static Dialog info(Context c, String title, String message) {
        LinearLayout root = panel(c);
        TextView t = new TextView(c);
        t.setText(title);
        Design.type(t, 24f, Theme.ink(), Design.medium(), 0f);
        t.setPadding(Ui.px(26), Ui.px(24), Ui.px(26), Ui.px(10));
        root.addView(t);

        TextView m = new TextView(c);
        m.setText(message);
        Design.body(m, 16f, Theme.inkSecondary());
        m.setLineSpacing(Ui.px(4), 1f);
        m.setPadding(Ui.px(26), Ui.px(4), Ui.px(26), Ui.px(22));
        root.addView(m);

        final Dialog[] holder = new Dialog[1];
        TextView ok = button(c, "知道了", true, () -> {
            if (holder[0] != null) dismissAnimated(holder[0]);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(56));
        lp.leftMargin = Ui.px(20);
        lp.rightMargin = Ui.px(20);
        lp.bottomMargin = Ui.px(18);
        root.addView(ok, lp);

        Dialog d = base(c, root, 620, 0);
        holder[0] = d;
        return d;
    }

    /** 自定义内容（胎压/越野/天气详情）：自动补右上角关闭键与玻璃面板。 */
    public static Dialog content(Context c, View content, int widthDp, int heightDp) {
        FrameLayout root = new FrameLayout(c);
        root.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(28)));

        FrameLayout box = new FrameLayout(c);
        root.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout close = new FrameLayout(c);
        close.setBackground(Design.ripple(Design.roundRect(0x1AFFFFFF, Ui.px(22)),
                Ui.px(22), 0x22FFFFFF));
        IconView x = new IconView(c);
        x.icon(Icons.CLOSE).stroke(2f).color(Theme.inkSecondary()).iconScale(0.4f);
        close.addView(x, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                Ui.px(52), Ui.px(52), Gravity.TOP | Gravity.END);
        clp.rightMargin = Ui.px(16);
        clp.topMargin = Ui.px(16);
        root.addView(close, clp);

        Dialog d = base(c, root, widthDp, heightDp);
        close.setOnClickListener(v -> dismissAnimated(d));
        Design.press(close, 0.9f);
        return d;
    }

    // ---------------- 内部 ----------------

    private static LinearLayout panel(Context c) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new SurfaceDrawable(Theme.LEVEL_PANEL, Ui.px(28)));
        return root;
    }

    private static TextView button(Context c, String text, boolean primary, Runnable click) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        Design.label(b, 16f, primary ? Theme.accentInk() : Theme.ink());
        b.setBackground(Design.ripple(Design.roundRect(
                primary ? Theme.accent() : Theme.chipBg(), Ui.px(28)), Ui.px(28), 0x33FFFFFF));
        b.setOnClickListener(v -> click.run());
        Design.press(b, 0.96f);
        return b;
    }

    private static void addDivider(LinearLayout parent) {
        View d = new View(parent.getContext());
        d.setBackgroundColor(Theme.surfaceBorder());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(22);
        lp.rightMargin = Ui.px(22);
        parent.addView(d, lp);
    }

    private static Dialog base(Context c, View panel, int widthDp, int heightDp) {
        Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(panel);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.62f;
            w.setAttributes(lp);
            w.setLayout(Ui.px(widthDp),
                    heightDp > 0 ? Ui.px(heightDp) : ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
        if (w != null) {
            View decor = w.getDecorView();
            // 只做轻微缩放；不要再把 decor alpha 设 0——某些窗口过渡下 0→1 动画会卡在 0，
            // 出现「窗口已聚焦、画面全透明、背后被 dim 卡住」的假死。
            decor.setAlpha(1f);
            decor.setScaleX(0.965f);
            decor.setScaleY(0.965f);
            decor.animate().scaleX(1f).scaleY(1f)
                    .setDuration(200).setInterpolator(Design.easeOut()).start();
        }
        return d;
    }

    private static void dismissAnimated(Dialog d) {
        try {
            Window w = d.getWindow();
            if (w == null) { d.dismiss(); return; }
            View decor = w.getDecorView();
            decor.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                    .setDuration(150).setInterpolator(Design.easeOut())
                    .withEndAction(d::dismiss).start();
        } catch (Throwable t) {
            d.dismiss();
        }
    }

    private GlassDialog() {}
}
