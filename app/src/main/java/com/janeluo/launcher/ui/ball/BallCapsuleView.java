package com.janeluo.launcher.ui.ball;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 悬浮球媒体/导航横向胶囊（2026-11-25）。
 *
 * 对齐灵控球 CommonState：球在吸附边缘一侧，胶囊向屏内展开；媒体条含播放/暂停、
 * 下一首、曲名与歌手（view_notification_media_left）；导航条含转向图、下一段距离、
 * 路名、剩余里程与预计到达（view_info_navi_left）。条高等于球径，圆角 = 球半径。
 */
public final class BallCapsuleView extends FrameLayout {
    public static final int MODE_IDLE = 0, MODE_MEDIA = 1, MODE_NAVI = 2;

    public interface Listener {
        void onTogglePlay();
        void onNext();
        void onOpenNavi();
    }

    private final int ballD;
    /** 内容缩放系数：球径/128，限制在 0.85–1.4；默认 128 时与既有视觉一致。 */
    private final float k;
    private final Listener listener;
    private final LinearLayout mediaGroup;
    private final LinearLayout naviGroup;
    private final IconView playPause;
    private final IconView nextButton;
    private final LinearLayout mediaText;
    private final TextView mediaTitle;
    private final TextView mediaArtist;
    private final ImageView turnImage;
    private final TurnArrowView turnFallback;
    private final FrameLayout turnWrap;
    private final LinearLayout naviMid;
    private final LinearLayout naviRight;
    private final TextView naviDistance;
    private final TextView naviDistanceUnit;
    private final TextView naviRoad;
    private final TextView naviRemain;
    private final TextView naviEta;

    private int mode = MODE_IDLE;
    private boolean orderApplied;
    private boolean orderBallLeft;

    private static final Listener NO_OP = new Listener() {
        @Override public void onTogglePlay() {}
        @Override public void onNext() {}
        @Override public void onOpenNavi() {}
    };

    /** 供布局工具/预览使用的默认构造（运行时由 FloatingBallWindow 用带 listener 的构造）。 */
    public BallCapsuleView(Context c) {
        this(c, Ui.px(128f), NO_OP);
    }

    public BallCapsuleView(Context c, android.util.AttributeSet attrs) {
        this(c);
    }

    public BallCapsuleView(Context c, android.util.AttributeSet attrs, int defStyleAttr) {
        this(c);
    }

    public BallCapsuleView(Context c, int ballD, Listener listener) {
        super(c);
        this.ballD = ballD;
        this.k = Math.max(0.85f, Math.min(1.4f, ballD / (float) Ui.px(128f)));
        this.listener = listener;
        setBackground(new SurfaceDrawable(Theme.LEVEL_CARD, ballD / 2f));
        setPadding(0, 0, 0, 0);

        // ---------------- 媒体 ----------------
        mediaGroup = new LinearLayout(c);
        mediaGroup.setOrientation(LinearLayout.HORIZONTAL);
        mediaGroup.setGravity(Gravity.CENTER_VERTICAL);
        IconView playPauseIcon = iconButton(Icons.PLAY, v -> listener.onTogglePlay());
        playPause = playPauseIcon;
        nextButton = iconButton(Icons.NEXT, v -> listener.onNext());
        mediaText = new LinearLayout(c);
        mediaText.setOrientation(LinearLayout.VERTICAL);
        mediaText.setGravity(Gravity.CENTER_VERTICAL);
        mediaTitle = label(c, s(26f), Theme.ink(), Design.bold(), 0.02f);
        mediaTitle.setSingleLine(true);
        // Spec §6：超长曲名单行跑马灯（省略号截断不算），加粗 26 设计像素
        mediaTitle.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        mediaTitle.setMarqueeRepeatLimit(-1);
        mediaTitle.setHorizontallyScrolling(true);
        mediaTitle.setSelected(true);
        mediaArtist = label(c, s(20f), Theme.inkSecondary(), Design.regular(), 0f);
        mediaArtist.setSingleLine(true);
        mediaArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mediaText.addView(mediaTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mediaText.addView(mediaArtist, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mediaGroup.addView(playPauseIcon, new LinearLayout.LayoutParams(iconSize(), iconSize()));
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(iconSize(), iconSize());
        nextLp.leftMargin = d(8f);
        mediaGroup.addView(nextButton, nextLp);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = d(20f);
        mediaGroup.addView(mediaText, textLp);
        addView(mediaGroup, match());

        // ---------------- 导航 ----------------
        naviGroup = new LinearLayout(c);
        naviGroup.setOrientation(LinearLayout.HORIZONTAL);
        naviGroup.setGravity(Gravity.CENTER_VERTICAL);
        naviGroup.setClickable(true);
        naviGroup.setOnClickListener(v -> { if (listener != null) listener.onOpenNavi(); });
        turnImage = new ImageView(c);
        turnImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        turnFallback = new TurnArrowView(c);
        turnWrap = new FrameLayout(c);
        turnWrap.addView(turnImage, match());
        turnWrap.addView(turnFallback, match());
        naviGroup.addView(turnWrap, new LinearLayout.LayoutParams(iconSize(), iconSize()));

        naviMid = new LinearLayout(c);
        naviMid.setOrientation(LinearLayout.VERTICAL);
        naviMid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout distRow = new LinearLayout(c);
        distRow.setOrientation(LinearLayout.HORIZONTAL);
        distRow.setGravity(Gravity.BOTTOM);
        naviDistance = label(c, s(40f), Theme.ink(), Design.bold(), -0.01f);
        naviDistanceUnit = label(c, s(20f), Theme.inkSecondary(), Design.medium(), 0f);
        LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unitLp.leftMargin = d(6f);
        unitLp.bottomMargin = d(4f);
        distRow.addView(naviDistance);
        distRow.addView(naviDistanceUnit, unitLp);
        naviRoad = label(c, s(22f), Theme.inkSecondary(), Design.medium(), 0f);
        naviRoad.setSingleLine(true);
        naviRoad.setEllipsize(android.text.TextUtils.TruncateAt.END);
        naviMid.addView(distRow);
        naviMid.addView(naviRoad, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        midLp.leftMargin = d(20f);
        naviGroup.addView(naviMid, midLp);

        naviRight = new LinearLayout(c);
        naviRight.setOrientation(LinearLayout.VERTICAL);
        naviRight.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        naviRemain = label(c, s(20f), Theme.inkSecondary(), Design.regular(), 0f);
        naviEta = label(c, s(20f), Theme.ink(), Design.medium(), 0f);
        naviRight.addView(naviRemain, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        naviRight.addView(naviEta, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        naviGroup.addView(naviRight);

        addView(naviGroup, match());
        mediaGroup.setVisibility(GONE);
        naviGroup.setVisibility(GONE);
    }

    private int iconSize() { return d(56f); }

    /** 设计字号按球径缩放；不乘 Ui.scale（Design.type 会乘）。 */
    private float s(float designPx) { return designPx * k; }

    /** 设计尺寸按球径缩放后的实际像素。 */
    private int d(float designPx) { return Ui.px(designPx * k); }

    private IconView iconButton(String name, View.OnClickListener l) {
        IconView v = new IconView(getContext());
        v.icon(name).color(Theme.ink()).stroke(1.9f).iconScale(0.62f);
        v.setClickable(true);
        v.setBackground(Design.ripple(Design.roundRect(0x00000000, d(28f)),
                d(28f), Design.alpha(Theme.ink(), 30)));
        v.setOnClickListener(v2 -> {
            Design.tick(v2);
            l.onClick(v2);
        });
        return v;
    }

    private TextView label(Context c, float size, int color, android.graphics.Typeface tf,
                           float spacing) {
        TextView tv = new TextView(c);
        Design.type(tv, size, color, tf, spacing);
        return tv;
    }

    private LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /**
     * 球在左侧时，内容让出球径、顺序为「播放/暂停 → 下一首 → 曲名」；
     * 球在右侧时镜像为「曲名 → 下一首 → 播放/暂停」，按钮组紧贴球端（Spec §6 自屏边向内）。
     */
    public void setBallSide(boolean ballLeft) {
        int side = ballD + d(24f);
        int edge = d(24f);
        setPadding(ballLeft ? side : edge, 0, ballLeft ? edge : side, 0);
        applyContentOrder(ballLeft);
    }

    private void applyContentOrder(boolean ballLeft) {
        if (orderApplied && ballLeft == orderBallLeft) return;
        orderApplied = true;
        orderBallLeft = ballLeft;
        int icon = iconSize();
        int gap = d(8f), textGap = d(20f);
        int textGravity = (ballLeft ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
        mediaText.setGravity(textGravity);
        mediaTitle.setGravity(textGravity);
        mediaArtist.setGravity(textGravity);

        mediaGroup.removeAllViews();
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(icon, icon);
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(icon, icon);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (ballLeft) {
            nextLp.leftMargin = gap;
            textLp.leftMargin = textGap;
            mediaGroup.addView(playPause, playLp);
            mediaGroup.addView(nextButton, nextLp);
            mediaGroup.addView(mediaText, textLp);
        } else {
            nextLp.rightMargin = gap;
            textLp.rightMargin = textGap;
            mediaGroup.addView(mediaText, textLp);
            mediaGroup.addView(nextButton, nextLp);
            mediaGroup.addView(playPause, playLp);
        }

        naviGroup.removeAllViews();
        LinearLayout.LayoutParams turnLp = new LinearLayout.LayoutParams(icon, icon);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        naviRight.setGravity((ballLeft ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        if (ballLeft) {
            midLp.leftMargin = textGap;
            naviGroup.addView(turnWrap, turnLp);
            naviGroup.addView(naviMid, midLp);
            naviGroup.addView(naviRight, rightLp);
        } else {
            midLp.rightMargin = textGap;
            naviGroup.addView(naviRight, rightLp);
            naviGroup.addView(naviMid, midLp);
            naviGroup.addView(turnWrap, turnLp);
        }
    }

    public void render(int mode, MediaState media, NaviState navi) {
        this.mode = mode;
        boolean isMedia = mode == MODE_MEDIA;
        boolean isNavi = mode == MODE_NAVI;
        mediaGroup.setVisibility(isMedia ? VISIBLE : GONE);
        naviGroup.setVisibility(isNavi ? VISIBLE : GONE);
        if (isMedia) renderMedia(media);
        if (isNavi) renderNavi(navi);
    }

    private void renderMedia(MediaState m) {
        boolean playing = m != null && m.playing;
        playPause.icon(playing ? Icons.PAUSE : Icons.PLAY);
        playPause.setContentDescription(playing ? "暂停" : "播放");
        String title = m == null ? "" : (m.name == null ? "" : m.name);
        String singer = m == null ? "" : (m.singer == null ? "" : m.singer);
        if (title.isEmpty()) title = "未知曲目";
        mediaTitle.setText(title);
        mediaArtist.setText(singer);
        mediaArtist.setVisibility(singer.isEmpty() ? GONE : VISIBLE);
        setContentDescription("媒体：" + title + " " + singer);
    }

    private void renderNavi(NaviState n) {
        if (n == null) return;
        Bitmap bmp = n.turnBitmap;
        if (bmp != null && !bmp.isRecycled()) {
            turnImage.setImageBitmap(bmp);
            turnImage.setVisibility(VISIBLE);
            turnFallback.setVisibility(GONE);
        } else {
            turnImage.setVisibility(GONE);
            turnFallback.setVisibility(VISIBLE);
            turnFallback.setType(n.turnType);
        }
        String dist = n.residueDistance == null ? "" : n.residueDistance.trim();
        String num = dist, unit = "";
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("^([0-9]+(?:\\.[0-9]+)?)\\s*(.*)$").matcher(dist);
        if (mt.matches()) {
            num = mt.group(1);
            unit = mt.group(2);
        }
        if (num.isEmpty()) {
            naviDistance.setText("—");
            naviDistanceUnit.setText("");
        } else {
            naviDistance.setText(num);
            naviDistanceUnit.setText(unit);
        }
        String road = n.nextRouteName == null ? "" : n.nextRouteName;
        naviRoad.setText(road);
        naviRoad.setVisibility(road.isEmpty() ? GONE : VISIBLE);
        String remain = n.remainDistance == null || n.remainDistance.isEmpty()
                ? "" : "剩余 " + n.remainDistance;
        String eta = n.arriveTime == null || n.arriveTime.isEmpty()
                ? "" : n.arriveTime + " 到达";
        naviRemain.setText(remain);
        naviRemain.setVisibility(remain.isEmpty() ? GONE : VISIBLE);
        naviEta.setText(eta);
        naviEta.setVisibility(eta.isEmpty() ? GONE : VISIBLE);
        setContentDescription("导航：" + road + " " + dist + " " + remain + " " + eta);
    }

    public int mode() { return mode; }

    /**
     * 转向图的矢量降级：直行/左转/右转/掉头/环岛。
     *
     * 掉头（3）与环岛（4）的几何直接取自 {@code NaviWidget.TurnIcon} 的对应分支，
     * 只把其 {@code u = 0.46 * r} 换成等价的 {@code 0.23 * min(w, h)}，
     * 保证悬浮球胶囊与桌面导航卡是同一套图形语义，避免两处各画一套后走形。
     */
    private final class TurnArrowView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int type;

        TurnArrowView(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(d(2f), 3f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Theme.ink());
        }

        void setType(int t) {
            if (t == type) return;
            type = t;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) * 0.30f;
            path.reset();
            switch (type) {
                case 1: // 左转
                    path.moveTo(cx + r * 0.5f, cy + r);
                    path.lineTo(cx + r * 0.5f, cy - r * 0.2f);
                    path.quadTo(cx + r * 0.5f, cy - r * 0.8f, cx - r * 0.1f, cy - r * 0.8f);
                    path.lineTo(cx - r * 0.7f, cy - r * 0.8f);
                    c.drawPath(path, paint);
                    arrow(c, cx - r * 0.7f, cy - r * 0.8f, (float) Math.PI);
                    break;
                case 2: // 右转
                    path.moveTo(cx - r * 0.5f, cy + r);
                    path.lineTo(cx - r * 0.5f, cy - r * 0.2f);
                    path.quadTo(cx - r * 0.5f, cy - r * 0.8f, cx + r * 0.1f, cy - r * 0.8f);
                    path.lineTo(cx + r * 0.7f, cy - r * 0.8f);
                    c.drawPath(path, paint);
                    arrow(c, cx + r * 0.7f, cy - r * 0.8f, 0f);
                    break;
                case 3: { // 掉头（几何与 NaviWidget.TurnIcon 同名分支一致）
                    float u = Math.min(w, h) * 0.23f;
                    path.moveTo(cx - u * 0.7f, cy + u);
                    path.lineTo(cx - u * 0.7f, cy - u * 0.3f);
                    path.cubicTo(cx - u * 0.7f, cy - u * 1.3f, cx + u * 0.7f, cy - u * 1.3f,
                            cx + u * 0.7f, cy - u * 0.3f);
                    path.lineTo(cx + u * 0.7f, cy + u * 0.2f);
                    path.moveTo(cx + u * 0.1f, cy - u * 0.5f);
                    path.lineTo(cx + u * 0.7f, cy + u * 0.2f);
                    path.lineTo(cx + u * 1.3f, cy - u * 0.5f);
                    c.drawPath(path, paint);
                    break;
                }
                case 4: { // 环岛（几何与 NaviWidget.TurnIcon 同名分支一致）
                    float u = Math.min(w, h) * 0.23f;
                    path.addArc(cx - u, cy - u, cx + u, cy + u, 200, 250);
                    path.moveTo(cx + u * 0.1f, cy - u * 1.1f);
                    path.lineTo(cx + u * 1.1f, cy - u);
                    path.lineTo(cx + u * 0.2f, cy - u * 0.35f);
                    c.drawPath(path, paint);
                    break;
                }
                default: // 直行
                    path.moveTo(cx, cy + r);
                    path.lineTo(cx, cy - r * 0.7f);
                    c.drawPath(path, paint);
                    arrow(c, cx, cy - r * 0.7f, -(float) (Math.PI / 2));
                    break;
            }
        }

        private void arrow(Canvas c, float x, float y, float angle) {
            float len = Math.min(getWidth(), getHeight()) * 0.16f;
            float spread = 0.7f;
            c.drawLine(x, y, x - (float) Math.cos(angle - spread) * len,
                    y - (float) Math.sin(angle - spread) * len, paint);
            c.drawLine(x, y, x - (float) Math.cos(angle + spread) * len,
                    y - (float) Math.sin(angle + spread) * len, paint);
        }
    }
}
