# -*- coding: utf-8 -*-
"""修复批次 3：A3 媒体音源/进度；A7 转向图/Toast；A6 裁剪旋转/预览/三态与轮播/480ms 淡入；组件亮色文字。"""
import io

BASE = 'D:/workspaces_agents/haval-h6-launcher/app/src/main/java/com/janeluo/launcher/'

def patch(rel, subs):
    p = BASE + rel
    t = io.open(p, encoding='utf-8').read()
    orig = t
    for a, b in subs:
        if a not in t:
            print('MISS:', rel, '|', a[:70].replace('\n', '\\n'))
        t = t.replace(a, b, 1)
    if t != orig:
        io.open(p, 'w', encoding='utf-8').write(t)
        print('patched:', rel)

# ============ A3：媒体组件音源列表 + 进度拖动 + 亮色文字 ============
patch('widget/MediaWidget.java', [(
    '''        mid.addView(progressTrack, trackLp);''',
    '''        mid.addView(progressTrack, trackLp);
        // 进度条可拖动（setValue(1,10,progress) 语义）
        progressTrack.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                float f = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, v.getWidth())));
                com.janeluo.launcher.data.DataHub.get().media().seekTo((long) (f * DataHub.get().media.duration));
                return true;
            }
            return true;
        });'''
), (
    '''        sourceText.setText(s.sourceName + (s.collected ? "  ★" : ""));''',
    '''        sourceText.setText(s.sourceName + (s.collected ? "  ★" : "") + "  ▾");
        sourceText.setOnClickListener(v -> showSourcePicker());'''
), (
    '''    private static String fmt(long ms) {''',
    '''    /** 音源列表弹窗（key 26 + 主动 (1,18) 语义） */
    private void showSourcePicker() {
        MediaState s = DataHub.get().media;
        DataHub.get().media().requestSourceList();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (MediaState.MediaSource src : s.sources) names.add(src.name);
        if (names.isEmpty()) names.add("暂无可用音源");
        new android.app.AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("选择音源")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which < s.sources.size()) DataHub.get().media().setSource(which);
                })
                .show();
    }

    private static String fmt(long ms) {'''
), (
    '''    @Override public void onThemeChanged() {
        title.setTextColor(Theme.textPrimary());
        singer.setTextColor(Theme.textSecondary());
        playBtn.setTextColor(Theme.textPrimary());
    }''',
    '''    @Override public void onThemeChanged() {
        title.setTextColor(Theme.textPrimary());
        singer.setTextColor(Theme.textSecondary());
        sourceText.setTextColor(Theme.textSecondary());
        progressText.setTextColor(Theme.textSecondary());
        playBtn.setTextColor(Theme.textPrimary());
        render();
    }'''
)])

# ============ A7：导航引导浮层 64×64 转向图 + 唤醒 Toast 降级语义 ============
patch('widget/NaviWidget.java', [(
    '''        LinearLayout guide = new LinearLayout(c);
        guide.setOrientation(LinearLayout.HORIZONTAL);
        guide.setGravity(Gravity.CENTER_VERTICAL);
        turnName = new TextView(c);''',
    '''        LinearLayout guide = new LinearLayout(c);
        guide.setOrientation(LinearLayout.HORIZONTAL);
        guide.setGravity(Gravity.CENTER_VERTICAL);
        // 转向图 64×64（导航态，随 TBTHmiData.img/转向语义切换）
        turnIcon = new TurnIconView(c);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64));
        tiLp.setMargins(0, 0, Ui.px(12), 0);
        guide.addView(turnIcon, tiLp);
        turnName = new TextView(c);'''
), (
    '''    private final TextView turnName, dist, eta, speedAlt, addrLine1, addrLine2;
    private final LinearLayout btnRow;''',
    '''    private final TextView turnName, dist, eta, speedAlt, addrLine1, addrLine2;
    private final LinearLayout btnRow;
    private final TurnIconView turnIcon;'''
), (
    '''    private void onMapTap() {
        boolean sent = DataHub.get().navi().wakeMap();
        if (sent) {
            android.widget.Toast.makeText(getContext(), getContext().getString(R.string.toast_navi_wake), android.widget.Toast.LENGTH_SHORT).show();
        }
    }''',
    '''    private void onMapTap() {
        boolean sent = DataHub.get().navi().wakeMap();
        String msg = DataHub.get().navi().mapTextureAvailable()
                ? getContext().getString(R.string.toast_navi_wake)
                : "地图未连接，已发送唤醒指令（降级）";
        if (!sent) msg = "地图服务不可用，未能唤醒";
        android.widget.Toast.makeText(getContext(), msg, android.widget.Toast.LENGTH_SHORT).show();
    }'''
), (
    '''        if (n.navigating) {
            guideVisible(true);
            turnName.setText(n.nextRouteName);''',
    '''        if (n.navigating) {
            guideVisible(true);
            turnIcon.setTurn(n.turnType);
            turnName.setText(n.nextRouteName);'''
), (
    '''    /** 车速文本（车速来自车况桥） */''',
    '''    /** 转向图（降级渲染：64×64 发光箭头，随转向语义切换） */
    static final class TurnIconView extends android.view.View {
        private int turn;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        TurnIconView(android.content.Context c) { super(c); }
        void setTurn(int t) { turn = t; invalidate(); }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Ui.px(6));
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setColor(Theme.accent());
            android.graphics.Path a = new android.graphics.Path();
            float r = Ui.px(20);
            switch (turn) {
                case 1:
                    a.moveTo(cx + r, cy + r);
                    a.lineTo(cx, cy);
                    a.lineTo(cx - r * 1.3f, cy + r * 0.6f);
                    break;
                case 2:
                    a.moveTo(cx - r, cy + r);
                    a.lineTo(cx, cy);
                    a.lineTo(cx + r * 1.3f, cy + r * 0.6f);
                    break;
                default:
                    a.moveTo(cx, cy + r);
                    a.lineTo(cx, cy - r);
                    a.moveTo(cx - r * 0.7f, cy - r * 0.3f);
                    a.lineTo(cx, cy - r);
                    a.lineTo(cx + r * 0.7f, cy - r * 0.3f);
                    break;
            }
            canvas.drawPath(a, p);
        }
    }

    /** 车速文本（车速来自车况桥） */'''
)])

# 导航浮层文字固定浅色（深玻璃底）
patch('widget/NaviWidget.java', [(
    '''        turnName.setTextColor(Theme.textPrimary());''',
    '''        turnName.setTextColor(Theme.onDarkPrimary());'''
), (
    '''        dist.setTextColor(Theme.textPrimary());''',
    '''        dist.setTextColor(Theme.onDarkPrimary());'''
), (
    '''        eta.setTextColor(Theme.textSecondary());''',
    '''        eta.setTextColor(Theme.onDarkSecondary());'''
), (
    '''        speedAlt.setTextColor(Theme.textSecondary());''',
    '''        speedAlt.setTextColor(Theme.onDarkSecondary());'''
), (
    '''        addrLine1.setTextColor(Theme.textPrimary());''',
    '''        addrLine1.setTextColor(Theme.onDarkPrimary());'''
), (
    '''        addrLine2.setTextColor(Theme.textPrimary());''',
    '''        addrLine2.setTextColor(Theme.onDarkPrimary());'''
)])

# ============ A6：裁剪旋转与导出（矩阵渲染） ============
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''        void rotate90() {
            if (bmp == null) return;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(90);
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            invalidate();
        }

        Bitmap crop() {
            if (bmp == null) return null;
            int vw = getWidth(), vh = getHeight();
            // 可视裁剪框：1920:720
            float frameW = vw, frameH = vw * 720f / 1920f;
            float sx = (frameW / (bmp.getWidth() * scale));
            float sy = (frameH / (bmp.getHeight() * scale));
            int cw = (int) (bmp.getWidth() * Math.max(sx, sy));
            int ch = (int) (bmp.getHeight() * Math.max(sx, sy));
            int cx = (int) (-tx * sx), cy = (int) (-ty * sy);
            cx = Math.max(0, Math.min(bmp.getWidth() - cw, cx));
            cy = Math.max(0, Math.min(bmp.getHeight() - ch, cy));
            try {
                return Bitmap.createBitmap(bmp, cx, cy, Math.min(cw, bmp.getWidth()), Math.min(ch, bmp.getHeight()));
            } catch (Throwable t) {
                return bmp;
            }
        }''',
    '''        void rotate90() {
            if (bmp == null) return;
            rotation = (rotation + 90) % 360; // 仅旋转视图矩阵，不改位图
            invalidate();
        }

        /** 导出：按当前视图变换渲染到 1920×720 输出（所见即所得） */
        Bitmap crop() {
            if (bmp == null) return null;
            try {
                Bitmap out = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
                android.graphics.Canvas c = new android.graphics.Canvas(out);
                c.drawColor(Color.BLACK);
                int vw = getWidth();
                float frameH = vw * 720f / 1920f;
                float base = Math.max(vw / (float) bmp.getWidth(), frameH / (float) bmp.getHeight());
                float toOut = 1920f / vw;
                c.save();
                c.translate(960 + tx * toOut, 360 + ty * toOut);
                c.rotate(rotation);
                c.scale(base * scale * toOut, base * scale * toOut);
                c.drawBitmap(bmp, -bmp.getWidth() / 2f, -bmp.getHeight() / 2f, p);
                c.restore();
                return out;
            } catch (Throwable t) {
                return bmp;
            }
        }'''
), (
    '''        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (bmp == null) return;
            int vw = getWidth(), vh = getHeight();
            canvas.drawColor(Color.BLACK);
            float frameH = vw * 720f / 1920f;
            float base = Math.max(vw / (float) bmp.getWidth(), frameH / (float) bmp.getHeight());''',
    '''        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (bmp == null) return;
            int vw = getWidth(), vh = getHeight();
            canvas.drawColor(Color.BLACK);
            float frameH = vw * 720f / 1920f;
            float base = Math.max(vw / (float) bmp.getWidth(), frameH / (float) bmp.getHeight());
            canvas.clipRect(0, 0, vw, frameH); // 固定 1920:720 裁剪框'''
)])

# ============ A6：预览叠加桌面 + ⚙ 三态/轮播 ============
patch('wallpaper/WallpaperPickerActivity.java', [(
    '''    private void openPreview(Bitmap cropped) {
        cropPage.setVisibility(View.GONE);
        if (cropControls != null) cropControls.setVisibility(View.GONE);
        previewPage.setVisibility(View.VISIBLE);
        previewPage.removeAllViews();
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(cropped);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        previewPage.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        TextView note = new TextView(this);
        note.setText("预览：叠加桌面实时效果");''',
    '''    private void openPreview(Bitmap cropped) {
        cropPage.setVisibility(View.GONE);
        if (cropControls != null) cropControls.setVisibility(View.GONE);
        previewPage.setVisibility(View.VISIBLE);
        previewPage.removeAllViews();
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(cropped);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setAlpha(0.82f); // 半透明叠加：透出下层桌面卡片，所见即所得
        previewPage.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        TextView note = new TextView(this);
        note.setText("预览：叠加桌面实时效果");'''
), (
    '''        TextView title = new TextView(this);
        title.setText("壁纸");
        title.setTextColor(Theme.textPrimary());
        title.setTextSize(Theme.T_MAIN_LG * Ui.scale);
        sourcePage.addView(title);''',
    '''        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("壁纸");
        title.setTextColor(Theme.textPrimary());
        title.setTextSize(Theme.T_MAIN_LG * Ui.scale);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(Theme.textSecondary());
        gear.setTextSize(Theme.T_MAIN * Ui.scale);
        int gp = Ui.px(24);
        gear.setPadding(gp, gp / 2, gp, gp / 2);
        gear.setOnClickListener(v -> showDisplaySettings());
        titleRow.addView(gear);
        sourcePage.addView(titleRow);'''
), (
    '''    private void tab(LinearLayout parent, String label, final String key) {''',
    '''    /** ⚙ 显示设置：深浅色三态覆盖 + 轮播开关（关/30 分钟/每天，默认关） */
    private void showDisplaySettings() {
        android.content.SharedPreferences sp = getSharedPreferences("h6_launcher_settings", MODE_PRIVATE);
        String[] modes = {"自动（跟随壁纸）", "浅色", "深色"};
        int cur = sp.getInt("theme_override", 0);
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("深浅色")
                .setSingleChoiceItems(modes, cur, (d, which) -> {
                    sp.edit().putInt("theme_override", which).apply();
                    Theme.setOverride(which);
                    com.janeluo.launcher.data.EventCenter.sendEvent(com.janeluo.launcher.data.EventConstant.EVENT_THEME_CHANGE);
                    d.dismiss();
                })
                .setPositiveButton("轮播设置", (d, w) -> showCarouselSettings(sp))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showCarouselSettings(android.content.SharedPreferences sp) {
        String[] opts = {"关", "30 分钟", "每天"};
        int cur = sp.getInt("wallpaper_carousel", 0);
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("壁纸轮播（默认关）")
                .setSingleChoiceItems(opts, cur, (d, which) -> {
                    sp.edit().putInt("wallpaper_carousel", which).apply();
                    d.dismiss();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void tab(LinearLayout parent, String label, final String key) {'''
)])

# ============ A6：壁纸层 480ms 淡入 ============
patch('wallpaper/WallpaperLayer.java', [(
    '''    /** 应用新壁纸（480ms 淡入）+ 取色 */
    public void setWallpaper(Bitmap bmp) {
        current = bmp;
        ColorExtractor.apply(bmp);
        invalidate();
    }''',
    '''    /** 应用新壁纸（480ms 淡入）+ 取色 */
    public void setWallpaper(Bitmap bmp) {
        current = bmp;
        ColorExtractor.apply(bmp);
        // 480ms 淡入淡出
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(480);
        va.addUpdateListener(a -> { fadeAlpha = (float) a.getAnimatedValue(); invalidate(); });
        va.start();
    }

    private float fadeAlpha = 1f;'''
), (
    '''        if (current == null || current.isRecycled()) {''',
    '''        paint.setAlpha((int) (255 * fadeAlpha));
        if (current == null || current.isRecycled()) {'''
), (
    '''        } else {
            // 视差 0.6：壁纸滚动量 = 工作区滚动量 × 0.6
            float offset = scrollFraction * w * 0.6f;''',
    '''        } else {
            // 视差 0.6：壁纸滚动量 = 工作区滚动量 × 0.6
            float offset = scrollFraction * w * 0.6f;
            paint.setAlpha((int) (255 * fadeAlpha));'''
), (
    '''        if (editDim) {
            dim.setColor(0x1A000000);
            canvas.drawRect(0, 0, w, h, dim);
        }''',
    '''        paint.setAlpha(255);
        if (editDim) {
            dim.setColor(0x1A000000);
            canvas.drawRect(0, 0, w, h, dim);
        }'''
)])

# ============ 组件亮色文字：车辆信息标签 / 胎压标签 / 蓝牙名 ============
patch('widget/VehicleInfoWidget.java', [(
    '''    private final LinearLayout root;
    private final TextView outside, remain, soc, odo, journey, gear;''',
    '''    private final LinearLayout root;
    private final TextView outside, remain, soc, odo, journey, gear;
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();'''
), (
    '''        TextView l = new TextView(getContext());
        l.setText(label);
        l.setTextColor(Theme.textSecondary());
        l.setTextSize(Theme.T_SUB * Ui.scale);
        l.setGravity(Gravity.CENTER);
        box.addView(v); box.addView(l);''',
    '''        TextView l = new TextView(getContext());
        l.setText(label);
        l.setTextColor(Theme.textSecondary());
        l.setTextSize(Theme.T_SUB * Ui.scale);
        l.setGravity(Gravity.CENTER);
        labels.add(l);
        box.addView(v); box.addView(l);'''
), (
    '''    @Override public void onThemeChanged() { render(); }''',
    '''    @Override public void onThemeChanged() {
        for (TextView l : labels) l.setTextColor(Theme.textSecondary());
        render();
    }'''
)])
patch('widget/TireWidget.java', [(
    '''    private final TextView[] cells = new TextView[4];''',
    '''    private final TextView[] cells = new TextView[4];
    private final java.util.List<TextView> labels = new java.util.ArrayList<>();'''
), (
    '''            TextView l = new TextView(c);
            l.setText(labels[i]);
            l.setTextSize(Theme.T_SUB * Ui.scale);
            l.setGravity(Gravity.CENTER);''',
    '''            TextView l = new TextView(c);
            l.setText(labels[i]);
            l.setTextSize(Theme.T_SUB * Ui.scale);
            l.setGravity(Gravity.CENTER);
            // label 颜色随模式更新
            labelRefs.add(l);'''
), (
    '''    @Override public void onThemeChanged() { render(); }''',
    '''    @Override public void onThemeChanged() {
        for (TextView l : labelRefs) l.setTextColor(Theme.textSecondary());
        render();
    }'''
)])
# TireWidget 变量名对齐（上面用了 labelRefs，补声明）
patch('widget/TireWidget.java', [(
    '''    private final java.util.List<TextView> labels = new java.util.ArrayList<>();''',
    '''    private final java.util.List<TextView> labelRefs = new java.util.ArrayList<>();'''
)])
print('batch3 done')
