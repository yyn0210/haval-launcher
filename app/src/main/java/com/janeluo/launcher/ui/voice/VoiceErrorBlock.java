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
 * 分类错误块（设计基线 §7.5）。
 *
 * 四类错误各有独立文案与恢复路径，不能都叫「没听清」：
 *   未识别 / 无网络 / 无权限 / 服务异常
 * 错误块不关闭卡片，保留上下文；主恢复动作 ≥48dp。
 */
public final class VoiceErrorBlock extends FrameLayout {
    private final GlyphView icon;
    private final TextView message;
    private final LinearLayout actions;
    private final TextView primary;
    private final TextView secondary;

    private Runnable onRetry;
    private Runnable onSecondary;

    public VoiceErrorBlock(Context c) {
        super(c);
        setClickable(true);
        setPadding(Ui.px(20), Ui.px(16), Ui.px(20), Ui.px(16));

        icon = new GlyphView(c);
        LayoutParams ilp = new LayoutParams(Ui.px(VoiceTokens.ERROR_ICON),
                Ui.px(VoiceTokens.ERROR_ICON), Gravity.START | Gravity.TOP);
        addView(icon, ilp);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        LayoutParams colp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.TOP);
        colp.leftMargin = Ui.px(VoiceTokens.ERROR_ICON + 16);
        addView(column, colp);

        message = new TextView(c);
        Design.body(message, VoiceTokens.T_SUB, Theme.voiceTextPrimary());
        message.setMaxLines(2);
        message.setLineSpacing(0f, 1.3f);
        column.addView(message, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(12);
        column.addView(actions, alp);

        primary = action(c);
        secondary = action(c);
        actions.addView(primary);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.touch(56, 56));
        slp.leftMargin = Ui.px(12);
        actions.addView(secondary, slp);

        primary.setOnClickListener(v -> {
            Design.tick(v);
            if (onRetry != null) onRetry.run();
        });
        secondary.setOnClickListener(v -> {
            Design.tick(v);
            if (onSecondary != null) onSecondary.run();
        });

        setVisibility(GONE);
    }

    private TextView action(Context c) {
        TextView tv = new TextView(c);
        Design.type(tv, VoiceTokens.T_LABEL, Theme.accent(), Design.medium(), 0.02f);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(Ui.touch(56, 56));
        tv.setPadding(Ui.px(20), 0, Ui.px(20), 0);
        tv.setClickable(true);
        return tv;
    }

    public void setOnRetry(Runnable r) { onRetry = r; }

    public void setOnSecondary(Runnable r) { onSecondary = r; }

    /** 把错误类型映射到文案与动作；hint 作为兜底原文。 */
    public void setKind(int kind, String hint) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        int accent = kind == VoiceState.ERR_NET ? Theme.voiceWarn() : Theme.voiceError();
        bg.setColor(Design.alpha(accent, 0x1F));
        bg.setCornerRadius(Ui.px(VoiceTokens.ERROR_RADIUS));
        bg.setStroke(Math.max(1, Ui.px(1)), Design.alpha(accent, 0x66));
        setBackground(bg);
        icon.setKind(kind);

        String text;
        String primaryLabel;
        String secondaryLabel = "";
        switch (kind) {
            case VoiceState.ERR_ASR:
                text = "没听清，再说一次？";
                primaryLabel = "再说一次";
                break;
            case VoiceState.ERR_NET:
                text = "当前没有网络，请用原车语音";
                primaryLabel = "重试";
                secondaryLabel = "试试本地指令";
                break;
            case VoiceState.ERR_PERM:
                text = "需要麦克风权限";
                primaryLabel = "去授权";
                break;
            case VoiceState.ERR_CONFIG:
                text = "语音服务未配置";
                primaryLabel = "去设置";
                break;
            case VoiceState.ERR_SERVICE:
                text = "语音服务暂时不可用";
                primaryLabel = "重试";
                break;
            default:
                text = hint == null || hint.trim().isEmpty() ? "刚才没处理成功" : hint.trim();
                primaryLabel = "重试";
                break;
        }
        message.setText(text);
        primary.setText(primaryLabel);
        primary.setVisibility(VISIBLE);
        secondary.setText(secondaryLabel);
        secondary.setVisibility(secondaryLabel.isEmpty() ? GONE : VISIBLE);
        setVisibility(VISIBLE);
    }

    public void hide() { setVisibility(GONE); }

    /** 权限/配置类错误的统一恢复路径：应用详情设置页。 */
    public static void openAppSettings(android.content.Context c) {
        if (c == null) return;
        try {
            android.content.Intent i = new android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + c.getPackageName()));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            com.janeluo.launcher.voice.VoiceProbe.log("会话", "打开应用权限设置");
        } catch (Throwable t) {
            com.janeluo.launcher.voice.VoiceProbe.log("会话", "打开设置失败: " + t);
        }
    }

    // ---------------- 四类图标（分类由 VoiceState.errorKind 显式给出） ----------------

    @SuppressLint("ViewConstructor")
    private static final class GlyphView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int kind = VoiceState.ERR_SERVICE;

        GlyphView(Context c) {
            super(c);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        void setKind(int k) { kind = k; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            p.setColor(kind == VoiceState.ERR_NET ? Theme.voiceWarn() : Theme.voiceError());
            p.setStrokeWidth(Math.max(1.5f, s * 0.07f));

            switch (kind) {
                case VoiceState.ERR_ASR: // 麦克风 + 斜线
                    r.set(cx - s * 0.12f, cy - s * 0.30f, cx + s * 0.12f, cy + s * 0.10f);
                    c.drawRoundRect(r, s * 0.12f, s * 0.12f, p);
                    c.drawArc(cx - s * 0.22f, cy - s * 0.10f, cx + s * 0.22f, cy + s * 0.26f,
                            0, 180, false, p);
                    c.drawLine(cx, cy + s * 0.26f, cx, cy + s * 0.36f, p);
                    c.drawLine(cx - s * 0.30f, cy - s * 0.34f, cx + s * 0.30f, cy + s * 0.34f, p);
                    break;
                case VoiceState.ERR_NET: // 云 + 斜线
                    c.drawArc(cx - s * 0.30f, cy - s * 0.12f, cx + s * 0.14f, cy + s * 0.20f,
                            190, 200, false, p);
                    c.drawArc(cx - s * 0.12f, cy - s * 0.26f, cx + s * 0.30f, cy + s * 0.14f,
                            200, 150, false, p);
                    c.drawLine(cx - s * 0.32f, cy + s * 0.34f, cx + s * 0.32f, cy - s * 0.34f, p);
                    break;
                case VoiceState.ERR_PERM: // 锁
                    r.set(cx - s * 0.22f, cy - s * 0.02f, cx + s * 0.22f, cy + s * 0.30f);
                    c.drawRoundRect(r, s * 0.06f, s * 0.06f, p);
                    c.drawArc(cx - s * 0.14f, cy - s * 0.28f, cx + s * 0.14f, cy + s * 0.02f,
                            180, 180, false, p);
                    break;
                default: // 感叹号
                    c.drawCircle(cx, cy, s * 0.32f, p);
                    c.drawLine(cx, cy - s * 0.16f, cx, cy + s * 0.06f, p);
                    c.drawPoint(cx, cy + s * 0.18f, p);
                    break;
            }
        }
    }
}
