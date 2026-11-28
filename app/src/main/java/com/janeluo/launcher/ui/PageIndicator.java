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
    private final Paint pageText = new Paint(Paint.ANTI_ALIAS_FLAG);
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

    /** 每页一个 48dp 热区（设计 48 与 density 48dp 取大）。 */
    private float slotW() {
        return Math.max(Ui.px(48), Ui.dp(48));
    }

    /**
     * >2 页时收成 64×48 的「1/N」chip，避免页码把 Dock 挤到右侧车控。
     * 3 个圆点已经是 160 宽度，右岛（主副驾/风量/循环/风向/自动/空调）在 1920 上
     * 只剩约 700 起点，3 页点阵会压进车控区；2 页点阵仍可保留。
     */
    private boolean compact() { return count > 2; }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = compact() ? Ui.px(64) : Math.round(count * slotW() + Ui.px(16));
        setMeasuredDimension(w, Ui.px(64));
        setMinimumHeight(Ui.dp(48));
    }

    @Override protected void onDraw(Canvas canvas) {
        float y = getHeight() / 2f;
        float r = Ui.px(3.5f);
        if (count <= 1) {
            canvas.drawCircle(Ui.px(8) + r, y, Ui.px(3f), dot);
            return;
        }
        if (compact()) {
            float w = Ui.px(56), h = Ui.px(32);
            float cx = getWidth() / 2f;
            pill.set(cx - w / 2, y - h / 2, cx + w / 2, y + h / 2);
            canvas.drawRoundRect(pill, h / 2, h / 2, dot);
            pageText.setColor(Theme.ink());
            pageText.setTextSize(Ui.px(16f));
            pageText.setTextAlign(Paint.Align.CENTER);
            pageText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            float ty = y - (pageText.descent() + pageText.ascent()) / 2f;
            canvas.drawText((current + 1) + "/" + count, cx, ty, pageText);
            return;
        }
        float slot = slotW();
        for (int i = 0; i < count; i++) {
            float cx = Ui.px(8) + i * slot + slot / 2f;
            if (i == current) {
                // 激活态 24×7 胶囊，视觉仍克制，热区是整个 48dp 槽位
                pill.set(cx - Ui.px(12), y - r, cx + Ui.px(12), y + r);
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
                    int page;
                    if (compact()) {
                        page = (current + 1) % count;
                    } else {
                        float slot = Math.max(1f, slotW());
                        page = (int) ((e.getX() - Ui.px(8)) / slot);
                        page = Math.max(0, Math.min(count - 1, page));
                    }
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
