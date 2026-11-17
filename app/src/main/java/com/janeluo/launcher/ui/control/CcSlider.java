package com.janeluo.launcher.ui.control;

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
 * 控制中心滑杆（v6.1）：56 高触摸区、8px 轨道、18px 白芯+冰蓝描边拖点。
 * 只负责交互与绘制；写入系统亮度/音量由宿主完成。
 */
public class CcSlider extends View {
    public interface Listener {
        void onProgress(int pct, boolean fromUser);
    }

    private int progress = 50;
    private int lastHapticPct = -1;
    private boolean dragging;
    private boolean enabledState = true;
    private Listener listener;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public CcSlider(Context c) {
        super(c);
        setMinimumHeight(Ui.touch(56, 48));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.px(2));
    }

    public void setListener(Listener l) { listener = l; }

    public int progress() { return progress; }

    public boolean isDragging() { return dragging; }

    public void setEnabledState(boolean on) {
        enabledState = on;
        setAlpha(on ? 1f : 0.38f);
    }

    public void setProgress(int pct) {
        int p = Math.max(0, Math.min(100, pct));
        if (p == progress) return;
        progress = p;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float cy = getHeight() / 2f;
        float h = Ui.px(8);
        float radius = h / 2f;
        float tx = Math.max(h, w * progress / 100f);

        track.setColor(Theme.chipBgStrong());
        rect.set(0, cy - h / 2f, w, cy + h / 2f);
        canvas.drawRoundRect(rect, radius, radius, track);

        fill.setColor(Theme.accent());
        rect.set(0, cy - h / 2f, tx, cy + h / 2f);
        canvas.drawRoundRect(rect, radius, radius, fill);

        float r = Ui.px(9);
        thumb.setColor(0xFFFFFFFF);
        canvas.drawCircle(tx, cy, r, thumb);
        ring.setColor(Theme.accent());
        canvas.drawCircle(tx, cy, r, ring);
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
                update(e.getX(), true);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                update(e.getX(), true);
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void update(float x, boolean fromUser) {
        int p = Math.max(0, Math.min(100,
                Math.round(x * 100f / Math.max(1, getWidth()))));
        if (p == progress) return;
        progress = p;
        if (fromUser && p / 5 != lastHapticPct / 5) {
            lastHapticPct = p;
            Design.tick(this);
        }
        invalidate();
        setContentDescription("进度 " + progress + "%");
        if (listener != null) listener.onProgress(progress, fromUser);
    }
}
