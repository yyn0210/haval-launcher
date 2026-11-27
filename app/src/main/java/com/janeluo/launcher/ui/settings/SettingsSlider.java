package com.janeluo.launcher.ui.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 设置页滑块（2026-11-28，悬浮球尺寸设置）。
 *
 * 与控制中心 {@code CcSlider} 同一视觉语言：8px 轨道、冰蓝填充、白芯描边拖点；
 * 这里额外支持最小值、最大值与步进，并按步进取整（如球径 96–176、步进 8）。
 * 轨道两端内缩拖点半径，拖点不会被裁切；宿主负责把当前值显示在行尾。
 */
public class SettingsSlider extends View {
    public interface OnChange {
        void onChange(int value, boolean fromUser);
    }

    private int min = 0;
    private int max = 100;
    private int step = 1;
    private int value = 0;
    private int lastHapticPct = -1;
    private boolean dragging;
    private boolean enabledState = true;
    private OnChange listener;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public SettingsSlider(Context c) {
        super(c);
        setMinimumHeight(Ui.touch(44f, 48f));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.px(2f));
    }

    public void setRange(int minValue, int maxValue, int stepValue) {
        max = Math.max(minValue + 1, maxValue);
        min = minValue;
        step = Math.max(1, stepValue);
        value = snap(value);
        invalidate();
    }

    public void setValue(int v) {
        int next = snap(v);
        if (next == value) return;
        value = next;
        invalidate();
    }

    public int value() { return value; }

    public void setListener(OnChange l) { listener = l; }

    public void setEnabledState(boolean on) {
        enabledState = on;
        setAlpha(on ? 1f : 0.38f);
        if (!on) dragging = false;
    }

    private int snap(int v) {
        int clamped = Math.max(min, Math.min(max, v));
        int steps = Math.round((clamped - min) / (float) step);
        return Math.max(min, Math.min(max, min + steps * step));
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float cy = getHeight() / 2f;
        float h = Ui.px(8f);
        float radius = h / 2f;
        float thumbR = Ui.px(10f);
        float x0 = thumbR, x1 = Math.max(x0, w - thumbR);
        float frac = max > min ? (value - min) / (float) (max - min) : 0f;
        float tx = x0 + frac * (x1 - x0);

        track.setColor(Theme.chipBgStrong());
        rect.set(x0, cy - h / 2f, x1, cy + h / 2f);
        canvas.drawRoundRect(rect, radius, radius, track);

        fill.setColor(Theme.accent());
        rect.set(x0, cy - h / 2f, tx, cy + h / 2f);
        canvas.drawRoundRect(rect, radius, radius, fill);

        thumb.setColor(0xFFFFFFFF);
        canvas.drawCircle(tx, cy, thumbR, thumb);
        ring.setColor(Theme.accent());
        canvas.drawCircle(tx, cy, thumbR, ring);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!enabledState) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                update(e.getX(), true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) update(e.getX(), true);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasDragging = dragging;
                dragging = false;
                update(e.getX(), true);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (e.getActionMasked() == MotionEvent.ACTION_UP && wasDragging) performClick();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    private void update(float x, boolean fromUser) {
        float w = getWidth();
        float thumbR = Ui.px(10f);
        float x0 = thumbR, x1 = Math.max(x0, w - thumbR);
        float frac = x1 > x0 ? (x - x0) / (x1 - x0) : 0f;
        frac = Math.max(0f, Math.min(1f, frac));
        int raw = min + Math.round(frac * (max - min));
        int next = snap(raw);
        if (next == value) return;
        value = next;
        int pct = max > min ? Math.round((value - min) * 100f / (max - min)) : 0;
        if (fromUser && pct / 5 != lastHapticPct / 5) {
            lastHapticPct = pct;
            Design.tick(this);
        }
        invalidate();
        if (listener != null) listener.onChange(value, fromUser);
    }
}
