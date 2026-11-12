package com.janeluo.launcher.util;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/**
 * 矢量图标视图：颜色/图标/描边可运行时切换，尺寸由布局决定。
 * 统一走 {@link Icons}，不依赖 Unicode 字形，避免不同设备字体渲染差异。
 */
public class IconView extends View {
    private String icon = Icons.APPS;
    private int color = 0xFFFFFFFF;
    private float stroke = 1.7f;
    private float iconScale = 1f;

    public IconView(Context c) {
        super(c);
    }

    public IconView icon(String name) {
        this.icon = name;
        invalidate();
        return this;
    }

    public IconView color(int c) {
        this.color = c;
        invalidate();
        return this;
    }

    public IconView stroke(float s) {
        this.stroke = s;
        invalidate();
        return this;
    }

    /** 图标在视图内的占比（默认 1.0，满尺寸）。 */
    public IconView iconScale(float s) {
        this.iconScale = s;
        invalidate();
        return this;
    }

    public String iconName() { return icon; }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight()) * iconScale;
        Icons.draw(canvas, icon, getWidth() / 2f, getHeight() / 2f, size, color, stroke);
    }
}
