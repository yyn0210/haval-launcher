# -*- coding: utf-8 -*-
"""修复批次 6（第 3 轮反馈）：A3 当前页持久化+拖拽时禁父级拦截；A4 抖动/取消回弹；
A8 对比度（次要文字 token）/热区（head 72、⤡76、编辑按钮 72、pill minWidth）/骨架可观察 800ms；P6 点外部关闭。"""
import io

B = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'

def patch(rel, subs):
    p = B + rel
    t = io.open(p, encoding='utf-8').read()
    o = t
    for a, b in subs:
        if a not in t:
            print('MISS:', rel, '|', a[:60].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != o:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', rel)

# ---------- A8：次要文字对比度 ≥4.5:1 ----------
patch('util/Theme.java', [(
    '''    private static final int L_TEXT_SECOND    = Color.argb(160, 60, 70, 90);''',
    '''    private static final int L_TEXT_SECOND    = Color.argb(225, 38, 46, 64);'''
), (
    '''    private static final int D_TEXT_SECOND    = Color.argb(170, 168, 182, 205);''',
    '''    private static final int D_TEXT_SECOND    = Color.argb(235, 200, 210, 228);'''
)])

# ---------- A3：当前页持久化（设置 KV） ----------
patch('ui/HomeActivity.java', [(
    '''            @Override public void onPageSettled(int page) {
                if (pageIndicator != null) pageIndicator.setPages(workspace.pageCount(), page, p -> workspace.snapToPage(p));
            }''',
    '''            @Override public void onPageSettled(int page) {
                if (pageIndicator != null) pageIndicator.setPages(workspace.pageCount(), page, p -> workspace.snapToPage(p));
                LauncherDb.get(HomeActivity.this).putSetting("current_page", String.valueOf(page));
            }'''
), (
    '''        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
    }

    private View makeShortcutCard''',
    '''        // 恢复上次所在页（进程重启/开机后保持）
        int savedPage = 0;
        try { savedPage = Integer.parseInt(db.getSetting("current_page", "0")); } catch (Throwable ignored) {}
        workspace.snapToPage(Math.min(savedPage, workspace.pageCount() - 1));
        if (pageIndicator != null) {
            pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));
        }
    }

    private View makeShortcutCard'''
)])

# ---------- A3：拖拽期间禁止 Workspace 抢占横向手势 ----------
patch('widget/WidgetCard.java', [(
    '''    private final Runnable armDrag = () -> {
        if (editState && editDrag != null && !dragArmed) {
            dragArmed = true;
            editDrag.onDragStart(this);
        }
    };''',
    '''    private final Runnable armDrag = () -> {
        if (editState && editDrag != null && !dragArmed) {
            dragArmed = true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true); // 拖拽期间禁止翻页抢占
            editDrag.onDragStart(this);
        }
    };'''
)])

# ---------- A4：抖动动画（ObjectAnimator 真实往复） ----------
patch('ui/Workspace.java', [(
    '''                    if (on) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(150).start();
                        // 卡片抖动（±1.5px 往复 6 次）
                        v.animate().translationX(0).setDuration(360)
                                .setInterpolator(new android.view.animation.CycleInterpolator(1.5f)).start();
                    } else {''',
    '''                    if (on) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(150).start();
                        // 卡片抖动（±1.5px 往复）
                        android.animation.ObjectAnimator jitter = android.animation.ObjectAnimator.ofFloat(v, "translationX",
                                -Ui.px(1.5f), Ui.px(1.5f));
                        jitter.setDuration(90);
                        jitter.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                        jitter.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                        v.setTag(R.id.tag_widget_type + 100000, jitter);
                        jitter.start();
                    } else {
                        Object j = v.getTag(R.id.tag_widget_type + 100000);
                        if (j instanceof android.animation.Animator) {
                            ((android.animation.Animator) j).cancel();
                            v.setTag(R.id.tag_widget_type + 100000, null);
                            v.setTranslationX(0);
                        }'''
)])

# ---------- A4：取消拖拽回弹（不落位、恢复 alpha） ----------
patch('widget/WidgetCard.java', [(
    '''    public interface EditDragCallback {
        void onDragStart(WidgetCard card);
        void onDragMove(float rawX, float rawY);
        void onDragEnd(float rawX, float rawY);
    }''',
    '''    public interface EditDragCallback {
        void onDragStart(WidgetCard card);
        void onDragMove(float rawX, float rawY);
        void onDragEnd(float rawX, float rawY);
        void onDragCancel();
    }'''
), (
    '''            case android.view.MotionEvent.ACTION_UP:
                dragArmed = false;
                editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                dragArmed = false;
                editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                return true;
            default:
                return true;''',
    '''            case android.view.MotionEvent.ACTION_UP:
                dragArmed = false;
                editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                dragArmed = false;
                editDrag.onDragCancel();
                return true;
            default:
                return true;'''
), (
    '''            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                // 普通点击/取消：撤销长按拖拽计时（否则 450ms 后自发 ghost）
                removeCallbacks(armDrag);
                if (dragArmed) {
                    dragArmed = false;
                    editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                    return true;
                }
                return false;''',
    '''            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                // 普通点击/取消：撤销长按拖拽计时（否则 450ms 后自发 ghost）
                removeCallbacks(armDrag);
                if (dragArmed) {
                    dragArmed = false;
                    editDrag.onDragCancel();
                    return true;
                }
                return false;'''
)])
patch('ui/HomeActivity.java', [(
    '''                @Override public void onDragEnd(float rawX, float rawY) {
                    if (dragGhost == null) return;
                    if (rawY < Ui.px(64)) {
                        removeFavorite(dragFav, dragSource);
                    } else {
                        dropDragged();
                    }
                    endDrag();
                }
            };''',
    '''                @Override public void onDragEnd(float rawX, float rawY) {
                    if (dragGhost == null) return;
                    if (rawY < Ui.px(64)) {
                        removeFavorite(dragFav, dragSource);
                    } else {
                        dropDragged();
                    }
                    endDrag();
                }
                @Override public void onDragCancel() {
                    if (dragSource != null) {
                        dragSource.animate().alpha(1f).setDuration(120).start();
                        // 取消拖拽：位置不落位，恢复原格
                        Object tag = dragSource.getTag(R.id.tag_favorite);
                        if (tag instanceof LauncherDb.Favorite) {
                            CellLayout.CellLayoutParams lp = CellLayout.paramsOf(dragSource);
                            LauncherDb.Favorite f2 = (LauncherDb.Favorite) tag;
                            lp.cellX = f2.cellX; lp.cellY = f2.cellY;
                            workspace.currentPage().requestLayout();
                        }
                    }
                    endDrag();
                }
            };'''
)])

# ---------- A8：骨架最少展示 800ms（可观察） ----------
patch('widget/WidgetCard.java', [(
    '''    private final Runnable failTimeout = () -> {
        if (state == ST_LOADING) showState(ST_FAILED); // 骨架 800ms、超 3s 转失败
    };''',
    '''    private long attachTimeMs;

    private final Runnable failTimeout = () -> {
        if (state == ST_LOADING) showState(ST_FAILED); // 骨架 800ms、超 3s 转失败
    };'''
), (
    '''        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
        postDelayed(failTimeout, 3000);''',
    '''        EventCenter.register(this);
        setDemoBadge(DataHub.get().demoActive());
        attachTimeMs = System.currentTimeMillis();
        postDelayed(failTimeout, 3000);'''
), (
    '''    protected void showState(int st) {
        state = st;''',
    '''    protected void showState(int st) {
        // 骨架最少 800ms：期间的 empty/failed 先显示 loading，避免骨架不可观察
        if ((st == ST_EMPTY || st == ST_FAILED)
                && System.currentTimeMillis() - attachTimeMs < 800) {
            int deferred = st;
            showState(ST_LOADING);
            postDelayed(() -> { if (state == ST_LOADING) showState(deferred); }, 800);
            return;
        }
        state = st;'''
)])

# ---------- A8：热区（head 72 / ⤡ 76 / 编辑按钮 72 / pill minWidth 72） ----------
patch('ui/hvac/HvacPanelView.java', [(
    '''        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(48)));''',
    '''        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(72)));'''
), (
    '''        panel.addView(temps, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(96)));''',
    '''        panel.addView(temps, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(80)));'''
), (
    '''        // 压缩头部高度预算，确保 496 高面板内完整显示（含设置入口）
        head.getLayoutParams().height = Ui.px(40);''',
    '''        // 行高预算：72+80+72+72+72+72+48(padding) = 488 ≤ 496'''
), (
    '''        t.setLayoutParams(lp);
        return t;
    }

    private void openHvacSettings() {''',
    '''        t.setMinWidth(Ui.px(72));
        t.setLayoutParams(lp);
        return t;
    }

    private void openHvacSettings() {'''
)])
patch('ui/HomeActivity.java', [(
    '''                        int s = Ui.px(72);
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);''',
    '''                        int s = Ui.px(76); // 卡片 0.96 缩放下实际热区 ≥72
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);'''
)])
patch('ui/edit/EditOverlay.java', [(
    '''        t.setPadding(pad, Ui.px(16), pad, Ui.px(16));''',
    '''        t.setPadding(pad, Ui.px(16), pad, Ui.px(16));
        t.setMinHeight(Ui.px(72));
        t.setGravity(Gravity.CENTER);'''
)])

# ---------- P6：点外部关闭（全屏透明 scrim） ----------
patch('ui/HomeActivity.java', [(
    '''    public void showSettingsMenu() {
        closeOverlay();
        currentOverlay = new com.janeluo.launcher.ui.SettingsMenu(this);
        addOverlayAbove(currentOverlay);
    }''',
    '''    public void showSettingsMenu() {
        closeOverlay();
        com.janeluo.launcher.ui.SettingsMenu menu = new com.janeluo.launcher.ui.SettingsMenu(this);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x22000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closeOverlay());
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(Ui.px(360), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.BOTTOM);
        mlp.leftMargin = Ui.px(48);
        mlp.bottomMargin = Ui.px(DOCK_H + 12);
        scrim.addView(menu, mlp);
        currentOverlay = scrim;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dockTop(), Gravity.TOP);
        lp.topMargin = Ui.px(GridGeometry.STATUS_SAFE);
        dragLayer.addView(scrim, lp);
    }'''
)])
print('batch6 done')
