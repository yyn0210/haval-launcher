package com.janeluo.launcher.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 壁纸自绘层（WP-01 语义）：位于 z0，不依赖系统 WallpaperManager。
 *
 * 2026-11-16 P0：
 * - 内置壁纸按 {@link WallpaperPairs} 解析亮/暗变体，主题切换时 480ms 交叉淡入；
 * - 自定义单图在深色主题下加 18% 黑蒙层，不强制用户准备第二张图；
 * - 不再用壁纸亮度反推主题（否则壁纸随主题切换会形成循环），主题由大灯/时间决定。
 */
public class WallpaperLayer extends View implements EventCenter.EventInterface {
    private Bitmap current, incoming;
    private String currentPath;
    private boolean currentBuiltIn;
    private boolean incomingBuiltIn;
    private float incomingAlpha;
    private float fadeAlpha = 1f;
    private android.animation.ValueAnimator fadeAnim;
    private int fadeGen;
    private float scrollFraction;
    private boolean editDim;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint();

    public WallpaperLayer(Context c) {
        super(c);
        EventCenter.register(this);
        loadActive();
    }

    /** 加载激活壁纸；内置按当前明暗解析成对变体，自定义单图原样加载。 */
    public void loadActive() {
        String raw = LauncherDb.get(getContext()).activeWallpaperPath();
        String path = WallpaperPairs.resolve(raw, Theme.isDark());
        boolean builtIn = WallpaperPairs.isBuiltIn(path);
        if (path != null && path.equals(currentPath) && current != null) {
            // 路径没变（自定义单图/同变体）：只需刷新深色蒙层
            invalidate();
            return;
        }
        Bitmap bmp = decode(path);
        applyWallpaper(bmp, path, builtIn);
    }

    private Bitmap decode(String path) {
        if (path == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            if (path.startsWith("assets://")) {
                return BitmapFactory.decodeStream(getContext().getAssets()
                        .open(path.substring("assets://".length())), null, o);
            }
            return BitmapFactory.decodeFile(path, o);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 最近一次取色主色（状态栏建议色） */
    public static volatile int sMainColor = Color.parseColor("#0a1220");

    private void applyWallpaper(Bitmap bmp, String path, boolean builtIn) {
        currentPath = path;
        currentBuiltIn = builtIn;
        if (bmp != null) {
            sMainColor = ColorExtractor.extract(bmp).mainColor;
        }
        if (current != null) {
            // 真交叉淡入：旧图保持不动，新图 alpha 0→1，480ms 后替换
            incoming = bmp;
            incomingBuiltIn = builtIn;
            incomingAlpha = 0f;
            startFade(() -> {
                current = incoming;
                currentBuiltIn = incomingBuiltIn;
                incoming = null;
                incomingAlpha = 0f;
                fadeAlpha = 1f;
                invalidate();
            });
        } else {
            current = bmp;
            fadeAlpha = 0f;
            startFade(() -> {
                fadeAlpha = 1f;
                incoming = null;
                incomingAlpha = 0f;
                invalidate();
            });
        }
        invalidate();
    }

    private void startFade(Runnable end) {
        if (fadeAnim != null) fadeAnim.cancel();
        final int gen = ++fadeGen;
        fadeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        fadeAnim.setDuration(480);
        fadeAnim.addUpdateListener(a -> {
            if (gen != fadeGen) return;
            float v = (float) a.getAnimatedValue();
            if (incoming != null) incomingAlpha = v;
            else fadeAlpha = v;
            invalidate();
        });
        fadeAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                // 快速连续切换主题时，cancel() 也会回调 End；旧动画不能再改当前图。
                if (gen == fadeGen && end != null) end.run();
            }
        });
        fadeAnim.start();
    }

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
        if (current == null || current.isRecycled()) {
            // 内置渐变兜底（深空蓝）
            LinearGradient lg = new LinearGradient(0, 0, w, h,
                    Color.parseColor(Theme.isDark() ? "#0b1526" : "#dce8f4"),
                    Color.parseColor(Theme.isDark() ? "#1c2f4d" : "#f4f8fc"),
                    Shader.TileMode.CLAMP);
            paint.setAlpha(255);
            paint.setShader(lg);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        } else {
            int edge = current.getPixel(current.getWidth() / 2, current.getHeight() - 2);
            canvas.drawColor((edge & 0x00FFFFFF) | 0xFF000000);
            drawBitmap(canvas, current, fadeAlpha, w, h);
            if (incoming != null && !incoming.isRecycled()) {
                drawBitmap(canvas, incoming, incomingAlpha, w, h);
            }
            // 自定义单图在深色主题下压暗 18%，避免夜间白屏；内置成对壁纸用作者提供的暗色版
            boolean custom = incoming != null ? !incomingBuiltIn : !currentBuiltIn;
            if (Theme.isDark() && custom) {
                dim.setColor(0x2E000000);
                canvas.drawRect(0, 0, w, h, dim);
            }
        }
        paint.setAlpha(255);
        if (editDimAlpha > 0f) {
            dim.setColor(0xFF000000);
            dim.setAlpha((int) (255 * 0.10f * editDimAlpha)); // 编辑态 10% 压暗（可渐变）
            canvas.drawRect(0, 0, w, h, dim);
        }
    }

    private void drawBitmap(Canvas canvas, Bitmap bmp, float alpha, int w, int h) {
        // 视差 0.6：壁纸滚动量 = 工作区滚动量 × 0.6
        float offset = scrollFraction * w * 0.6f;
        paint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        float scale = Math.max(1.2f, (float) w / bmp.getWidth());
        float bw = bmp.getWidth() * scale, bh = bmp.getHeight() * scale;
        float x = (w - bw) / 2f - offset * 0.5f;
        float y = (h - bh) / 2f;
        paint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        canvas.drawBitmap(bmp, x, y, paint);
    }

    @Override public int[] getAcceptIds() {
        return new int[]{EventConstant.EVENT_THEME_CHANGE};
    }

    @Override public void onReceive(EventCenter.Event event) {
        if (event.id == EventConstant.EVENT_THEME_CHANGE) loadActive();
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        if (fadeAnim != null) fadeAnim.cancel();
        super.onDetachedFromWindow();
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
