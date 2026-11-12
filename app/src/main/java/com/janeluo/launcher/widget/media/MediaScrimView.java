package com.janeluo.launcher.widget.media;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * 2×2 满铺媒体 tile 的压暗层：顶部给音源 chip 一点底，底部为标题/进度/控制提供
 * 稳定的深色衬底。固定在封面之上、内容之下，不随主题变化（始终压暗画面）。
 */
public final class MediaScrimView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient top, bottom;

    public MediaScrimView(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        top = new LinearGradient(0, 0, 0, h * 0.24f,
                new int[]{0x66000000, 0x00000000}, null, Shader.TileMode.CLAMP);
        bottom = new LinearGradient(0, h * 0.36f, 0, h,
                new int[]{0x00000000, 0x80000000, 0xD9000000},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (top == null) onSizeChanged((int) w, (int) h, 0, 0);
        paint.setShader(top);
        canvas.drawRect(0, 0, w, h * 0.24f, paint);
        paint.setShader(bottom);
        canvas.drawRect(0, h * 0.36f, w, h, paint);
        paint.setShader(null);
    }
}
