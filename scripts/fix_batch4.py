# -*- coding: utf-8 -*-
"""修复批次 4（第 2 轮 Verifier 反馈）：
A2 布局重置后 currentPage 复位；A3 冷启动指示器/进度拖动/天气 SMALL/拖卡边缘翻页；
A4 ghost 残留/抖动/碰撞高亮/暗化/新卡手柄；A5 空调设置被裁/key 标注/风量块 72；
A6 预览叠加/主题持久/状态栏主色/U盘监听/亮色文字；A8 骨架可见/失败灰显/热区/每页 8 卡。
"""
import io

B = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'

def patch(rel, subs):
    p = B + rel
    t = io.open(p, encoding='utf-8').read()
    o = t
    for a, b in subs:
        if a not in t:
            print('MISS:', rel, '|', a[:64].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != o:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', rel)

# ================= A2/A3：rebuildPages 复位当前页 + 指示器初始化 =================
patch('ui/HomeActivity.java', [(
    '''    public void rebuildPages() {
        workspace.removeAllViews();
        workspace.pages().clear();''',
    '''    public void rebuildPages() {
        workspace.removeAllViews();
        workspace.pages().clear();
        workspace.snapToPage(0); // 重建后回到第 1 页（避免残留 currentPage 越界导致空白）'''
), (
    '''        pageIndicator = new PageIndicator(this);
        FrameLayout.LayoutParams piLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        piLp.bottomMargin = Ui.px(DOCK_H + 8); // Dock 上缘居中
        dragLayer.addView(pageIndicator, piLp);''',
    '''        pageIndicator = new PageIndicator(this);
        FrameLayout.LayoutParams piLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        piLp.bottomMargin = Ui.px(DOCK_H + 8); // Dock 上缘居中
        dragLayer.addView(pageIndicator, piLp);
        // 冷启动页数/当前页同步（rebuildPages 发生时指示器尚不存在）
        pageIndicator.setPages(workspace.pageCount(), workspace.currentPageIndex(), p -> workspace.snapToPage(p));'''
), (
    '''        LauncherDb.get(this).clearFavorites();
        rebuildPages();
        workspace.persistAll();''',
    '''        LauncherDb.get(this).clearFavorites();
        rebuildPages();
        workspace.snapToPage(0);
        workspace.persistAll();'''
)])

# Workspace.snapToPage：多页时确保从 currentPage 位开始滚（重建后 layout 前无效，靠 post）
patch('ui/Workspace.java', [(
    '''    public void snapToPage(int page) {
        page = Math.max(0, Math.min(pages.size() - 1, page));
        currentPage = page;
        int target = page * getWidth();
        scroller.startScroll(getScrollX(), 0, target - getScrollX(), 0, (int) SNAP_MS);
        postInvalidateOnAnimation();
        notifySettled();
    }''',
    '''    public void snapToPage(int page) {
        if (pages.isEmpty()) return;
        page = Math.max(0, Math.min(pages.size() - 1, page));
        currentPage = page;
        if (getWidth() <= 0) { scrollTo(0, 0); notifySettled(); return; } // 尚未布局
        int target = page * getWidth();
        scroller.startScroll(getScrollX(), 0, (int) (target - getScrollX()), 0, (int) SNAP_MS);
        postInvalidateOnAnimation();
        notifySettled();
    }'''
)])

# ================= A3：进度条拖动不被 Workspace 抢占 =================
patch('widget/MediaWidget.java', [(
    '''        progressTrack.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {''',
    '''        progressTrack.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                // 禁止父级 Workspace 抢占横向滑动（进度拖动优先）
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {'''
)])

# ================= A3：天气 SMALL 显示现象+温度 =================
patch('widget/WeatherWidget.java', [(
    '''    private void render() {
        WeatherState w = DataHub.get().weather;
        if (!w.hasData) { showState(ST_EMPTY); return; }
        showContent();
        city.setText(w.cityName + " " + w.weatherTxt);
        temp.setText(w.currentTmp + "°");
        txt.setText(w.wind);
        range.setText(w.maxTmp + "° / " + w.minTmp + "°");
        air.setText("AQI " + w.air + " " + w.airQuality + (w.warnings.isEmpty() ? "" : "  ⚠" + w.warnings.get(0)));
        setDemoBadge(demoActive());
    }''',
    '''    private void render() {
        WeatherState w = DataHub.get().weather;
        if (!w.hasData) { showState(ST_EMPTY); return; }
        showContent();
        boolean small = fav.sizeMode == WidgetSpec.SIZE_SMALL;
        if (small) {
            // SMALL 精简：现象 + 温度（page-design 精简卡）
            city.setText(w.weatherTxt);
            temp.setText(w.currentTmp + "°");
            txt.setVisibility(GONE);
            range.setVisibility(GONE);
            air.setVisibility(GONE);
        } else {
            city.setText(w.cityName + " " + w.weatherTxt);
            temp.setText(w.currentTmp + "°");
            txt.setVisibility(VISIBLE);
            range.setVisibility(VISIBLE);
            air.setVisibility(VISIBLE);
            txt.setText(w.wind);
            range.setText(w.maxTmp + "° / " + w.minTmp + "°");
            air.setText("AQI " + w.air + " " + w.airQuality + (w.warnings.isEmpty() ? "" : "  ⚠" + w.warnings.get(0)));
        }
        setDemoBadge(demoActive());
    }'''
)])

# ================= A3/A4：拖卡至边缘 300ms 翻页 + 目标格高亮 + 编辑暗化 =================
patch('ui/CellLayout.java', [(
    '''    private final boolean[][] occupied = new boolean[GridGeometry.ROWS][GridGeometry.COLS];''',
    '''    private final boolean[][] occupied = new boolean[GridGeometry.ROWS][GridGeometry.COLS];
    private int hlX = -1, hlY = -1, hlSX, hlSY;
    private final android.graphics.Paint hlPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);'''
), (
    '''    /** 区域是否空闲 */''',
    '''    /** 编辑态目标格高亮 */
    public void setHighlight(int cx, int cy, int sx, int sy) {
        hlX = cx; hlY = cy; hlSX = sx; hlSY = sy;
        invalidate();
    }

    public void clearHighlight() { hlX = -1; invalidate(); }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);
        if (hlX >= 0) {
            hlPaint.setColor(0x553d7bff);
            hlPaint.setStyle(android.graphics.Paint.Style.FILL);
            float left = GridGeometry.cellLeft(getWidth(), hlX);
            float top = GridGeometry.cellTop(hlY);
            android.graphics.RectF r = new android.graphics.RectF(left, top,
                    left + GridGeometry.spanW(hlSX), top + GridGeometry.spanH(hlSY));
            canvas.drawRoundRect(r, Ui.px(20), Ui.px(20), hlPaint);
        }
    }

    /** 区域是否空闲 */'''
)])
patch('ui/CellLayout.java', [(
    '''import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.widget.WidgetSpec;''',
    '''import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Ui;
import com.janeluo.launcher.widget.WidgetSpec;'''
)])

patch('ui/HomeActivity.java', [(
    '''    private void moveGhost(float rawX, float rawY) {
        if (dragGhost == null || dragFav == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        lp.leftMargin = (int) rawX - GridGeometry.spanW(dragFav.spanX) / 2;
        lp.topMargin = (int) rawY - GridGeometry.spanH(dragFav.spanY) / 2;
        dragGhost.setLayoutParams(lp);
    }''',
    '''    private long edgeDwellStart; private int edgeDir;

    private void moveGhost(float rawX, float rawY) {
        if (dragGhost == null || dragFav == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dragGhost.getLayoutParams();
        lp.leftMargin = (int) rawX - GridGeometry.spanW(dragFav.spanX) / 2;
        lp.topMargin = (int) rawY - GridGeometry.spanH(dragFav.spanY) / 2;
        dragGhost.setLayoutParams(lp);
        // 目标格高亮
        int cx = Math.max(0, Math.min(GridGeometry.COLS - dragFav.spanX,
                GridGeometry.toCellX(dragLayer.getWidth(), dragGhost.getX())));
        int cy = Math.max(0, Math.min(GridGeometry.ROWS - dragFav.spanY, GridGeometry.toCellY(dragGhost.getY())));
        workspace.currentPage().setHighlight(cx, cy, dragFav.spanX, dragFav.spanY);
        // 拖卡至边缘 300ms 翻页
        int dir = rawX < Ui.px(80) ? -1 : (rawX > Ui.px(1840) ? 1 : 0);
        if (dir != 0 && dir == edgeDir) {
            if (edgeDwellStart == 0) edgeDwellStart = System.currentTimeMillis();
            else if (System.currentTimeMillis() - edgeDwellStart >= 300) {
                workspace.snapToPage(workspace.currentPageIndex() + dir);
                edgeDwellStart = 0;
            }
        } else { edgeDir = dir; edgeDwellStart = 0; }
    }'''
), (
    '''    private void endDrag() {
        final View ghost = dragGhost;
        dragGhost = null;''',
    '''    private void endDrag() {
        for (CellLayout p : workspace.pages()) p.clearHighlight();
        final View ghost = dragGhost;
        dragGhost = null;'''
), (
    '''    public void enterEdit() {
        editMode = true;
        workspace.setEditMode(true);
        setResizeHandles(true);''',
    '''    public void enterEdit() {
        editMode = true;
        workspace.setEditMode(true);
        wallpaperLayer.setEditDim(true); // 编辑态 10% 暗化
        setResizeHandles(true);'''
), (
    '''    public void exitEdit() {
        editMode = false;
        setResizeHandles(false);
        workspace.setEditMode(false);''',
    '''    public void exitEdit() {
        editMode = false;
        setResizeHandles(false);
        workspace.setEditMode(false);
        wallpaperLayer.setEditDim(false);'''
), (
    '''        card.setTag(R.id.tag_favorite, f);
        attachCardInteractions(card, f);
        page.addView(card, new CellLayout.CellLayoutParams(f.cellX, f.cellY, f.spanX, f.spanY));
        page.rebuildOccupied();''',
    '''        card.setTag(R.id.tag_favorite, f);
        attachCardInteractions(card, f);
        page.addView(card, new CellLayout.CellLayoutParams(f.cellX, f.cellY, f.spanX, f.spanY));
        page.rebuildOccupied();
        if (editMode) setResizeHandles(true); // 新卡在编辑态下也需 ⤡ 手柄'''
)])

# ================= A4：卡片抖动恢复 + ghost 取消修复 =================
patch('ui/Workspace.java', [(
    '''                    if (on) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(150).start();
                    } else {''',
    '''                    if (on) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(150).start();
                        // 卡片抖动（±1.5px 往复 6 次）
                        v.animate().translationX(Ui.px(1.5f)).setDuration(60)
                                .setInterpolator(new android.view.animation.CycleInterpolator(3f))
                                .setRepeatCount(6).setRepeatMode(android.animation.ValueAnimator.REVERSE).start();
                    } else {'''
)])
patch('widget/WidgetCard.java', [(
    '''            case android.view.MotionEvent.ACTION_MOVE:
                if (!dragArmed) {
                    if (Math.abs(ev.getRawX() - downRawX) > Ui.px(16) || Math.abs(ev.getRawY() - downRawY) > Ui.px(16)) {
                        removeCallbacks(armDrag);
                    }
                    return false;
                }
                editDrag.onDragMove(ev.getRawX(), ev.getRawY());
                return true; // 截获后续事件（此后进入 onTouchEvent）
            default:
                return false;
        }
    }''',
    '''            case android.view.MotionEvent.ACTION_MOVE:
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
                    editDrag.onDragEnd(ev.getRawX(), ev.getRawY());
                    return true;
                }
                return false;
            default:
                return false;
        }
    }'''
)])

# ================= A5：P7 布局（设置入口固定底部，不被裁） / key 标注 / 风量块 72 =================
patch('ui/hvac/HvacPanelView.java', [(
    '''            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(72), Ui.px(64));
            lp.setMargins(Ui.px(0), 0, Ui.px(0), 0);
            fanBlocks.addView(b, lp);''',
    '''            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(72), Ui.px(72));
            lp.setMargins(Ui.px(0), 0, Ui.px(0), 0);
            fanBlocks.addView(b, lp);'''
), (
    '''        // 设置入口深链
        TextView settings = new TextView(home);''',
    '''        // 设置入口深链（固定在面板底部，不参与上方内容挤压）
        TextView settings = new TextView(home);'''
), (
    '''        settings.setOnClickListener(v -> openHvacSettings());
        panel.addView(settings, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));''',
    '''        settings.setOnClickListener(v -> openHvacSettings());
        settings.setMinHeight(Ui.px(56));
        settings.setGravity(Gravity.CENTER);
        panel.addView(settings, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        // 压缩上部各区高度预算，确保 500 高面板内完整显示（含设置入口）
        head.getLayoutParams().height = Ui.px(44);'''
), (
    '''        acSwitch.setTextSize(Theme.T_MAIN * Ui.scale);
        acSwitch.setTextColor(Theme.onDarkPrimary());''',
    '''        acSwitch.setTextSize(Theme.T_MAIN * Ui.scale);
        acSwitch.setTextColor(Theme.onDarkPrimary());
        acSwitch.setMinHeight(Ui.px(72));
        acSwitch.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        syncBtn.setMinHeight(Ui.px(72));'''
)])
patch('ui/hvac/HvacPanelView.java', [(
    '''        tempZone(temps, "主驾", true);
        tempZone(temps, "副驾", false);''',
    '''        temps.getLayoutParams().height = Ui.px(112);
        tempZone(temps, "主驾", true);
        tempZone(temps, "副驾", false);'''
)])
patch('ui/hvac/HvacQuickBar.java', [(
    '''        EventCenter.register(this);
        render();
    }''',
    '''        // 键映射标注（协议依据，便于联调核对）
        TextView keys = new TextView(c);
        keys.setText("car.hvac.driver_temperature_stepless · fan_speed · cycle_mode");
        keys.setTextColor(Theme.onDarkSecondary());
        keys.setTextSize(Theme.T_SUB * Ui.scale);
        keys.setPadding(0, Ui.px(4), 0, 0);
        addView(keys);
        EventCenter.register(this);
        render();
    }'''
)])
# HvacQuickBar 容器改为纵向包裹（标注行在控件下方）
patch('ui/hvac/HvacQuickBar.java', [(
    '''        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);''',
    '''        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);'''
), (
    '''        driverMinus = control(c, "−", v -> DataHub.get().hvac().stepDriverTemp(-0.5f));''',
    '''        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        addView(row, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        driverMinus = control(c, "−", v -> DataHub.get().hvac().stepDriverTemp(-0.5f));'''
)])

# 快捷条控件加入 row（替换原 addView 到 this）
patch('ui/hvac/HvacQuickBar.java', [(
    '''        addView(caption(c, "主驾"));
        addView(driverMinus); addView(driverTemp); addView(driverPlus);''',
    '''        row.addView(caption(c, "主驾"));
        row.addView(driverMinus); row.addView(driverTemp); row.addView(driverPlus);'''
), (
    '''        addView(caption(c, "副驾"));
        addView(passMinus); addView(passTemp); addView(passPlus);''',
    '''        row.addView(caption(c, "副驾"));
        row.addView(passMinus); row.addView(passTemp); row.addView(passPlus);'''
), (
    '''        addView(caption(c, "风量"));
        addView(fanMinus); addView(fanBar); addView(fanPlus);''',
    '''        row.addView(caption(c, "风量"));
        row.addView(fanMinus); row.addView(fanBar); row.addView(fanPlus);'''
), (
    '''        addView(caption(c, "循环"));
        addView(cycleBtn);''',
    '''        row.addView(caption(c, "循环"));
        row.addView(cycleBtn);'''
), (
    '''        keys.setPadding(0, Ui.px(4), 0, 0);
        addView(keys);''',
    '''        keys.setPadding(0, 0, 0, Ui.px(2));
        addView(keys);'''
)])

# ================= A6：预览透明根叠加桌面 / 主题持久 / 状态栏主色 / U盘监听 =================
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''    private void openPreview(Bitmap cropped) {
        cropPage.setVisibility(View.GONE);
        if (cropControls != null) cropControls.setVisibility(View.GONE);
        previewPage.setVisibility(View.VISIBLE);
        previewPage.removeAllViews();''',
    '''    private android.view.View rootView;

    private void openPreview(Bitmap cropped) {
        cropPage.setVisibility(View.GONE);
        if (cropControls != null) cropControls.setVisibility(View.GONE);
        // 透明根：透出下层桌面窗口，形成真实叠加预览
        if (rootView != null) rootView.setBackgroundColor(Color.TRANSPARENT);
        previewPage.setVisibility(View.VISIBLE);
        previewPage.setBackgroundColor(Color.TRANSPARENT);
        previewPage.removeAllViews();'''
), (
    '''        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        root.setBackgroundColor(Color.BLACK);''',
    '''        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        rootView = root;
        root.setBackgroundColor(Color.BLACK);'''
), (
    '''        btns.addView(textBtn("重选", v -> {
            previewPage.setVisibility(View.GONE);
            cropPage.setVisibility(View.VISIBLE);
            if (cropControls != null) cropControls.setVisibility(View.VISIBLE);
        }));''',
    '''        btns.addView(textBtn("重选", v -> {
            previewPage.setVisibility(View.GONE);
            if (rootView != null) rootView.setBackgroundColor(Color.BLACK);
            cropPage.setVisibility(View.VISIBLE);
            if (cropControls != null) cropControls.setVisibility(View.VISIBLE);
        }));'''
)])

# 主题覆盖持久化恢复 + 状态栏主色应用
patch('util/Theme.java', [(
    '''    public static void setOverride(int m) { sOverride = m; }''',
    '''    public static void setOverride(int m) { sOverride = m; }

    /** 启动时恢复用户三态覆盖（SharedPreferences theme_override） */
    public static void restoreOverride(android.content.Context ctx) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences("h6_launcher_settings", android.content.Context.MODE_PRIVATE);
            setOverride(sp.getInt("theme_override", MODE_AUTO));
        } catch (Throwable ignored) {}
    }

    /** 状态栏建议色（顶部条带主色，按模式压暗保证图标对比） */
    public static int statusBarColor(int mainColor) {
        float[] hsv = new float[3];
        Color.colorToHSV(mainColor, hsv);
        hsv[2] = isDark() ? Math.min(0.32f, hsv[2]) : Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }'''
)])
patch('LauncherApplication.java', [(
    '''        Ui.init(this);
        DataHub.get().init(this);''',
    '''        Ui.init(this);
        com.janeluo.launcher.util.Theme.restoreOverride(this);
        DataHub.get().init(this);'''
)])
patch('wallpaper/WallpaperLayer.java', [(
    '''    /** 应用新壁纸（480ms 淡入）+ 取色 */
    public void setWallpaper(Bitmap bmp) {
        current = bmp;
        ColorExtractor.apply(bmp);''',
    '''    /** 最近一次取色主色（状态栏建议色） */
    public static volatile int sMainColor = android.graphics.Color.parseColor("#0a1220");

    /** 应用新壁纸（480ms 淡入）+ 取色 */
    public void setWallpaper(Bitmap bmp) {
        current = bmp;
        if (bmp != null) sMainColor = ColorExtractor.extract(bmp).mainColor;
        ColorExtractor.apply(bmp);'''
)])
patch('ui/HomeActivity.java', [(
    '''            else if (e.id == EventConstant.EVENT_WALLPAPER) {
                wallpaperLayer.loadActive(); // 含取色与深浅色 token 热切换
            }''',
    '''            else if (e.id == EventConstant.EVENT_WALLPAPER) {
                wallpaperLayer.loadActive(); // 含取色与深浅色 token 热切换
                applyStatusBarColor();
            }'''
), (
    '''    @Override protected void onResume() {
        super.onResume();
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }''',
    '''    /** 状态栏建议色（取色主色，按模式压暗） */
    private void applyStatusBarColor() {
        try {
            getWindow().setStatusBarColor(Theme.statusBarColor(WallpaperLayer.sMainColor));
        } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        applyStatusBarColor();
        EventCenter.sendEvent(EventConstant.BIND_DATA_COMPLETE);
    }'''
)])

# U 盘挂载监听（P4）
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''    /** 供事件刷新（U 盘插入后重扫） */
    @Override protected void onResume() {
        super.onResume();
        if (sourcePage != null) refreshGrid();
    }''',
    '''    private android.content.BroadcastReceiver usbReceiver;

    /** U 盘/媒体挂载监听（P4 来源自动刷新） */
    @Override protected void onResume() {
        super.onResume();
        if (sourcePage != null) refreshGrid();
        if (usbReceiver == null) {
            usbReceiver = new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                    if ("usb".equals(currentTab) && sourcePage != null) refreshGrid();
                }
            };
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_MEDIA_MOUNTED);
            f.addAction("android.hardware.usb.action.USB_DEVICE_ATTACHED");
            f.addDataScheme("file");
            try { registerReceiver(usbReceiver, f); } catch (Throwable ignored) {}
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (usbReceiver != null) {
            try { unregisterReceiver(usbReceiver); } catch (Throwable ignored) {}
            usbReceiver = null;
        }
    }'''
)])

# 亮色模式文字：车辆数值 / 媒体按钮 / 蓝牙名
patch('widget/VehicleInfoWidget.java', [(
    '''    private void render() {
        VehicleState s = DataHub.get().vehicle;''',
    '''    private void render() {
        VehicleState s = DataHub.get().vehicle;
        for (TextView v : labels) v.setTextColor(Theme.textSecondary());
        outside.setTextColor(Theme.textPrimary()); remain.setTextColor(Theme.textPrimary());
        soc.setTextColor(Theme.textPrimary()); odo.setTextColor(Theme.textPrimary());
        journey.setTextColor(Theme.textPrimary()); gear.setTextColor(Theme.textPrimary());'''
)])
patch('widget/MediaWidget.java', [(
    '''        btns.removeAllViews();
        btn(c, "⏮", btns, v -> DataHub.get().media().previous());
        btns.addView(playBtn);
        btn(c, "⏭", btns, v -> DataHub.get().media().next());
        playBtn.setText("▶");''',
    '''        btns.removeAllViews();
        prevBtn = btn(c, "⏮", btns, v -> DataHub.get().media().previous());
        btns.addView(playBtn);
        nextBtn = btn(c, "⏭", btns, v -> DataHub.get().media().next());
        playBtn.setText("▶");'''
), (
    '''    private final TextView title, singer, progressText, sourceText, playBtn;''',
    '''    private final TextView title, singer, progressText, sourceText, playBtn;
    private TextView prevBtn, nextBtn;'''
), (
    '''        sourceText.setTextColor(Theme.textSecondary());
        progressText.setTextColor(Theme.textSecondary());
        playBtn.setTextColor(Theme.textPrimary());
        render();''',
    '''        sourceText.setTextColor(Theme.textSecondary());
        progressText.setTextColor(Theme.textSecondary());
        playBtn.setTextColor(Theme.textPrimary());
        if (prevBtn != null) prevBtn.setTextColor(Theme.textPrimary());
        if (nextBtn != null) nextBtn.setTextColor(Theme.textPrimary());
        render();'''
)])
patch('widget/BtWidget.java', [(
    '''    private void render() {
        boolean on = DataHub.get().vehicle.bt_connected;
        showContent();
        icon.setTextColor(on ? Theme.accent() : Theme.textDisabled());
        name.setText(on ? DataHub.get().vehicle.bt_device_name : "蓝牙未连接");''',
    '''    private void render() {
        boolean on = DataHub.get().vehicle.bt_connected;
        showContent();
        icon.setTextColor(on ? Theme.accent() : Theme.textDisabled());
        name.setTextColor(Theme.textPrimary());
        name.setText(on ? DataHub.get().vehicle.bt_device_name : "蓝牙未连接");'''
)])

# ================= A8：骨架可见 + 失败态灰显内容 + 指示器/⤡ 72 热区 + 每页 8 卡 =================
patch('widget/WidgetCard.java', [(
    '''        loadingSkeleton = new FrameLayout(c);
        loadingSkeleton.setVisibility(GONE);
        addView(loadingSkeleton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));''',
    '''        loadingSkeleton = new FrameLayout(c);
        TextView loadingHint = new TextView(c);
        loadingHint.setText("加载中…");
        loadingHint.setTextSize(18 * Ui.scale);
        loadingHint.setTextColor(com.janeluo.launcher.util.Theme.textSecondary());
        loadingHint.setGravity(android.view.Gravity.CENTER);
        loadingSkeleton.addView(loadingHint, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        loadingSkeleton.setBackground(new CardDrawable(com.janeluo.launcher.util.Theme.cardBgGlass(),
                com.janeluo.launcher.util.Theme.cardStroke(), Ui.px(com.janeluo.launcher.util.Theme.R_CARD)));
        loadingSkeleton.setVisibility(GONE);
        addView(loadingSkeleton, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));'''
), (
    '''        content.setVisibility(st == ST_CONTENT ? VISIBLE : GONE);
        loadingSkeleton.setVisibility(st == ST_LOADING ? VISIBLE : GONE);''',
    '''        content.setVisibility(st == ST_CONTENT || st == ST_FAILED ? VISIBLE : GONE);
        content.setAlpha(st == ST_FAILED ? 0.35f : 1f); // 失败态最近数据灰显
        loadingSkeleton.setVisibility(st == ST_LOADING ? VISIBLE : GONE);'''
)])
patch('ui/PageIndicator.java', [(
    '''    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = count * Ui.px(28) + Ui.px(24);
        setMeasuredDimension(w, Ui.px(24));
    }''',
    '''    @Override protected void onMeasure(int wSpec, int hSpec) {
        // 热区 ≥72 高：宽度按点距 28 计算，高度取 72，点绘制垂直居中
        int w = count * Ui.px(28) + Ui.px(24);
        setMeasuredDimension(w, Ui.px(72));
    }'''
), (
    '''    @Override protected void onDraw(Canvas canvas) {
        float y = getHeight() / 2f;''',
    '''    @Override protected void onDraw(Canvas canvas) {
        float y = getHeight() / 2f;'''
)])
patch('ui/HomeActivity.java', [(
    '''                        int s = Ui.px(56);
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);''',
    '''                        int s = Ui.px(72);
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);'''
), (
    '''    public void addWidget(LauncherDb.Favorite f) {
        int sx = Math.max(f.spanX, WidgetSpec.spanX(f.sizeMode));
        int sy = Math.max(f.spanY, WidgetSpec.spanY(f.sizeMode));
        f.spanX = sx; f.spanY = sy;
        CellLayout page = workspace.currentPage();''',
    '''    public void addWidget(LauncherDb.Favorite f) {
        int sx = Math.max(f.spanX, WidgetSpec.spanX(f.sizeMode));
        int sy = Math.max(f.spanY, WidgetSpec.spanY(f.sizeMode));
        f.spanX = sx; f.spanY = sy;
        // 驾驶安全：单页可交互卡片 ≤8（超限自动新页）
        if (workspace.currentPage().getChildCount() >= 8) {
            CellLayout np = new CellLayout(this);
            workspace.addPage(np);
            workspace.snapToPage(workspace.pageCount() - 1);
            toast(getString(R.string.toast_no_space));
        }
        CellLayout page = workspace.currentPage();'''
)])
print('batch4 done')
