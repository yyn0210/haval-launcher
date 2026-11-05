package com.janeluo.launcher.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

/**
 * 小组件卡片基类（WP-11/12 ICard/Card 语义对齐）：
 * - 圆角 24（小卡 20）、卡片底 token、骨架/失败/空态/内容四态
 * - 演示标识（右下角「演示」角标）
 * - 主题 token 热切换（事件 410 → onThemeChanged）
 * 子类实现 acceptIds/onWidgetEvent/onThemeChanged；构造签名 (Context, LauncherDb.Favorite) 冻结。
 */
public abstract class WidgetCard extends FrameLayout implements EventCenter.EventInterface {
    public static final int ST_LOADING = 0, ST_FAILED = 1, ST_EMPTY = 2, ST_CONTENT = 3;

    protected final LauncherDb.Favorite fav;
    protected final FrameLayout content;
    private final TextView stateView;
    private final TextView demoBadge;
    private final FrameLayout loadingSkeleton;
    protected int state = ST_LOADING;
    private float cornerRadius;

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
    private final Runnable armDrag = () -> {
        if (editState && editDrag != null && !dragArmed) {
            dragArmed = true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true); // 拖拽期间禁止翻页抢占
            editDrag.onDragStart(this);
        }
    };

    public void setEditDrag(boolean editing, EditDragCallback cb) {
        editState = editing;
        editDrag = cb;
        if (!editing) {
            dragArmed = false;
            removeCallbacks(armDrag);
        }
    }

    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
        if (!editState || editDrag == null) return false;
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX(); downRawY = ev.getRawY();
                dragArmed = false;
                postDelayed(armDrag, 450);
                return false;
            case android.view.MotionEvent.ACTION_MOVE:
                if (!dragArmed) {
                    if (Math.abs(ev.getRawX() - downRawX) > Ui.px(16) || Math.abs(ev.getRawY() - downRawY) > Ui.px(16)) {
                        removeCallbacks(armDrag);
                    }
                    return false;
                }
                editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                return true; // 截获后续事件（此后进入 onTouchEvent）
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                // 普通点击/取消：撤销长按拖拽计时（否则 450ms 后自发 ghost）
                removeCallbacks(armDrag);
                if (dragArmed) {
                    dragArmed = false;
                    editDrag.onDragCancel();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    /** 拦截后的后续事件在此完成拖拽（onInterceptTouchEvent 只被调用一次） */
    @Override public boolean onTouchEvent(android.view.MotionEvent ev) {
        // 卡片自身可点击 → 保证无子视图消费时也能收到 UP，撤销长按计时（避免自发 ghost）
        if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP
                || ev.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
            removeCallbacks(armDrag);
        }
        if (!dragArmed || editDrag == null) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_MOVE:
                editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_UP:
                dragArmed = false;
                editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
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
        setClickable(true); // 卡片自身消费点击，保证编辑态计时器可被 UP 撤销
        cornerRadius = Ui.px(fav.sizeMode == WidgetSpec.SIZE_SMALL || fav.sizeMode == WidgetSpec.SIZE_WIDE
                ? Theme.R_CARD_S : Theme.R_CARD);
        content = new FrameLayout(c);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        loadingSkeleton = new FrameLayout(c);
        TextView loadingHint = new TextView(c);
        loadingHint.setText("加载中…");
        loadingHint.setTextSize(18 * Ui.scale);
        loadingHint.setTextColor(com.janeluo.launcher.util.Theme.textSecondary());
        loadingHint.setGravity(android.view.Gravity.CENTER);
        loadingSkeleton.addView(loadingHint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadingSkeleton.setBackground(new CardDrawable(com.janeluo.launcher.util.Theme.cardBgGlass(),
                com.janeluo.launcher.util.Theme.cardStroke(), Ui.px(com.janeluo.launcher.util.Theme.R_CARD)));
        loadingSkeleton.setVisibility(GONE);
        addView(loadingSkeleton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        stateView = new TextView(c);
        stateView.setTextSize(Theme.T_SUB * Ui.scale);
        stateView.setTextColor(Theme.textSecondary());
        stateView.setGravity(Gravity.CENTER);
        stateView.setVisibility(GONE);
        addView(stateView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        demoBadge = new TextView(c);
        demoBadge.setText(R.string.demo_badge);
        demoBadge.setTextSize(Theme.T_SUB * Ui.scale);
        demoBadge.setTextColor(Color.parseColor("#2B1B00")); // 深字橙底，对比 ≥4.5:1
        demoBadge.setIncludeFontPadding(false);
        int pv = Ui.px(6);
        demoBadge.setPadding(pv, pv, pv, pv);
        demoBadge.setBackgroundResource(R.drawable.bg_demo_badge);
        LayoutParams bp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        bp.gravity = Gravity.TOP | Gravity.END;
        bp.rightMargin = Ui.px(12); bp.topMargin = Ui.px(10);
        demoBadge.setVisibility(GONE);
        addView(demoBadge, bp);

        applyCardBg();
    }

    private long attachTimeMs = -1; // 未 attach 前也参与 800ms 骨架窗口
    private Runnable deferredRunnable;

    /** 仅切换 loading 视觉（不改变延迟调度） */
    private void applyLoadingVisual() {
        content.setVisibility(GONE);
        loadingSkeleton.setVisibility(VISIBLE);
        stateView.setVisibility(GONE);
        startShimmer();
        invalidate();
    }

    private final Runnable failTimeout = () -> {
        if (state == ST_LOADING) showState(ST_FAILED); // 骨架 800ms、超 3s 转失败
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
        attachTimeMs = System.currentTimeMillis();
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
        out[out.length - 1] = EventConstant.SETTING_CHANGE_STATE; // 演示模式开关 → 角标/数据源刷新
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

    /** 子视图回调点击目标须 ≥72px（含间距），使用 hit(72) */
    protected static int hit() { return Ui.px(72); }

    protected boolean demoActive() { return DataHub.get().demoActive(); }

    public void setDemoBadge(boolean on) {
        demoBadge.setVisibility(on ? VISIBLE : GONE);
    }

    // ---- 四态 ----
    protected void showState(int st) {
        // 骨架最少 800ms（含 attach 前的构造期 render）：empty/failed 先显示 loading 并只保留一个延迟调度
        if ((st == ST_EMPTY || st == ST_FAILED)
                && (attachTimeMs < 0 || System.currentTimeMillis() - attachTimeMs < 800)) {
            final int deferred = st;
            long wait = attachTimeMs < 0 ? 800 : Math.max(0, 800 - (System.currentTimeMillis() - attachTimeMs));
            state = ST_LOADING;
            applyLoadingVisual();
            if (deferredRunnable != null) removeCallbacks(deferredRunnable);
            deferredRunnable = () -> { deferredRunnable = null; if (state == ST_LOADING) showState(deferred); };
            postDelayed(deferredRunnable, wait + 30);
            return;
        }
        state = st;
        content.setVisibility(st == ST_CONTENT || st == ST_FAILED ? VISIBLE : GONE);
        content.setAlpha(st == ST_FAILED ? 0.35f : 1f); // 失败态最近数据灰显
        loadingSkeleton.setVisibility(st == ST_LOADING ? VISIBLE : GONE);
        stateView.setVisibility(st == ST_FAILED || st == ST_EMPTY ? VISIBLE : GONE);
        removeCallbacks(failTimeout);
        if (st == ST_FAILED) {
            stateView.setText("⚠ " + getContext().getString(R.string.state_failed));
            stateView.setTextColor(Theme.warn());
            stateView.setOnClickListener(v -> { showState(ST_LOADING); postDelayed(failTimeout, 3000); onRetry(); });
        } else if (st == ST_EMPTY) {
            stateView.setText(emptyText());
            stateView.setTextColor(Theme.textSecondary());
            stateView.setOnClickListener(null);
        }
        if (st == ST_LOADING) startShimmer(); else stopShimmer();
        invalidate();
    }

    private android.animation.ObjectAnimator shimmer;

    private void startShimmer() {
        stopShimmer();
        shimmer = android.animation.ObjectAnimator.ofFloat(loadingSkeleton, "alpha", 0.25f, 0.75f);
        shimmer.setDuration(800);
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
    protected void onRetry() {}

    /** 内容就绪（自动去演示标识复用） */
    protected void showContent() { showState(ST_CONTENT); }

    private void applyCardBg() {
        cornerRadius = Ui.px(fav.sizeMode == WidgetSpec.SIZE_SMALL || fav.sizeMode == WidgetSpec.SIZE_WIDE
                ? Theme.R_CARD_S : Theme.R_CARD);
        setBackground(new CardDrawable(Theme.cardBg(), Theme.cardStroke(), cornerRadius));
        stateView.setTextColor(Theme.textSecondary());
    }

    /** 圆角描边卡片底 */
    public static final class CardDrawable extends android.graphics.drawable.GradientDrawable {
        public CardDrawable(int bg, int stroke, float r) {
            setColor(bg);
            setCornerRadius(r);
            setStroke(1, stroke);
        }
        @Override public void draw(Canvas canvas) { super.draw(canvas); }
    }
}
