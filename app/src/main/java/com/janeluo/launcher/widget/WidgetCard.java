package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.IconView;
import com.janeluo.launcher.util.Icons;
import com.janeluo.launcher.util.SurfaceDrawable;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 小组件卡片基类（2026-11-06 重构）：
 * - 三级玻璃表面 + 顶部高光 + 发丝描边（{@link SurfaceDrawable}）；
 * - 四态：骨架 / 内容 / 空态 / 失败（失败不再铺满黄字，改为居中玻璃提示 + 重试）；
 * - 入场：错峰上浮淡入；点按：0.985 缩放反馈；
 * - 主题热切换（事件 410）。
 *
 * 子类实现 acceptIds/onWidgetEvent/onThemeChanged；构造签名 (Context, LauncherDb.Favorite) 冻结。
 */
public abstract class WidgetCard extends FrameLayout implements EventCenter.EventInterface {
    public static final int ST_LOADING = 0, ST_FAILED = 1, ST_EMPTY = 2, ST_CONTENT = 3;

    private static int sEntranceIndex = 0;

    /** 布局重建前重置入场序号（HomeActivity.rebuildPages 调用）。 */
    public static void resetEntrance() { sEntranceIndex = 0; }

    /**
     * 跳过入场动效，立即以最终状态显示。
     * 尺寸切换/撤销重建是在已显示的桌面上原位替换卡片，此时再淡入会出现一帧空档；
     * 必须在 {@code addView} 之前调用。
     */
    public void suppressEntrance() {
        entrancePlayed = true;
        animate().cancel();
        setAlpha(1f);
        setTranslationY(0f);
    }

    protected final LauncherDb.Favorite fav;
    protected final FrameLayout content;
    private final LinearLayout stateBox;
    private final IconView stateIcon;
    private final TextView stateTitle, stateAction;
    private final FrameLayout loadingSkeleton;
    private final LinearLayout demoBadge;
    protected int state = ST_LOADING;
    private boolean entrancePlayed;

    /** 编辑态拖拽回调（由 HomeActivity 注入） */
    public interface EditDragCallback {
        void onDragStart(WidgetCard card);
        void onDragMove(float rawX, float rawY);
        void onDragEnd(float rawX, float rawY);
        void onDragCancel();
    }

    private EditDragCallback editDrag;
    private boolean editState;
    private boolean dragArmed;
    private float downRawX, downRawY;

    /** 非编辑态长按：卡片内容（播放键/搜索胶囊）会消费事件，必须在这里兜住。 */
    public interface LongPressListener { void onLongPress(WidgetCard card); }
    private LongPressListener longPressListener;
    private float downX, downY;
    private boolean longPressFired;
    private final Runnable longPressRunnable = () -> {
        if (editState || longPressListener == null) return;
        longPressFired = true;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        longPressListener.onLongPress(this);
        // 给子 View 发 CANCEL，清掉按压态/涟漪；随后的 UP 会被本层吃掉
        try {
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(
                    android.os.SystemClock.uptimeMillis(), android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_CANCEL, downX, downY, 0);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
        } catch (Throwable ignored) {}
    };

    public void setLongPressListener(LongPressListener l) {
        longPressListener = l;
        if (l == null) {
            removeCallbacks(longPressRunnable);
            longPressFired = false;
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!editState && longPressListener != null) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX(); downY = ev.getY();
                    longPressFired = false;
                    removeCallbacks(longPressRunnable);
                    postDelayed(longPressRunnable, 560);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!longPressFired
                            && (Math.abs(ev.getX() - downX) > Ui.px(14)
                            || Math.abs(ev.getY() - downY) > Ui.px(14))) {
                        removeCallbacks(longPressRunnable);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longPressRunnable);
                    if (longPressFired) {
                        longPressFired = false;
                        return true; // 长按已进入编辑，吃掉 UP，避免误触发子 View 点击
                    }
                    break;
                default:
                    break;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    public void setEditDrag(boolean editing, EditDragCallback cb) {
        editState = editing;
        editDrag = cb;
        if (!editing) dragArmed = false;
    }

    /**
     * 编辑态拖拽：手指一移动（>8px）就开始拖，不再要求先按住 450ms。
     * 单击/点按仍交给子 View（尺寸/移除按钮），不消费。
     */
    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!editState || editDrag == null) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX(); downRawY = ev.getRawY();
                dragArmed = false;
                // 编辑态卡片优先：阻止 Workspace 把横向拖动当翻页拦截
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!dragArmed) {
                    if (Math.abs(ev.getRawX() - downRawX) > Ui.px(8)
                            || Math.abs(ev.getRawY() - downRawY) > Ui.px(8)) {
                        dragArmed = true;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        editDrag.onDragStart(this);
                        editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                        return true;
                    }
                    return false;
                }
                editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // 起拖后（intercept 返回 true）事件流已转交 onTouchEvent，不会再到这里；
                // 此处仅复位兜底，不再触发 onDragCancel（原路径不可达且语义误导）
                dragArmed = false;
                return false;
            default:
                return false;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (!dragArmed || editDrag == null) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                return true;
            case MotionEvent.ACTION_UP:
                dragArmed = false;
                editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragArmed = false;
                editDrag.onDragCancel();
                return true;
            default:
                return true;
        }
    }

    protected WidgetCard(Context c, LauncherDb.Favorite fav) {
        super(c);
        this.fav = fav;
        setClickable(true);
        setClipToPadding(false);
        // 子视图（地图/封面）按圆角裁切，避免方角溢出玻璃表面
        setClipToOutline(true);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), surfaceRadius());
            }
        });

        content = new FrameLayout(c);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 骨架：纵向三条渐隐占位条
        loadingSkeleton = new FrameLayout(c);
        LinearLayout sk = new LinearLayout(c);
        sk.setOrientation(LinearLayout.VERTICAL);
        sk.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.px(Design.S6);
        sk.setPadding(pad, pad, pad, pad);
        loadingSkeleton.addView(sk, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        sk.addView(bar(18), new LinearLayout.LayoutParams(0, Ui.px(18), 0.42f));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, Ui.px(14), 0.78f);
        b1.topMargin = Ui.px(Design.S3);
        sk.addView(bar(14), b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, Ui.px(14), 0.56f);
        b2.topMargin = Ui.px(Design.S2);
        sk.addView(bar(14), b2);
        loadingSkeleton.setVisibility(GONE);
        addView(loadingSkeleton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 状态层（空态/失败）
        stateBox = new LinearLayout(c);
        stateBox.setOrientation(LinearLayout.VERTICAL);
        stateBox.setGravity(Gravity.CENTER);
        stateBox.setVisibility(GONE);
        stateIcon = new IconView(c);
        stateIcon.icon(Icons.NAV);
        stateIcon.color(Theme.inkTertiary());
        stateBox.addView(stateIcon, new LinearLayout.LayoutParams(Ui.px(38), Ui.px(38)));
        stateTitle = new TextView(c);
        Design.label(stateTitle, Design.T_BODY, Theme.inkSecondary());
        stateTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.px(Design.S2);
        stateBox.addView(stateTitle, tlp);
        stateAction = new TextView(c);
        Design.label(stateAction, 16f, Theme.inkTertiary());
        stateAction.setGravity(Gravity.CENTER);
        stateAction.setPadding(Ui.px(18), Ui.px(8), Ui.px(18), Ui.px(8));
        stateAction.setBackground(Design.ripple(
                new SurfaceDrawable(Theme.LEVEL_SUBTLE, Ui.px(14)), Ui.px(14), 0x22FFFFFF));
        stateAction.setOnClickListener(v -> {
            if (state == ST_FAILED) {
                showState(ST_LOADING);
                postDelayed(failTimeout, 3000);
                onRetry();
            } else {
                onEmptyAction();
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.px(Design.S3);
        stateAction.setVisibility(GONE);
        stateBox.addView(stateAction, alp);
        // 空态/失败态整卡可点：不再出现「看起来能点、实际没反应」的死卡
        stateBox.setOnClickListener(v -> {
            if (state == ST_EMPTY) onEmptyAction();
            else if (state == ST_FAILED) {
                showState(ST_LOADING);
                postDelayed(failTimeout, 3000);
                onRetry();
            }
        });
        addView(stateBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 演示角标：一个小圆点 + 文字，克制的琥珀色
        demoBadge = new LinearLayout(c);
        demoBadge.setOrientation(LinearLayout.HORIZONTAL);
        demoBadge.setGravity(Gravity.CENTER_VERTICAL);
        demoBadge.setPadding(Ui.px(9), Ui.px(5), Ui.px(9), Ui.px(5));
        demoBadge.setBackground(Design.roundRect(0x33FFC46B, Ui.px(10)));
        View dot = new View(c);
        dot.setBackground(Design.roundRect(Theme.warn(), Ui.px(3)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(6), Ui.px(6));
        dlp.rightMargin = Ui.px(6);
        demoBadge.addView(dot, dlp);
        TextView demoText = new TextView(c);
        demoText.setText(R.string.demo_badge);
        Design.label(demoText, 13f, Theme.warn());
        demoBadge.addView(demoText);
        LayoutParams bp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        bp.gravity = Gravity.TOP | Gravity.END;
        bp.rightMargin = Ui.px(14); bp.topMargin = Ui.px(12);
        demoBadge.setVisibility(GONE);
        addView(demoBadge, bp);

        if (drawsSurface()) addView(new BorderOverlay(c), new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        applyCardBg();
    }

    private View bar(int heightDp) {
        View v = new View(getContext());
        v.setBackground(Design.roundRect(Theme.chipBg(), Ui.px(heightDp / 2f)));
        return v;
    }

    private final Runnable failTimeout = () -> {
        if (state == ST_LOADING) showState(ST_FAILED);
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
        if (!entrancePlayed) {
            entrancePlayed = true;
            int idx = sEntranceIndex++;
            setAlpha(0f);
            setTranslationY(Ui.px(16));
            animate().alpha(1f).translationY(0f)
                    .setStartDelay(Math.min(idx, 12) * 26L)
                    .setDuration(Design.DUR_SLOW)
                    .setInterpolator(Design.easeOut())
                    .start();
        }
        postDelayed(failTimeout, 3000);
    }

    @Override protected void onDetachedFromWindow() {
        EventCenter.unregister(this);
        super.onDetachedFromWindow();
    }

    @Override public final int[] getAcceptIds() {
        int[] base = acceptIds();
        int[] out = new int[(base == null ? 0 : base.length) + 2];
        if (base != null) System.arraycopy(base, 0, out, 0, base.length);
        out[out.length - 2] = EventConstant.EVENT_THEME_CHANGE;
        out[out.length - 1] = EventConstant.SETTING_CHANGE_STATE;
        return out;
    }

    @Override public final void onReceive(EventCenter.Event event) {
        if (event.id == EventConstant.EVENT_THEME_CHANGE) {
            applyCardBg();
            onThemeChanged();
            return;
        }
        if (event.id == EventConstant.SETTING_CHANGE_STATE) {
            setDemoBadge(demoActive());
        }
        onWidgetEvent(event.id, event.data);
    }

    protected abstract int[] acceptIds();
    protected abstract void onWidgetEvent(int id, Object data);
    public abstract void onThemeChanged();

    /** 表面层级：默认 CARD；地图等可覆盖为 HERO。 */
    protected int surfaceLevel() { return Theme.LEVEL_CARD; }

    /** 是否绘制卡片底板；状态轨等「无框」组件返回 false。 */
    protected boolean drawsSurface() { return true; }

    /** 点按是否做整卡缩放；顶部仪表带等常驻 chrome 可关闭。 */
    protected boolean pressFeedback() { return true; }

    protected float surfaceRadius() {
        return Ui.px(fav.sizeMode == WidgetSpec.SIZE_SMALL || fav.sizeMode == WidgetSpec.SIZE_WIDE
                ? Design.R_SMALL : Design.R_CARD);
    }

    /** 子视图回调点击目标须 ≥72px（含间距），使用 hit(72) */
    protected static int hit() { return Ui.px(72); }

    protected boolean demoActive() { return DataHub.get().demoActive(); }

    /** 演示标识只在状态轨上显示一次，避免每张卡都贴角标、遮挡读数。 */
    public void setDemoBadge(boolean on) {
        demoBadge.setVisibility(on && fav.widgetType == WidgetSpec.TYPE_STATUS ? VISIBLE : GONE);
    }

    // ---- 四态 ----
    protected void showState(int st) {
        state = st;
        boolean contentVisible = st == ST_CONTENT || st == ST_FAILED;
        content.setVisibility(contentVisible ? VISIBLE : GONE);
        content.setAlpha(st == ST_FAILED ? 0.28f : 1f);
        loadingSkeleton.setVisibility(st == ST_LOADING ? VISIBLE : GONE);
        stateBox.setVisibility(st == ST_FAILED || st == ST_EMPTY ? VISIBLE : GONE);

        if (st == ST_FAILED) {
            stateIcon.icon(Icons.WIFI).color(Theme.warn());
            stateTitle.setText("暂时无法获取数据");
            stateTitle.setTextColor(Theme.inkSecondary());
            stateAction.setText("点击重试");
            stateAction.setVisibility(VISIBLE);
        } else if (st == ST_EMPTY) {
            stateIcon.icon(emptyIcon()).color(Theme.inkTertiary());
            stateTitle.setText(emptyText());
            stateTitle.setTextColor(Theme.inkSecondary());
            String action = emptyActionText();
            stateAction.setText(action == null ? "" : action);
            stateAction.setVisibility(action == null ? GONE : VISIBLE);
        }
        if (st == ST_LOADING) startShimmer(); else stopShimmer();
        invalidate();
    }

    protected String emptyIcon() { return Icons.NAV; }

    private android.animation.ObjectAnimator shimmer;

    private void startShimmer() {
        stopShimmer();
        shimmer = android.animation.ObjectAnimator.ofFloat(loadingSkeleton, "alpha", 0.35f, 0.85f);
        shimmer.setDuration(950);
        shimmer.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        shimmer.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        shimmer.start();
    }

    private void stopShimmer() {
        if (shimmer != null) {
            shimmer.cancel();
            shimmer = null;
            loadingSkeleton.setAlpha(1f);
        }
    }

    protected String emptyText() { return getContext().getString(R.string.state_empty); }

    /** 空态操作按钮文案；null 表示不显示。 */
    protected String emptyActionText() { return null; }

    protected void onEmptyAction() {}

    protected void onRetry() {}

    /** 内容就绪 */
    protected void showContent() { showState(ST_CONTENT); }

    private void applyCardBg() {
        if (!drawsSurface()) {
            setBackground(null);
        } else {
            setBackground(new SurfaceDrawable(surfaceLevel(), surfaceRadius(), Theme.accent()));
        }
        stateTitle.setTextColor(Theme.inkSecondary());
        stateIcon.color(Theme.inkTertiary());
        stateAction.setTextColor(Theme.inkTertiary());
    }

    /** 覆盖在所有内容之上的发丝边 + 顶部高光（地图/封面满铺时仍保留玻璃轮廓）。 */
    private final class BorderOverlay extends View {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        BorderOverlay(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
        }

        @Override protected void onDraw(Canvas canvas) {
            float ins = Math.max(0.5f, Ui.px(0.5f));
            rect.set(ins, ins, getWidth() - ins, getHeight() - ins);
            float rad = Math.max(0f, surfaceRadius() - ins);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            stroke.setColor(Theme.surfaceBorder());
            canvas.drawRoundRect(rect, rad, rad, stroke);
            hi.setStrokeWidth(Math.max(1f, Ui.px(1f)));
            hi.setShader(new LinearGradient(rect.left, 0, rect.right, 0,
                    new int[]{Design.alpha(Theme.surfaceHighlight(), 20),
                            Design.alpha(Theme.surfaceHighlight(), 210),
                            Design.alpha(Theme.surfaceHighlight(), 40)},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawLine(rect.left + rad * 0.5f, rect.top + hi.getStrokeWidth() / 2f,
                    rect.right - rad * 0.5f, rect.top + hi.getStrokeWidth() / 2f, hi);
        }
    }

    /** 兼容旧代码的圆角描边底（快捷方式卡/拖拽虚影等）。 */
    public static final class CardDrawable extends android.graphics.drawable.GradientDrawable {
        public CardDrawable(int bg, int stroke, float r) {
            setColor(bg);
            setCornerRadius(r);
            setStroke(1, stroke);
        }
        @Override public void draw(Canvas canvas) { super.draw(canvas); }
    }
}
