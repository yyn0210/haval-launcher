package com.janeluo.launcher.ui.voice;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;


/**
 * 卡内矢量图标（Spec §9）：关闭按钮与"AI 生成中"的转圈。
 *
 * 复制/点赞/点踩用文字按钮（16px），在车机上比 24px 图标更易读，
 * 也避免 emoji 在 API 28 上的字体差异。
 */
@SuppressLint("ViewConstructor")
public final class VoiceIconButton extends View {
    public static final int CLOSE = 1;
    public static final int SPINNER = 2;
    public static final int EXPAND = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final int type;
    /** 视觉尺寸（不含扩展热区）；关闭/展开为 52，spinner 为 14。 */
    private final int visualPx;
    private boolean darkSurface;
    private long startMs = SystemClock.elapsedRealtime();

    public VoiceIconButton(Context c, int type, int sizePx) {
        super(c);
        this.type = type;
        this.visualPx = sizePx;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setMinimumWidth(sizePx);
        setMinimumHeight(sizePx);
        if (type == CLOSE) {
            setClickable(true);
            setBackground(null);
        } else if (type == EXPAND) {
            setClickable(true);
            setBackground(null);
        }
    }

    /** 固定深色表面上使用亮色图标，不随主题翻转。 */
    public void setOnDarkSurface(boolean on) {
        if (darkSurface == on) return;
        darkSurface = on;
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // 允许父布局用 56 热区包住 52 视觉：这里服从 EXACTLY，不再锁死成视觉尺寸
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec),
                resolveSize(getSuggestedMinimumHeight(), heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        float visual = Math.min(visualPx, Math.min(w, h));
        float s = visual / 24f;
        c.save();
        c.translate((w - visual) / 2f, (h - visual) / 2f);
        c.scale(s, s);
        if (type == CLOSE) {
            // 半透明圆形底 + 细 X：深色表面固定用亮色
            boolean dark = darkSurface || com.janeluo.launcher.util.Theme.isDark();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? 0x2EFFFFFF : 0x12000000);
            c.drawCircle(12, 12, 11.5f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.6f);
            paint.setColor(dark ? 0xD9FFFFFF : 0x99000000);
            c.drawLine(8.5f, 8.5f, 15.5f, 15.5f, paint);
            c.drawLine(15.5f, 8.5f, 8.5f, 15.5f, paint);
        } else if (type == EXPAND) {
            // 展开：右上/左下两个外扩箭头
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setColor(darkSurface || com.janeluo.launcher.util.Theme.isDark()
                    ? 0xD9FFFFFF : 0x99000000);
            c.drawLine(14f, 10f, 19f, 5f, paint);
            c.drawLine(15f, 5f, 19f, 5f, paint);
            c.drawLine(19f, 5f, 19f, 9f, paint);
            c.drawLine(10f, 14f, 5f, 19f, paint);
            c.drawLine(5f, 15f, 5f, 19f, paint);
            c.drawLine(5f, 19f, 9f, 19f, paint);
        } else {
            float t = (SystemClock.elapsedRealtime() - startMs) / 1000f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(0x40000000);
            arc.set(4, 4, 20, 20);
            c.drawArc(arc, 0, 360, false, paint);
            paint.setColor(0xF0000000);
            c.drawArc(arc, -90 + t * 320, 100, false, paint);
            postInvalidateOnAnimation();
        }
        c.restore();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        invalidate();
    }
}
