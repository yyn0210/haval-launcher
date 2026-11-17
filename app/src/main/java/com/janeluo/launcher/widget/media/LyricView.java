package com.janeluo.launcher.widget.media;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Ui;

/**
 * 歌词井（2026-11-17）。
 *
 * 旧实现是文本列里的一行 TextView：
 * - 宽卡里它缩在标题/歌手下面，下方留出一大片空白（「歌词在最上面，下面很空」）；
 * - 2×2 满铺卡里文本块是底部对齐的，歌词行出现/消失会改高度，整组文字跟着跳；
 * - 换行是硬切，配着每秒一次的进度刷新，看起来「一跳一跳」。
 *
 * 这里改成一块固定高度的自绘区域：
 * - 上行留给「上一句」，下行是「当前句」（宽卡最多 2 行）；行位固定，内容变化不再改布局；
 * - 换句只做 260ms 的淡入 + 6px 上滑，上一句同时淡入到上行，形成连续上滚；
 * - 没有歌词时在同一块区域显示专辑/「暂无歌词」，位置与有歌词时一致，不会来回挪。
 *
 * 只在 {@link #setLine} 收到新内容时动画；同一句重复设置（进度事件每秒触发）不会重播。
 */
public final class LyricView extends View {

    private final TextPaint curPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final TextPaint prevPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);

    private String current = "";
    private String previous = "";
    private int currentColor = 0xFF7B8798;
    private boolean isLyric;

    private boolean twoLine;
    private boolean withPrev;
    private float curSizeDp = 16f;
    /** 单行高度 / 上一句行高（设计 px → 实际 px，随字号缓存） */
    private int lineH, prevRowH;

    private Layout curLayout, prevLayout;
    private int layoutW = -1;
    private int builtCurLines;
    private boolean curMedium;
    private boolean builtCenter;

    private float reveal = 1f;
    private ValueAnimator anim;

    public LyricView(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        curPaint.setTypeface(Design.regular());
        prevPaint.setTypeface(Design.regular());
    }

    /**
     * @param sizeDp  当前句字号（设计 px）
     * @param twoLine 当前句是否占两行（宽卡 true，2×2 满铺 false）
     * @param withPrev 是否保留「上一句」行（宽卡 true）
     */
    public void setStyle(float sizeDp, boolean twoLine, boolean withPrev) {
        boolean changed = sizeDp != curSizeDp || twoLine != this.twoLine || withPrev != this.withPrev;
        curSizeDp = sizeDp;
        this.twoLine = twoLine;
        this.withPrev = withPrev;
        curPaint.setTextSize(sizeDp * Ui.scale);
        prevPaint.setTextSize(sizeDp * 0.78f * Ui.scale);
        lineH = Math.max(1, Math.round(sizeDp * 1.34f * Ui.scale));
        prevRowH = Math.round(sizeDp * 0.78f * 1.42f * Ui.scale);
        if (changed) {
            invalidateLayouts();
            invalidate();
        }
    }

    /**
     * 设置歌词行。
     *
     * @param text   文案；空串表示没有内容
     * @param color  当前句颜色
     * @param lyric  是否为真实歌词行（false = 专辑名/暂无歌词/错误提示，不进入「上一句」历史）
     */
    public void setLine(String text, int color, boolean lyric) {
        String t = text == null ? "" : text.trim();
        boolean sameText = t.equals(current) && lyric == isLyric;
        if (sameText && color == currentColor) return;

        if (sameText) {
            // 只有主题/强调色变了：直接换色，不重播滚动，避免主题切换时歌词自己动一下
            currentColor = color;
            invalidate();
            return;
        }

        if (lyric && !t.isEmpty()) {
            // 真实歌词：旧句进入上行，新句从下方滚入
            if (isLyric && !current.isEmpty() && !current.equals(t)) {
                previous = current;
            } else if (!isLyric) {
                previous = "";
            }
        } else {
            // 专辑/提示：不建立历史，避免把「暂无歌词」当成上一句
            previous = "";
        }

        current = t;
        currentColor = color;
        isLyric = lyric && !t.isEmpty();
        // 真实歌词用 medium（主流播放器的「正在唱」行更实），占位/专辑保持 regular
        if (isLyric != curMedium) {
            curMedium = isLyric;
            curPaint.setTypeface(isLyric ? Design.medium() : Design.regular());
        }
        invalidateLayouts();
        startReveal();
        invalidate();
    }

    public void refreshTheme() {
        invalidateLayouts();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    private void invalidateLayouts() {
        curLayout = null;
        prevLayout = null;
        layoutW = -1;
        builtCurLines = 0;
        builtCenter = false;
    }

    private void startReveal() {
        if (anim != null) anim.cancel();
        if (getWindowToken() == null || !isShown()) {
            // 还没上屏（构建期）：直接以最终状态出现，避免首帧从半透明开始
            reveal = 1f;
            return;
        }
        reveal = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(260L);
        anim.setInterpolator(Design.easeOut());
        anim.addUpdateListener(a -> {
            reveal = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private void ensureLayouts(int w, int curLines, boolean center) {
        if (w != layoutW) {
            layoutW = w;
            curLayout = null;
            prevLayout = null;
        }
        if (curLayout == null || builtCurLines != curLines || builtCenter != center) {
            curLayout = current.isEmpty() ? null : build(current, curPaint, w, curLines, center);
            builtCurLines = curLines;
            builtCenter = center;
        }
        if (prevLayout == null && withPrev && !previous.isEmpty()) {
            prevLayout = build(previous, prevPaint, w, 1, false);
        }
    }

    private static Layout build(String text, TextPaint p, int width, int maxLines, boolean center) {
        int w = Math.max(1, width);
        return StaticLayout.Builder.obtain(text, 0, text.length(), p, w)
                .setAlignment(center ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, 1f)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(Math.max(1, maxLines))
                .build();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        // 可用高度决定当前句最多放几行：5×2 这类横向很宽、纵向被控制区压得较矮的卡
        // 自动收敛到 1 行，避免两行歌词压到进度条上；4×2/3×2 仍然保留 2 行。
        // 「暂无歌词」/缓冲/错误等占位只占一行并贴底，不再在下方留出第二行的空位。
        boolean lyricMode = isLyric;
        int gap = (withPrev && lyricMode) ? Ui.px(2) : 0;
        int prevRow = (withPrev && lyricMode) ? prevRowH : 0;
        int maxCur = lyricMode
                ? Math.min(twoLine ? 2 : 1,
                        Math.max(1, (h - prevRow - gap) / Math.max(1, lineH)))
                : 1;
        // 宽卡的「暂无歌词/缓冲/错误」是歌词面板的空态：整块居中，像主流播放器的
        // Lyrics not available；真实歌词才贴底滚动。
        boolean centered = withPrev && !lyricMode && !current.isEmpty();
        ensureLayouts(w, maxCur, centered);
        if (curLayout == null && prevLayout == null) return;

        if (centered) {
            float p = clamp01(reveal);
            curPaint.setColor(Design.alpha(currentColor, 96 + (int) (159 * p)));
            canvas.save();
            canvas.translate(0, Math.max(0f, (h - curLayout.getHeight()) / 2f)
                    + (1f - p) * Ui.px(6));
            curLayout.draw(canvas);
            canvas.restore();
            return;
        }

        int slotH = lineH * maxCur;
        int blockH = prevRow + gap + slotH;
        // 极小高度兜底：先把上一句行让出来，保证当前句永远落在控件内。
        if (blockH > h && prevRow > 0) {
            prevRow = Math.max(0, h - gap - slotH);
            blockH = prevRow + gap + slotH;
        }
        // 贴着进度条向上排：留白放在「歌手」与「歌词」之间，而不是歌词下方，
        // 这样当前句始终是一条紧邻进度的「正在唱」行。
        float top = Math.max(0f, h - blockH);

        // 上一句：固定行位，淡入到低对比度，形成「上滚」的落点；
        // 起始就给 62% 透明度，换句瞬间画面里始终有一句在，不会闪空。
        if (withPrev && prevLayout != null && prevRow > 0) {
            float p = clamp01(reveal);
            int alpha = (int) (118 * (0.62f + 0.38f * p));
            prevPaint.setColor(Design.alpha(currentColor, alpha));
            canvas.save();
            canvas.translate(0, top + Math.max(0f, (prevRow - prevLayout.getHeight()) / 2f));
            prevLayout.draw(canvas);
            canvas.restore();
        }

        // 当前句：从下方 6px 处淡入并上滑到固定槽位（槽内居中，单行时上下都不空）
        if (curLayout != null) {
            float p = clamp01(reveal);
            int alpha = 96 + (int) (159 * p);
            curPaint.setColor(Design.alpha(currentColor, alpha));
            float slotTop = top + prevRow + gap;
            float y = slotTop + Math.max(0f, (slotH - curLayout.getHeight()) / 2f)
                    + (1f - p) * Ui.px(6);
            canvas.save();
            canvas.translate(0, y);
            curLayout.draw(canvas);
            canvas.restore();
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }
}
