package com.janeluo.launcher.ui.probe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.janeluo.launcher.util.QrCode;

/**
 * 纯 Canvas 二维码视图：白底 + 4 模块静区 + 黑色模块。
 * 编码失败（内容过长）时只画白底，由调用方在文案里说明原因。
 */
public class QrCodeView extends View {
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint modulePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bgRect = new RectF();
    private boolean[][] matrix;

    public QrCodeView(Context c) {
        super(c);
        bgPaint.setColor(Color.WHITE);
        modulePaint.setColor(Color.BLACK);
        modulePaint.setStyle(Paint.Style.FILL);
    }

    /** 设置内容；返回是否编码成功。 */
    public boolean setContent(String text) {
        try {
            matrix = QrCode.encode(text);
        } catch (Throwable t) {
            matrix = null;
            invalidate();
            return false;
        }
        invalidate();
        return true;
    }

    public boolean hasContent() { return matrix != null; }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        bgRect.set(0, 0, w, h);
        canvas.drawRoundRect(bgRect, w * 0.03f, h * 0.03f, bgPaint);
        if (matrix == null) return;

        int n = matrix.length;
        int quiet = 4;
        int total = n + quiet * 2;
        int cell = Math.max(1, Math.min(w, h) / total);
        int drawSize = cell * total;
        float ox = (w - drawSize) / 2f + cell * quiet;
        float oy = (h - drawSize) / 2f + cell * quiet;

        for (int y = 0; y < n; y++) {
            boolean[] row = matrix[y];
            for (int x = 0; x < n; x++) {
                if (!row[x]) continue;
                float left = ox + x * cell;
                float top = oy + y * cell;
                // 相邻模块重叠 0.5px，避免取整缝隙影响扫描
                canvas.drawRect(left, top, left + cell + 0.5f, top + cell + 0.5f, modulePaint);
            }
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int def = (int) (getResources().getDisplayMetrics().density * 240);
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        int size = Math.min(resolve(widthSpec, def), resolve(heightSpec, def));
        setMeasuredDimension(size, size);
    }

    private static int resolve(int spec, int def) {
        int mode = MeasureSpec.getMode(spec);
        return mode == MeasureSpec.UNSPECIFIED ? def : MeasureSpec.getSize(spec);
    }
}
