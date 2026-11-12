package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 页指示器（2026-11-06）：小圆点 + 激活态胶囊，紧凑嵌入 Dock 左岛。 */
public class PageIndicator extends View {
    private int count = 1, current;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private PageClickListener clickListener;

    public interface PageClickListener { void onDotClicked(int page); }

    public PageIndicator(Context c) {
        super(c);
        refreshColors();
    }

    public void setPages(int n, int cur, PageClickListener l) {
        count = Math.max(1, n);
        current = cur;
        clickListener = l;
        setVisibility(count > 1 ? VISIBLE : GONE);
        requestLayout();
        invalidate();
    }

    public void setCurrent(int cur) {
        current = cur;
        invalidate();
    }

    public void refreshColors() {
        dot.setColor(Design.alpha(Theme.inkTertiary(), 150));
        active.setColor(Theme.accent());
        invalidate();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(count * Ui.px(22) + Ui.px(16), Ui.px(64));
    }

    @Override protected void onDraw(Canvas canvas) {
        float y = getHeight() / 2f;
        float r = Ui.px(3.5f);
        if (count <= 1) {
            canvas.drawCircle(Ui.px(8) + r, y, Ui.px(3f), dot);
            return;
        }
        for (int i = 0; i < count; i++) {
            float cx = Ui.px(8) + i * Ui.px(22) + r;
            if (i == current) {
                pill.set(cx - r, y - r, cx + Ui.px(15), y + r);
                canvas.drawRoundRect(pill, r, r, active);
            } else {
                canvas.drawCircle(cx, y, r, dot);
            }
        }
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (count > 1) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    return true;
                case android.view.MotionEvent.ACTION_UP: {
                    float frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, getWidth())));
                    int page = Math.max(0, Math.min(count - 1, (int) (frac * count)));
                    if (clickListener != null) clickListener.onDotClicked(page);
                    performClick();
                    return true;
                }
                default:
                    return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
