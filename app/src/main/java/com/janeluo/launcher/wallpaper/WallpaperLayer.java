package com.janeluo.launcher.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 壁纸自绘层（WP-01 语义）：位于 z0，不依赖系统 WallpaperManager；
 * 切换 480ms 淡入淡出；编辑态 10% 暗化遮罩；随工作区滚动 0.6 视差。
 * 亮/暗模式经 ColorExtractor 全图亮度判定后热切换 token。
 */
public class WallpaperLayer extends View {
    private Bitmap current, incoming;
    private float incomingAlpha;
    private float scrollFraction;
    private boolean editDim;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint();
    private long animStart;

    public WallpaperLayer(Context c) {
        super(c);
        loadActive();
    }

    /** 加载激活壁纸（active_wallpaper 表）；无则回落内置渐变 */
    public void loadActive() {
        String path = LauncherDb.get(getContext()).activeWallpaperPath();
        Bitmap bmp = null;
        if (path != null) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                bmp = BitmapFactory.decodeFile(path, o);
            } catch (Throwable ignored) {}
        }
        setWallpaper(bmp);
    }

    /** 最近一次取色主色（状态栏建议色） */
    public static volatile int sMainColor = android.graphics.Color.parseColor("#0a1220");

    /** 应用新壁纸（480ms 淡入）+ 取色 */
    public void setWallpaper(Bitmap bmp) {
        current = bmp;
        if (bmp != null) sMainColor = ColorExtractor.extract(bmp).mainColor;
        ColorExtractor.apply(bmp);
        // 480ms 淡入淡出
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(480);
        va.addUpdateListener(a -> { fadeAlpha = (float) a.getAnimatedValue(); invalidate(); });
        va.start();
    }

    private float fadeAlpha = 1f;

    public void onWorkspaceScroll(float fraction) {
        scrollFraction = fraction;
        invalidate();
    }

    /** 编辑态 10% 暗化遮罩强度 0..1（淡入淡出，替代原瞬时切换的进出跳变） */
    private float editDimAlpha = 0f;

    public void setEditDim(boolean on) {
        editDim = on;
        android.animation.ValueAnimator va = android.animation.ValueAnimator
                .ofFloat(editDimAlpha, on ? 1f : 0f);
        va.setDuration(200);
        va.addUpdateListener(a -> {
            editDimAlpha = (float) a.getAnimatedValue();
            invalidate();
        });
        va.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        paint.setAlpha((int) (255 * fadeAlpha));
        if (current == null || current.isRecycled()) {
            // 内置渐变兜底（深空蓝）
            LinearGradient lg = new LinearGradient(0, 0, w, h,
                    Color.parseColor("#0b1526"), Color.parseColor("#1c2f4d"), Shader.TileMode.CLAMP);
            paint.setShader(lg);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        } else {
            // 视差 0.6：壁纸滚动量 = 工作区滚动量 × 0.6
            float offset = scrollFraction * w * 0.6f;
            paint.setAlpha((int) (255 * fadeAlpha));
            float scale = Math.max(1.2f, (float) w / current.getWidth());
            float bw = current.getWidth() * scale, bh = current.getHeight() * scale;
            float x = (w - bw) / 2f - offset * 0.5f;
            float y = (h - bh) / 2f;
            // 全屏铺底（防御性：即使缩放/偏移边界出现缝隙也不露黑底）
            paint.setAlpha(255);
            int edge = current.getPixel(current.getWidth() / 2, current.getHeight() - 2);
            canvas.drawColor((edge & 0x00FFFFFF) | 0xFF000000);
            paint.setAlpha((int) (255 * fadeAlpha));
            canvas.drawBitmap(current, x, y, paint);
        }
        paint.setAlpha(255);
        if (editDimAlpha > 0f) {
            dim.setColor(0xFF000000);
            dim.setAlpha((int) (255 * 0.10f * editDimAlpha)); // 编辑态 10% 压暗（可渐变）
            canvas.drawRect(0, 0, w, h, dim);
        }
    }

    /** 内置壁纸资源名列表（assets/wallpapers/*.jpg），P4 内置 Tab 使用 */
    public static String[] builtinNames(android.content.Context c) {
        try {
            return c.getAssets().list("wallpapers");
        } catch (Throwable t) {
            return new String[0];
        }
    }
}
