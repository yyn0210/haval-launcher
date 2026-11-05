package com.janeluo.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/** 页指示器（点按直达；同步 Workspace 当前页） */
public class PageIndicator extends View {
    private int count = 1, current;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PageClickListener clickListener;

    public interface PageClickListener { void onDotClicked(int page); }

    public PageIndicator(Context c) {
        super(c);
        dot.setColor(Theme.textSecondary());
        active.setColor(Theme.accent());
    }

    public void setPages(int n, int cur, PageClickListener l) {
        count = Math.max(1, n);
        current = cur;
        clickListener = l;
        requestLayout(); invalidate();
    }

    public void setCurrent(int cur) {
        current = cur;
        invalidate();
    }

    /** 深浅色 token 热切换时刷新点色 */
    public void refreshColors() {
        dot.setColor(Theme.textSecondary());
        active.setColor(Theme.accent());
        invalidate();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        // 热区 ≥72 高：宽度按点距 28 计算，高度取 72，点绘制垂直居中
        int w = count * Ui.px(28) + Ui.px(24);
        setMeasuredDimension(w, Ui.px(72));
    }

    @Override protected void onDraw(Canvas canvas) {
        float y = getHeight() / 2f;
        float r = Ui.px(5);
        for (int i = 0; i < count; i++) {
            float cx = Ui.px(12) + i * Ui.px(28) + r;
            canvas.drawCircle(cx, y, r, i == current ? active : dot);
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
