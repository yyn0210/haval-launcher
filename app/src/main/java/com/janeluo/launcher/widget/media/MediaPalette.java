package com.janeluo.launcher.widget.media;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * 专辑封面主色提取（2026-11-10 媒体卡重构）。
 *
 * 与壁纸取色（ColorExtractor，取顶部条带均值）不同：封面需要「有记忆点的颜色」，
 * 因此按色相分桶、用饱和度平方加权，避开黑白灰与暗部，最后把饱和度/明度收敛到
 * 适合做低透明度辉光的区间。全程只在 worker 线程的封面解码阶段调用。
 */
public final class MediaPalette {
    private static final int HUES = 24;
    private static final int SAMPLE = 40;

    /** 返回适合 UI 着色的主色；封面无可用彩色时返回 0。 */
    public static int dominant(Bitmap src) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) return 0;
        int w = src.getWidth(), h = src.getHeight();
        int stepX = Math.max(1, w / SAMPLE);
        int stepY = Math.max(1, h / SAMPLE);
        float[] hsv = new float[3];
        float[] weight = new float[HUES];
        float[] rs = new float[HUES], gs = new float[HUES], bs = new float[HUES];
        float total = 0f;
        float allR = 0, allG = 0, allB = 0, allN = 0;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int c;
                try {
                    c = src.getPixel(x, y);
                } catch (Throwable t) {
                    continue;
                }
                int a = Color.alpha(c);
                if (a < 40) continue;
                int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                allR += r; allG += g; allB += b; allN++;
                Color.RGBToHSV(r, g, b, hsv);
                if (hsv[1] < 0.18f || hsv[2] < 0.12f) continue;
                // 高饱和 + 中等明度最像「封面记忆色」；纯黑/纯白/荧光色权重低
                float midValue = 1f - Math.min(1f, Math.abs(hsv[2] - 0.58f) * 1.7f);
                float wgt = hsv[1] * hsv[1] * (0.35f + 0.65f * midValue);
                int idx = Math.min(HUES - 1, (int) (hsv[0] / 360f * HUES));
                weight[idx] += wgt;
                rs[idx] += r * wgt;
                gs[idx] += g * wgt;
                bs[idx] += b * wgt;
                total += wgt;
            }
        }
        if (allN <= 0) return 0;
        if (total < 0.25f) return gray(allR, allG, allB, allN);

        int best = 0;
        for (int i = 1; i < HUES; i++) if (weight[i] > weight[best]) best = i;
        if (weight[best] <= 0f) return 0;
        int c = Color.rgb(
                clamp((int) (rs[best] / weight[best])),
                clamp((int) (gs[best] / weight[best])),
                clamp((int) (bs[best] / weight[best])));
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.max(0.42f, Math.min(0.86f, hsv[1] * 1.08f));
        hsv[2] = Math.max(0.52f, Math.min(0.88f, hsv[2]));
        return Color.HSVToColor(hsv);
    }

    /** 整张图几乎没有彩色时的兜底：保留平均色但压暗，避免出现荧光灰。 */
    private static int gray(float r, float g, float b, float n) {
        int c = Color.rgb(clamp((int) (r / n)), clamp((int) (g / n)), clamp((int) (b / n)));
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        if (hsv[2] < 0.18f) return 0;
        hsv[1] = Math.min(0.32f, hsv[1]);
        hsv[2] = Math.min(0.62f, Math.max(0.3f, hsv[2]));
        return Color.HSVToColor(hsv);
    }

    /** 无封面时按签名散列出一个稳定的同色相颜色，保证同一首歌每次打开都是同一个色温。 */
    public static int fallback(String key) {
        int hash = key == null ? 0 : key.hashCode();
        float hue = Math.abs((hash * 47) % 360);
        return Color.HSVToColor(new float[]{hue, 0.52f, 0.66f});
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    private MediaPalette() {}
}
