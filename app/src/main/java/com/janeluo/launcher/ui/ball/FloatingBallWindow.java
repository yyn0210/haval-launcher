package com.janeluo.launcher.ui.ball;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.EventCenter;
import com.janeluo.launcher.data.EventConstant;
import com.janeluo.launcher.data.MediaState;
import com.janeluo.launcher.data.NaviState;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.SystemPanel;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 系统级悬浮球控制器（2026-11-25，h6-floating-ball）。
 *
 * 由常驻 {@link com.janeluo.launcher.service.LauncherService} 持有：
 * - 显示条件：总开关开 + 亮屏 + 本桌面不在前台（Spec §2 只排除本应用与任一 HOME 前台）；
 * - 形态：圆球（128 设计像素）与胶囊（720×128）两态，胶囊内容复用 MediaState/NaviState；
 * - 交互：单击回桌面、拖动后吸附左右边缘并持久化。
 *
 * 窗口在外圈投影方向各留 halo 边距（球体投影 1.06r 不能被窗口表面裁切），
 * 球体外沿仍贴屏幕左右边缘（窗口 x 相应外移 halo）。
 *
 * 窗口类型沿用语音浮层的回退链（2038 → TYPE_PHONE → TYPE_SYSTEM_ALERT）。
 */
public final class FloatingBallWindow implements EventCenter.EventInterface {
    private static final int[] TYPES = {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
    };
    private static final long MEDIA_HOLD_MS = 5_000L;
    private static final int TOUCH_MAX_MS = 400;

    private Context app;
    private WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int ballD;             // 视觉球径
    private int halo;              // 球体外围投影留白（窗口内）
    private int rootD;             // 窗口/球视图外框 = ballD + 2*halo
    private int mediaW;            // 媒体胶囊可见宽度（可设置）
    private int naviW;             // 导航胶囊可见宽度（固定 720）
    private int touchSlop;
    private boolean privileged;

    private FrameLayout root;
    private BallView ball;
    private BallCapsuleView capsule;
    private WindowManager.LayoutParams lp;
    private boolean started;
    private boolean windowAttached;
    private boolean visible;
    private boolean screenOn = true;
    private boolean homeForeground = true;
    private int themeMode = Integer.MIN_VALUE;
    private int mode = BallCapsuleView.MODE_IDLE;
    private int edge = 1;          // 0=左 1=右
    private float yRatio = 0.5f;
    private int windowType;

    private long mediaHoldUntil;
    private boolean refreshPending;
    private boolean collapsePending;
    private boolean polling;

    private boolean dragging;
    private boolean dragForcedIdle;
    private float downRawX, downRawY;
    private int downBallX, downBallY;
    private long downTime;
    private String lastTopPkg;
    private Set<String> homeComponents;
    // 实车应用区原点可能不是 (0,0)（如 mAppBounds=(100,0-2020,608)），WMS 会把窗口帧
    // 整体平移；添加窗口后实测「屏幕坐标 - 请求坐标」作为补偿，否则球会被推出屏幕。
    private int originX, originY;
    private int realW, realH;
    // 校准采样状态：同一 lp 下连续多次一致才采纳，避免 WMS 尚未重定位或布局滞后的脏样本
    private int calibBaseX = Integer.MIN_VALUE, calibBaseY = Integer.MIN_VALUE;
    private int pendingDx, pendingDy, pendingCount;
    private String lastInsets;

    private final Runnable refreshRunnable = () -> {
        refreshPending = false;
        renderData();
        updateCapsule();
    };

    private final Runnable collapseRunnable = () -> {
        collapsePending = false;
        updateCapsule();
    };

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            // Spec §2：只在总开关开启且屏幕点亮时轮询；其余时间停止，由设置/亮屏事件重启
            if (!started || !DataHub.get().floatingBallEnabled() || !screenOn) {
                polling = false;
                return;
            }
            if (privileged) {
                Boolean hf = topHomeState();
                if (hf != null) {
                    if (hf != homeForeground) L.i("floatingBall topHome=" + hf);
                    homeForeground = hf;
                }
            }
            // 非 system uid（模拟器/开发包）拿不到全局顶包：以 HomeActivity 生命周期为准，
            // 不额外猜测，避免 UsageStats 延迟把「第三方应用前台」误判成桌面而隐藏球。
            updateCapsule();
            // 显示期间顺带复测应用区原点：WMS 的平移可能晚于添加时的一次性采样
            if (windowAttached && visible) calibrateOnce();
            updateVisibility();
            main.postDelayed(this, 500);
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) screenOn = false;
            else if (Intent.ACTION_SCREEN_ON.equals(action)) screenOn = true;
            else return;
            if (screenOn) startPolling();
            updateVisibility();
        }
    };

    public FloatingBallWindow(Context c) {
        app = c.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        ballD = Ui.px(DataHub.FLOAT_BALL_SIZE_DEFAULT);
        halo = Ui.px(8f);
        rootD = ballD + halo * 2;
        mediaW = Ui.px(DataHub.FLOAT_BALL_MEDIA_WIDTH_DEFAULT);
        naviW = Ui.px(720f);
        touchSlop = ViewConfiguration.get(app).getScaledTouchSlop();
        privileged = android.os.Process.myUid() == 1000;
        loadRealSize();
    }

    /** 悬浮球要贴物理屏幕边缘：应用区（mAppBounds）高度可能小于真实屏高，不能只用 DisplayMetrics。 */
    private void loadRealSize() {
        try {
            android.graphics.Point p = new android.graphics.Point();
            wm.getDefaultDisplay().getRealSize(p);
            realW = p.x;
            realH = p.y;
        } catch (Throwable t) {
            L.w("floatingBall realSize: " + t);
        }
        if (realW <= 0 || realH <= 0) {
            android.util.DisplayMetrics dm = app.getResources().getDisplayMetrics();
            realW = dm.widthPixels;
            realH = dm.heightPixels;
        }
    }

    public void attach() {
        if (started) return;
        started = true;
        reloadSettings();
        screenOn = isScreenOn();
        EventCenter.register(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        try {
            app.registerReceiver(screenReceiver, f);
        } catch (Throwable t) {
            L.e("floatingBall register screen receiver", t);
        }
        if (privileged) {
            Boolean hf = topHomeState();
            if (hf != null) homeForeground = hf;
        }
        startPolling();
        updateVisibility();
        L.i("FloatingBallWindow attached privileged=" + privileged
                + " ball=" + ballD + " capsule=" + mediaW + "/" + naviW
                + " real=" + realW + "x" + realH
                + " metrics=" + app.getResources().getDisplayMetrics().widthPixels
                + "x" + app.getResources().getDisplayMetrics().heightPixels);
    }

    private void startPolling() {
        if (!started || polling) return;
        polling = true;
        main.post(pollRunnable);
    }

    public void detach() {
        started = false;
        visible = false;
        polling = false;
        EventCenter.unregister(this);
        main.removeCallbacksAndMessages(null);
        try {
            app.unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {}
        removeWindow();
        dropViews();
    }

    // ---------------- 事件 ----------------

    @Override public int[] getAcceptIds() {
        return new int[]{
                EventConstant.EVENT_HOME_FOREGROUND,
                EventConstant.EVENT_FLOAT_BALL_SETTINGS,
                EventConstant.EVENT_THEME_CHANGE,
                EventConstant.MEDIA_INFO,
                EventConstant.MEDIA_STATE,
                EventConstant.NAVI_CHANGE_STATE,
                EventConstant.NAVI_CHANGE_INFO,
                EventConstant.VEHICLE_CAR_SPEED,
                EventConstant.VEHICLE_CAR_STATE,
                EventConstant.EVENT_OFFROAD_STATE
        };
    }

    @Override public void onReceive(EventCenter.Event e) {
        if (e.id == EventConstant.EVENT_HOME_FOREGROUND) {
            homeForeground = Boolean.TRUE.equals(e.data);
            if (!homeForeground) startPolling();
            updateVisibility();
            return;
        }
        if (e.id == EventConstant.EVENT_FLOAT_BALL_SETTINGS) {
            reloadSettings();
            if (!DataHub.get().floatingBallEnabled()) {
                hideWindow();
            } else {
                startPolling();
                renderData();
                updateVisibility();
            }
            return;
        }
        if (e.id == EventConstant.EVENT_THEME_CHANGE) {
            rebuildForTheme();
            return;
        }
        scheduleRefresh();
    }

    private void reloadSettings() {
        edge = DataHub.get().floatingBallEdge();
        yRatio = DataHub.get().floatingBallY();
        int newBallD = Ui.px(DataHub.get().floatingBallSize());
        int newMediaW = Ui.px(DataHub.get().floatingBallMediaWidth());
        boolean geometryChanged = newBallD != ballD || newMediaW != mediaW;
        ballD = newBallD;
        mediaW = newMediaW;
        naviW = Ui.px(720f);
        rootD = ballD + halo * 2;
        if (geometryChanged) rebuildGeometry();
    }

    /**
     * 球径/媒体胶囊宽度变化后按新尺寸重建视图与窗口。
     * 设置页在桌面内打开时悬浮球本来就隐藏，通常只丢弃旧视图；若窗口可见则原地重建，
     * 并保持吸附边缘与纵向比例（位置公式统一使用新的 ballD/capsule 宽度）。
     */
    private void rebuildGeometry() {
        if (windowAttached) removeWindow();
        dropViews();
        if (visible) {
            updateCapsule();
            showWindow();
        }
    }

    private void scheduleRefresh() {
        // Spec §4：悬浮球不可见期间不刷新 UI，只保留数据；重新显示时 renderData() 取快照
        if (!started || !windowAttached || refreshPending) return;
        refreshPending = true;
        main.postDelayed(refreshRunnable, 250);
    }

    // ---------------- 显示判定 ----------------

    private void updateVisibility() {
        boolean show = started
                && DataHub.get().floatingBallEnabled()
                && screenOn
                && !homeForeground;
        if (show != visible) {
            L.i("floatingBall visibility=" + show + " home=" + homeForeground
                    + " enabled=" + DataHub.get().floatingBallEnabled() + " screen=" + screenOn);
        }
        if (!show) {
            hideWindow();
            return;
        }
        updateCapsule();
        showWindow();
    }

    /**
     * 顶层应用是本桌面或任一 HOME 桌面时返回 true；无法获取（非 system uid）返回 null。
     *
     * 注意不能按包名匹配 queryIntentActivities(HOME)：系统 Settings 声明了
     * FallbackHome/CryptKeeper 两个 HOME 过滤项，但普通设置页 .Settings 不是 HOME，
     * 按包名会把设置页误判成桌面。这里比较「顶层 Activity 组件」是否在 HOME 组件集合内。
     */
    private Boolean topHomeState() {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) return null;
            ComponentName top = tasks.get(0).topActivity;
            if (top == null) return null;
            String pkg = top.getPackageName();
            if (!pkg.equals(lastTopPkg)) {
                lastTopPkg = pkg;
                L.i("floatingBall topPkg=" + top.flattenToShortString());
            }
            if (app.getPackageName().equals(pkg)) return true;
            return homeComponents().contains(top.flattenToString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** HOME 过滤项对应的具体 Activity 组件（包名 + 类名），避免误伤同包的普通页面。 */
    private Set<String> homeComponents() {
        if (homeComponents != null) return homeComponents;
        Set<String> out = new HashSet<>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = app.getPackageManager().queryIntentActivities(home, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri != null && ri.activityInfo != null) {
                        out.add(new ComponentName(ri.activityInfo.packageName,
                                ri.activityInfo.name).flattenToString());
                    }
                }
            }
        } catch (Throwable ignored) {}
        homeComponents = out;
        return out;
    }

    private boolean isScreenOn() {
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    // ---------------- 胶囊状态 ----------------

    private void updateCapsule() {
        int want = computeMode();
        if (want != mode) applyMode(want);
        else if (windowAttached) renderData();
    }

    private int computeMode() {
        if (dragForcedIdle) return BallCapsuleView.MODE_IDLE;
        // 导航态唯一判据（PRODUCT-23）：导航中且引导数据未失鲜。失鲜只降级可见性，
        // 数据仍在 NaviState 里，下一包 TBT 到达即恢复，不重新规划路线。
        NaviState navi = DataHub.get().navi;
        if (navi != null && navi.showGuidance()) return BallCapsuleView.MODE_NAVI;
        MediaState media = DataHub.get().media;
        if (media == null || !media.hasData) return BallCapsuleView.MODE_IDLE;
        long now = SystemClock.uptimeMillis();
        if (media.playing) {
            mediaHoldUntil = now + MEDIA_HOLD_MS;
            return BallCapsuleView.MODE_MEDIA;
        }
        if (now < mediaHoldUntil) {
            scheduleCollapse(mediaHoldUntil - now + 40);
            return BallCapsuleView.MODE_MEDIA;
        }
        return BallCapsuleView.MODE_IDLE;
    }

    private void scheduleCollapse(long delayMs) {
        if (collapsePending) return;
        collapsePending = true;
        main.postDelayed(collapseRunnable, Math.max(50L, delayMs));
    }

    private void applyMode(int want) {
        mode = want;
        if (!windowAttached) {
            renderData();
            return;
        }
        layoutWindow();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(160).start();
    }

    // ---------------- 窗口 ----------------

    private void showWindow() {
        if (visible && windowAttached) return;
        if (wm == null) return;
        ensureViews();
        renderData();
        if (windowAttached) {
            visible = true;
            return;
        }
        for (int type : TYPES) {
            WindowManager.LayoutParams p = buildParams(type);
            try {
                wm.addView(root, p);
                lp = p;
                windowAttached = true;
                visible = true;
                windowType = type;
                configureChildren();
                calibrateOrigin();
                root.setAlpha(0f);
                root.animate().alpha(1f).setDuration(160).start();
                L.i("floatingBall window added type=" + type + " mode=" + mode);
                return;
            } catch (Throwable t) {
                L.w("floatingBall type=" + type + " rejected: " + t);
            }
        }
        visible = false;
        L.w("floatingBall all window types rejected");
    }

    private void hideWindow() {
        visible = false;
        removeWindow();
    }

    private void removeWindow() {
        if (!windowAttached || root == null) {
            windowAttached = false;
            return;
        }
        try {
            root.animate().cancel();
            root.removeCallbacks(calibrateRunnable);
            wm.removeViewImmediate(root);
        } catch (Throwable t) {
            L.w("floatingBall remove: " + t);
        }
        windowAttached = false;
    }

    private void ensureViews() {
        if (root != null && themeMode == Theme.mode()) return;
        dropViews();
        root = new FrameLayout(app);
        root.setClipChildren(false);

        capsule = new BallCapsuleView(app, ballD, capsuleListener);
        root.addView(capsule, new FrameLayout.LayoutParams(capsuleWidth(), ballD));

        ball = new BallView(app, rootD, ballD);
        int styleKey = DataHub.get().floatingBallStyle();
        ball.setStyle(BallStyle.fromKey(styleKey));
        ball.setReading(ball.style().read());
        ball.setOnTouchListener(ballTouch);
        ball.setClickable(true);
        root.addView(ball, new FrameLayout.LayoutParams(rootD, rootD));

        themeMode = Theme.mode();
        configureChildren();
    }

    private void dropViews() {
        if (root != null) {
            root.animate().cancel();
        }
        root = null;
        ball = null;
        capsule = null;
        themeMode = Integer.MIN_VALUE;
    }

    private void rebuildForTheme() {
        if (!visible) {
            dropViews();
            return;
        }
        removeWindow();
        dropViews();
        updateCapsule();
        showWindow();
    }

    private void layoutWindow() {
        if (!windowAttached || root == null) return;
        configureChildren();
        lp.width = windowW();
        lp.height = rootD;
        lp.x = windowX();
        lp.y = windowY();
        try {
            wm.updateViewLayout(root, lp);
        } catch (Throwable t) {
            L.w("floatingBall update layout: " + t);
        }
    }

    /**
     * 添加窗口后校准应用区原点偏移：部分车机 mAppBounds 从 (100,0) 开始（左侧 systemui
     * 侧栏），WMS 会把窗口帧整体平移，导致悬浮球被推出屏幕。
     *
     * 采样陷阱：窗口刚添加时 getLocationOnScreen 可能仍是「请求坐标」，读到偏移 0；
     * 若据此把已有效的 100 重置为 0，而 WMS 之后才应用平移，球会一直停在屏幕外。
     * 规则：同一显示配置下偏移只允许增大（|dx|/|dy|），不回退；并在可见期间每 500ms
     * 轮询时自愈。
     */
    private void calibrateOrigin() {
        if (root == null) return;
        root.removeCallbacks(calibrateRunnable);
        root.post(calibrateRunnable);
        root.postDelayed(calibrateRunnable, 100);
        root.postDelayed(calibrateRunnable, 300);
        root.postDelayed(calibrateRunnable, 600);
        root.postDelayed(calibrateRunnable, 1000);
    }

    private final Runnable calibrateRunnable = new Runnable() {
        @Override public void run() {
            calibrateOnce();
        }
    };

    private void calibrateOnce() {
        if (!windowAttached || root == null || lp == null) return;
        trackInsets();
        // lp 刚变化（添加/拖动/切换形态）：先等布局稳定，本次只重置采样基线
        if (lp.x != calibBaseX || lp.y != calibBaseY) {
            calibBaseX = lp.x;
            calibBaseY = lp.y;
            pendingCount = 0;
            return;
        }
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        int dx = loc[0] - lp.x;
        int dy = loc[1] - lp.y;
        if (dx == pendingDx && dy == pendingDy) {
            pendingCount++;
        } else {
            pendingDx = dx;
            pendingDy = dy;
            pendingCount = 1;
        }
        // 同一请求坐标下连续 3 次一致才采纳：过滤 WMS 重定位晚到与布局滞后样本
        if (pendingCount >= 3 && (dx != originX || dy != originY)) {
            originX = dx;
            originY = dy;
            L.i("floatingBall origin=" + originX + "," + originY + " insets=" + insetsText());
            layoutWindow();
        }
    }

    private String insetsText() {
        try {
            android.view.WindowInsets wi = root == null ? null : root.getRootWindowInsets();
            if (wi == null) return "null";
            return wi.getSystemWindowInsetLeft() + "," + wi.getSystemWindowInsetTop()
                    + "," + wi.getSystemWindowInsetRight() + "," + wi.getSystemWindowInsetBottom();
        } catch (Throwable t) {
            return "err";
        }
    }

    private void trackInsets() {
        String ins = insetsText();
        if (!ins.equals(lastInsets)) {
            lastInsets = ins;
            L.i("floatingBall insets=" + ins);
        }
    }

    private void configureChildren() {
        if (root == null || ball == null || capsule == null) return;
        boolean expanded = mode != BallCapsuleView.MODE_IDLE;
        capsule.setVisibility(expanded ? View.VISIBLE : View.GONE);
        capsule.setBallSide(edge == 0);
        capsule.render(mode, DataHub.get().media, DataHub.get().navi);

        // 球视图外框（球径 + 两侧投影留白）贴窗口锚定边；胶囊在锚定侧让出 halo，
        // 球体外沿与胶囊圆端仍严格贴屏幕边缘。
        boolean left = edge == 0;
        int gravity = (left ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
        FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) ball.getLayoutParams();
        if (blp.gravity != gravity) {
            blp.gravity = gravity;
            ball.setLayoutParams(blp);
        }
        FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) capsule.getLayoutParams();
        int cl = left ? halo : 0, cr = left ? 0 : halo;
        if (clp.gravity != gravity || clp.leftMargin != cl || clp.rightMargin != cr
                || clp.width != capsuleWidth() || clp.height != ballD) {
            clp.gravity = gravity;
            clp.leftMargin = cl;
            clp.rightMargin = cr;
            clp.width = capsuleWidth();
            clp.height = ballD;
            capsule.setLayoutParams(clp);
        }
        root.requestLayout();
    }

    private WindowManager.LayoutParams buildParams(int type) {
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                windowW(), rootD, type, flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = windowX();
        p.y = windowY();
        p.setTitle("H6FloatingBall");
        return p;
    }

    /** 当前形态的胶囊可见宽度：媒体用设置值，导航固定 720。 */
    private int capsuleWidth() {
        return mode == BallCapsuleView.MODE_NAVI ? naviW : mediaW;
    }

    private int windowW() {
        return (mode == BallCapsuleView.MODE_IDLE ? ballD : capsuleWidth()) + halo * 2;
    }

    private int windowX() {
        // 右边：窗口向屏幕外多伸 halo，球体外沿贴物理右边缘（减去应用区原点偏移）。
        // 左边：应用区左边界即车机左侧 systemui 侧栏（100px）右沿，球不遮挡系统栏；
        // 该值就是应用区坐标 0，无需再减 originX。
        if (edge == 1) {
            return screenW() + halo - windowW() - originX;
        }
        return -halo;
    }

    private int windowY() {
        return ballCenterY() - ballD / 2 - halo - originY;
    }

    private int ballCenterY() {
        int min = statusBarH() + ballD / 2;
        int max = screenH() - ballD / 2 - Ui.px(8f);
        if (max < min) max = min;
        int center = Math.round(yRatio * screenH());
        return Math.max(min, Math.min(max, center));
    }

    private int statusBarH() {
        try {
            return Math.max(SystemPanel.statusBarHeight(app), Ui.px(32f));
        } catch (Throwable t) {
            return Ui.px(40f);
        }
    }

    private int screenW() {
        return realW > 0 ? realW : app.getResources().getDisplayMetrics().widthPixels;
    }

    private int screenH() {
        return realH > 0 ? realH : app.getResources().getDisplayMetrics().heightPixels;
    }

    private void renderData() {
        if (ball != null) {
            ball.applyTheme();
            ball.setStyle(BallStyle.fromKey(DataHub.get().floatingBallStyle()));
            ball.setReading(ball.style().read());
        }
        if (capsule != null) {
            capsule.render(mode, DataHub.get().media, DataHub.get().navi);
            capsule.setBallSide(edge == 0);
        }
    }

    // ---------------- 触摸 ----------------

    private final View.OnTouchListener ballTouch = (v, e) -> {
        if (!windowAttached) return false;
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downRawX = e.getRawX();
                downRawY = e.getRawY();
                downBallX = lp.x;
                downBallY = lp.y;
                downTime = SystemClock.uptimeMillis();
                dragging = false;
                return true;
            case android.view.MotionEvent.ACTION_MOVE: {
                float dx = e.getRawX() - downRawX;
                float dy = e.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                    dragging = true;
                    dragForcedIdle = true;
                    // 胶囊态先收成圆球，窗口缩到球径后再以新的窗口坐标作为拖动锚点，
                    // 避免把胶囊宽度误当成球的位置。
                    updateCapsule();
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    downBallX = lp.x;
                    downBallY = lp.y;
                    dx = 0f;
                    dy = 0f;
                }
                if (dragging) {
                    // 左边界是应用区 0（车机左侧系统栏右沿），右边界贴物理右边缘
                    int nx = clamp((int) (downBallX + dx), -halo,
                            Math.max(-halo, screenW() - originX - ballD - halo));
                    // 拖动过程也留出底部 8 设计像素，松手不会先贴底再跳上来
                    int minY = statusBarH() - halo - originY;
                    int ny = clamp((int) (downBallY + dy), minY,
                            Math.max(minY, screenH() - ballD - Ui.px(8f) - halo - originY));
                    lp.x = nx;
                    lp.y = ny;
                    try {
                        wm.updateViewLayout(root, lp);
                    } catch (Throwable ignored) {}
                }
                return true;
            }
            case android.view.MotionEvent.ACTION_UP: {
                long dur = SystemClock.uptimeMillis() - downTime;
                if (dragging) {
                    dragging = false;
                    // lp 是窗口请求坐标，实际屏幕坐标还要加应用区原点偏移
                    float ballCx = lp.x + originX + halo + ballD / 2f;
                    float ballCy = lp.y + originY + halo + ballD / 2f;
                    int newEdge = ballCx < screenW() / 2f ? 0 : 1;
                    float newY = clamp01(ballCy / Math.max(1, screenH()));
                    edge = newEdge;
                    yRatio = newY;
                    // 一次性写入两项并只发一个事件：分两次写时第一次事件会把
                    // reloadSettings 的旧值回灌，覆盖尚未写入的纵向比例。
                    DataHub.get().setFloatingBallPlacement(newEdge, newY);
                    dragForcedIdle = false;
                    updateCapsule();
                    layoutWindow();
                } else if (dur < TOUCH_MAX_MS) {
                    v.performClick();
                    goHome();
                }
                return true;
            }
            case android.view.MotionEvent.ACTION_CANCEL:
                dragging = false;
                dragForcedIdle = false;
                updateCapsule();
                layoutWindow();
                return true;
            default:
                return false;
        }
    };

    private final BallCapsuleView.Listener capsuleListener = new BallCapsuleView.Listener() {
        @Override public void onTogglePlay() {
            if (DataHub.get().media() != null) DataHub.get().media().toggle();
        }

        @Override public void onNext() {
            if (DataHub.get().media() != null) DataHub.get().media().next();
        }

        @Override public void onOpenNavi() {
            if (DataHub.get().navi() != null) DataHub.get().navi().wakeMap();
        }
    };

    private void goHome() {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(20);
                if (tasks != null) {
                    String pkg = app.getPackageName();
                    for (ActivityManager.RunningTaskInfo t : tasks) {
                        if (t == null || t.baseActivity == null) continue;
                        if (pkg.equals(t.baseActivity.getPackageName())) {
                            am.moveTaskToFront(t.id, 0);
                            L.i("floatingBall click -> moveTaskToFront " + t.id);
                            return;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            L.w("floatingBall moveTaskToFront: " + t);
        }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            i.setPackage(app.getPackageName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
            L.i("floatingBall click -> HOME intent");
        } catch (Throwable t) {
            L.e("floatingBall HOME intent", t);
        }
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
