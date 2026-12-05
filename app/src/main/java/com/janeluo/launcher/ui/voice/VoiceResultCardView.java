package com.janeluo.launcher.ui.voice;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.VoiceState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 动作结果卡（设计基线 §6.2 / §8）：图标 + 主文案 + 副行 + 撤销。
 *
 * 车控类结果是「可被动作的实体」，而不是一段聊天文字（G4/G15）。
 * 数据来自 {@link VoiceState#resultTitle} 等结构化字段；技能层没有返回时
 * 整块 GONE，回答仍由对话区纯文本承载（§8 向后兼容）。
 */
public final class VoiceResultCardView extends FrameLayout {
    private final GlyphView icon;
    private final TextView title;
    private final TextView sub;
    private final TextView undo;
    private Runnable onUndo;

    public VoiceResultCardView(Context c) {
        super(c);
        setClickable(true);
        setOnClickListener(v -> { /* 吃掉点击 */ });

        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Theme.isDark() ? 0x14FFFFFF : 0x0A000000);
        bg.setCornerRadius(Ui.px(VoiceTokens.RESULT_RADIUS));
        bg.setStroke(Math.max(1, Ui.px(1)), Theme.voiceCardBorder());
        setBackground(bg);
        setPadding(Ui.px(20), Ui.px(20), Ui.px(20), Ui.px(20));

        icon = new GlyphView(c);
        LayoutParams ilp = new LayoutParams(Ui.px(VoiceTokens.RESULT_ICON),
                Ui.px(VoiceTokens.RESULT_ICON), Gravity.START | Gravity.TOP);
        addView(icon, ilp);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        LayoutParams colp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.TOP);
        colp.leftMargin = Ui.px(VoiceTokens.RESULT_ICON + 16);
        colp.rightMargin = Ui.px(140); // 给撤销按钮留位
        addView(column, colp);

        title = new TextView(c);
        Design.type(title, VoiceTokens.T_TITLE, Theme.voiceTextPrimary(), Design.medium(), 0f);
        title.setMaxLines(2);
        title.setLineSpacing(0f, 1.15f);
        column.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        sub = new TextView(c);
        Design.body(sub, VoiceTokens.T_SUB, Theme.voiceTextSecondary());
        sub.setMaxLines(2);
        sub.setLineSpacing(0f, 1.35f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.px(4);
        column.addView(sub, slp);

        undo = new TextView(c);
        Design.type(undo, VoiceTokens.T_LABEL, Theme.accent(), Design.medium(), 0.02f);
        undo.setGravity(Gravity.END | Gravity.BOTTOM);
        undo.setMinHeight(Ui.touch(56, 56));
        undo.setMinWidth(Ui.touch(56, 56));
        undo.setPadding(Ui.px(12), 0, 0, 0);
        undo.setOnClickListener(v -> {
            Design.tick(v);
            if (onUndo != null) onUndo.run();
        });
        LayoutParams ulp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.BOTTOM);
        addView(undo, ulp);

        setVisibility(GONE);
    }

    public void setOnUndo(Runnable r) { onUndo = r; }

    /** @return 是否展示了结果卡。 */
    public boolean render(VoiceState s) {
        String t = s.resultTitle == null ? "" : s.resultTitle.trim();
        if (t.isEmpty()) {
            setVisibility(GONE);
            return false;
        }
        if (!t.equals(title.getText().toString())) title.setText(t);
        String sb = s.resultSub == null ? "" : s.resultSub.trim();
        sub.setText(sb);
        sub.setVisibility(sb.isEmpty() ? GONE : VISIBLE);
        icon.setKind(s.resultIcon);
        boolean hasUndo = s.undoLabel != null && !s.undoLabel.trim().isEmpty();
        undo.setText(hasUndo ? s.undoLabel.trim() : "");
        undo.setVisibility(hasUndo ? VISIBLE : GONE);
        setContentDescription(sb.isEmpty() ? t : t + "，" + sb);
        setVisibility(VISIBLE);
        return true;
    }

    // ---------------- 结果图标（纯 Canvas，无第三方资源） ----------------

    @SuppressLint("ViewConstructor")
    private static final class GlyphView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private String kind = "";

        GlyphView(Context c) {
            super(c);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void setKind(String k) {
            kind = k == null ? "" : k;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            p.setColor(Theme.accent());
            p.setStrokeWidth(Math.max(1.5f, s * 0.06f));

            if ("hvac".equals(kind)) {
                for (int i = 0; i < 3; i++) {
                    float y = cy + (i - 1) * s * 0.24f;
                    c.drawLine(cx - s * 0.30f, y, cx + s * 0.30f, y, p);
                }
            } else if ("window".equals(kind)) {
                r.set(cx - s * 0.30f, cy - s * 0.26f, cx + s * 0.30f, cy + s * 0.26f);
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                c.drawLine(cx - s * 0.30f, cy, cx + s * 0.30f, cy, p);
            } else if ("nav".equals(kind)) {
                c.drawCircle(cx, cy - s * 0.05f, s * 0.20f, p);
                c.drawLine(cx, cy + s * 0.14f, cx, cy + s * 0.34f, p);
            } else if ("music".equals(kind)) {
                c.drawLine(cx + s * 0.08f, cy - s * 0.30f, cx + s * 0.08f, cy + s * 0.14f, p);
                c.drawLine(cx + s * 0.08f, cy - s * 0.30f, cx + s * 0.30f, cy - s * 0.22f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.02f, cy + s * 0.20f, s * 0.12f, p);
                p.setStyle(Paint.Style.STROKE);
            } else if ("car".equals(kind)) {
                r.set(cx - s * 0.32f, cy - s * 0.10f, cx + s * 0.32f, cy + s * 0.18f);
                c.drawRoundRect(r, s * 0.10f, s * 0.10f, p);
                c.drawLine(cx - s * 0.22f, cy - s * 0.10f, cx - s * 0.10f, cy - s * 0.30f, p);
                c.drawLine(cx - s * 0.10f, cy - s * 0.30f, cx + s * 0.18f, cy - s * 0.30f, p);
                c.drawLine(cx + s * 0.18f, cy - s * 0.30f, cx + s * 0.24f, cy - s * 0.10f, p);
            } else {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, s * 0.22f, p);
            }
        }
    }
}
