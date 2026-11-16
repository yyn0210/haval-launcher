package com.janeluo.launcher.wallpaper;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.janeluo.launcher.R;
import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.persist.LauncherDb;
import com.janeluo.launcher.util.Design;
import com.janeluo.launcher.util.Theme;
import com.janeluo.launcher.util.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * P4 壁纸设置（三步合一）：
 * 来源页（内置|车机图片|U 盘 三 Tab；内置 ≥8 张缩略 420×236 选中蓝描边；U 盘空态+监听提示）
 * → 裁剪页（1920:720 固定框 拖动/双指缩放/旋转 90°/取消|设为壁纸）
 * → 预览页（叠加桌面实时所见即所得 + 应用|重选）；应用后 Toast「壁纸已更新」；
 * 行驶中可浏览不可应用（HomeActivity 已拦截入口）。
 */
public class WallpaperPickerActivity extends Activity
        implements com.janeluo.launcher.data.EventCenter.EventInterface {
    private LinearLayout sourcePage;
    private CropView cropPage;
    private FrameLayout previewPage;
    private TextView cropApplyBtn, previewApplyBtn;
    private Bitmap pending;
    private String pendingPath;
    private int pendingType;
    private String currentTab = "builtin";
    private final java.io.File storeDir = new File(Environment.getExternalStorageDirectory(), "/gwm/ballpicture");

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // API 28 运行时存储权限（fresh install 首次进入壁纸页申请）
        try {
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1001);
            }
        } catch (Throwable ignored) {}
        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        hideOriginalDock();
        rootView = root;
        root.setBackgroundColor(Color.BLACK);
        root.addView(buildSourcePage(), new FrameLayout.LayoutParams(-1, -1));
        cropPage = new CropView(this);
        root.addView(cropPage, new FrameLayout.LayoutParams(-1, -1));
        cropPage.setVisibility(View.GONE);
        cropControls = buildCropControls();
        root.addView(cropControls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        cropControls.setVisibility(View.GONE);
        previewPage = new FrameLayout(this);
        root.addView(previewPage, new FrameLayout.LayoutParams(-1, -1));
        previewPage.setVisibility(View.GONE);
    }

    // ================= 来源页 =================

    private View buildSourcePage() {
        sourcePage = new LinearLayout(this);
        sourcePage.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.px(48);
        sourcePage.setPadding(pad, Ui.px(56), pad, pad);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("壁纸");
        title.setTextColor(Theme.onDarkPrimary());
        title.setTextSize(Theme.T_MAIN_LG * Ui.scale);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(Theme.onDarkSecondary());
        gear.setTextSize(Theme.T_MAIN * Ui.scale);
        gear.setGravity(Gravity.CENTER);
        gear.setMinWidth(Ui.px(72));
        gear.setMinHeight(Ui.px(72));
        gear.setOnClickListener(v -> showDisplaySettings());
        titleRow.addView(gear);
        sourcePage.addView(titleRow);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, Ui.px(24), 0, Ui.px(24));
        sourcePage.addView(tabs);
        tab(tabs, "内置", "builtin");
        tab(tabs, "车机图片", "local");
        tab(tabs, "U盘", "usb");

        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        sourcePage.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        sourcePage.setTag(grid);
        refreshGrid();
        return sourcePage;
    }

    /** ⚙ 显示设置：桌面主题三态覆盖（自动跟随大灯）+ 轮播开关（关/30 分钟/每天，默认关） */
    private void showDisplaySettings() {
        android.content.SharedPreferences sp = getSharedPreferences("h6_launcher_settings", MODE_PRIVATE);
        String[] modes = {"自动（跟随大灯）", "浅色", "深色"};
        int cur = Theme.override();
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("桌面主题")
                .setSingleChoiceItems(modes, cur, (d, which) -> {
                    Theme.setOverride(which);
                    Theme.saveOverride(this, which);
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

    private void tab(LinearLayout parent, String label, final String key) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setTextColor(key.equals(currentTab) ? Theme.accent() : Theme.onDarkSecondary());
        int pad = Ui.px(24);
        t.setPadding(pad, pad, pad, pad);
        t.setOnClickListener(v -> {
            currentTab = key;
            for (int i = 0; i < parent.getChildCount(); i++) {
                TextView o = (TextView) parent.getChildAt(i);
                o.setTextColor(o.getText().toString().equals(label) ? Theme.accent() : Theme.onDarkSecondary());
            }
            refreshGrid();
        });
        parent.addView(t);
    }

    private void refreshGrid() {
        GridLayout grid = (GridLayout) sourcePage.getTag();
        grid.removeAllViews();
        List<String> paths = listSource(currentTab);
        if (paths.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("usb".equals(currentTab) ? R.string.wp_empty_usb : R.string.wp_empty_local);
            empty.setTextColor(Theme.onDarkSecondary());
            empty.setTextSize(Theme.T_MAIN * Ui.scale);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.px(120), 0, 0);
            grid.addView(empty, new GridLayout.LayoutParams());
            return;
        }
        for (final String p : paths) {
            FrameLayout cell = new FrameLayout(this);
            ImageView iv = new ImageView(this);
            Bitmap bmp = decodeScaled(p, 420, 236);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(iv, new FrameLayout.LayoutParams(Ui.px(420), Ui.px(236)));
            if ("builtin".equals(currentTab) && WallpaperPairs.isPaired(p)) {
                TextView pair = new TextView(this);
                pair.setText("亮/暗自动");
                Design.label(pair, Design.T_MICRO, 0xFFF3F6FB);
                pair.setPadding(Ui.px(10), Ui.px(4), Ui.px(10), Ui.px(4));
                pair.setBackground(Design.roundRect(0xCC000000, Ui.px(14)));
                FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                plp.topMargin = Ui.px(10);
                plp.rightMargin = Ui.px(10);
                cell.addView(pair, plp);
            }
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.px(420), Ui.px(236));
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = Ui.px(420); glp.height = Ui.px(236);
            glp.setMargins(Ui.px(8), Ui.px(8), Ui.px(8), Ui.px(8));
            cell.setOnClickListener(v -> openCrop(p));
            grid.addView(cell, glp);
        }
    }

    private List<String> listSource(String tab) {
        List<String> out = new ArrayList<>();
        if ("builtin".equals(tab)) {
            try {
                for (String name : getAssets().list("wallpapers")) {
                    String path = "assets://wallpapers/" + name;
                    // 亮/暗成对只展示亮色代表图；实际应用时由 WallpaperLayer 按主题解析
                    String rep = WallpaperPairs.representative(path);
                    if (!out.contains(rep)) out.add(rep);
                }
            } catch (Throwable ignored) {}
        } else {
            File dir = "usb".equals(tab) ? usbDir() : Environment.getExternalStorageDirectory();
            scan(dir, out, 0);
        }
        return out;
    }

    private File usbDir() {
        for (File f : new File("/storage").listFiles() != null ? new File("/storage").listFiles() : new File[0]) {
            if (f.isDirectory() && f.canRead() && !f.getName().equals("emulated") && !f.getName().equals("self")) return f;
        }
        return new File("/storage/usb");
    }

    private void scan(File dir, List<String> out, int depth) {
        if (depth > 3 || out.size() > 60 || dir == null || !dir.canRead()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) scan(f, out, depth + 1);
            else {
                String n = f.getName().toLowerCase();
                if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")) out.add(f.getAbsolutePath());
            }
        }
    }

    private Bitmap decodeScaled(String path, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        decode(path, o);
        int s = 1;
        while (o.outWidth / s > w * 2 || o.outHeight / s > h * 2) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap b = decode(path, o2);
        return b;
    }

    private Bitmap decode(String path, BitmapFactory.Options o) {
        try {
            if (path.startsWith("assets://")) {
                return BitmapFactory.decodeStream(getAssets().open(path.substring("assets://".length())), null, o);
            }
            return BitmapFactory.decodeFile(path, o);
        } catch (Throwable t) {
            return null;
        }
    }

    // ================= 裁剪页 =================

    private void openCrop(String path) {
        Bitmap bmp = decodeScaled(path, 1920, 720);
        if (bmp == null) {
            Toast.makeText(this, R.string.toast_wallpaper_applied_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        pending = bmp;
        pendingPath = path;
        pendingType = "builtin".equals(currentTab) ? 0 : ("usb".equals(currentTab) ? 2 : 1);
        sourcePage.setVisibility(View.GONE);
        if (cropControls.getParent() == null) {
            addContentView(cropControls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
        cropControls.setVisibility(View.VISIBLE);
        cropPage.setVisibility(View.VISIBLE);
        cropPage.setBitmap(bmp);
    }

    /** 裁剪页底部控制条：取消 | 旋转 90° | 设为壁纸（1920:720 固定框） */
    private android.widget.LinearLayout cropControls;

    private android.widget.LinearLayout buildCropControls() {
        android.widget.LinearLayout bar = new android.widget.LinearLayout(this);
        bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        int pad = Ui.px(24);
        bar.setPadding(pad, pad, pad, pad);
        bar.setBackgroundColor(Color.argb(150, 8, 12, 22));
        bar.addView(btn("取消", v -> {
            cropControls.setVisibility(View.GONE);
            cropPage.setVisibility(View.GONE);
            sourcePage.setVisibility(View.VISIBLE);
        }));
        bar.addView(btn("旋转 90°", v -> cropPage.rotate90()));
        cropApplyBtn = btn("设为壁纸", v -> {
            if (DataHub.get().drivingLocked()) {
                Toast.makeText(this, R.string.toast_wallpaper_locked, Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap cropped = cropPage.crop();
            if (cropped != null) {
                cropControls.setVisibility(View.GONE);
                cropPage.setVisibility(View.GONE);
                openPreview(cropped);
            }
        });
        bar.addView(cropApplyBtn);
        return bar;
    }

    private TextView btn(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Theme.accent());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(Ui.px(72));
        int pad = Ui.px(24);
        t.setPadding(pad, 0, pad, 0);
        t.setOnClickListener(l);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.px(12), 0, 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** 裁剪页（1920:720 固定比例框，拖动/双指缩放/旋转 90°） */
    static final class CropView extends View {
        private Bitmap bmp;
        private float scale = 1f, tx, ty, lastX, lastY, dist0;
        private float rotation;

        CropView(android.content.Context c) { super(c); }

        void setBitmap(Bitmap b) {
            bmp = b; scale = 1f; tx = 0; ty = 0;
            invalidate();
        }

        void rotate90() {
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
        }

        private android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (bmp == null) return;
            int vw = getWidth(), vh = getHeight();
            canvas.drawColor(Color.BLACK);
            float frameH = vw * 720f / 1920f;
            float base = Math.max(vw / (float) bmp.getWidth(), frameH / (float) bmp.getHeight());
            canvas.clipRect(0, 0, vw, frameH); // 固定 1920:720 裁剪框
            float bw = bmp.getWidth() * base * scale, bh = bmp.getHeight() * base * scale;
            canvas.save();
            canvas.translate(vw / 2f + tx, frameH / 2f + ty);
            canvas.rotate(rotation);
            canvas.drawBitmap(bmp, -bw / 2f, -bh / 2f, p);
            canvas.restore();
            // 边框
            android.graphics.Paint border = new android.graphics.Paint();
            border.setColor(Theme.accent());
            border.setStyle(android.graphics.Paint.Style.STROKE);
            border.setStrokeWidth(Ui.px(3));
            canvas.drawRect(0, 0, vw, frameH, border);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = e.getX(); lastY = e.getY(); dist0 = 0;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (e.getPointerCount() >= 2) {
                        dist0 = spacing(e);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (e.getPointerCount() >= 2 && dist0 > 0) {
                        scale *= spacing(e) / dist0;
                        scale = Math.max(0.5f, Math.min(4f, scale));
                        dist0 = spacing(e);
                    } else {
                        tx += e.getX() - lastX;
                        ty += e.getY() - lastY;
                        lastX = e.getX(); lastY = e.getY();
                    }
                    invalidate();
                    return true;
                default: return true;
            }
        }

        private float spacing(MotionEvent e) {
            float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
            return (float) Math.sqrt(dx * dx + dy * dy);
        }
    }

    // ================= 预览 + 应用 =================

    private android.view.View rootView;

    private void openPreview(Bitmap cropped) {
        cropPage.setVisibility(View.GONE);
        if (cropControls != null) cropControls.setVisibility(View.GONE);
        // 透明根：透出下层桌面窗口，形成真实叠加预览
        if (rootView != null) rootView.setBackgroundColor(Color.TRANSPARENT);
        previewPage.setVisibility(View.VISIBLE);
        previewPage.setBackgroundColor(Color.TRANSPARENT);
        previewPage.removeAllViews();
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(cropped);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setAlpha(0.82f); // 半透明叠加：透出下层桌面卡片，所见即所得
        previewPage.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        TextView note = new TextView(this);
        note.setText("预览：叠加桌面实时效果");
        note.setTextColor(Theme.textSecondary());
        note.setTextSize(Theme.T_SUB * Ui.scale);
        previewPage.addView(note);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        btns.setPadding(0, Ui.px(16), Ui.px(24), Ui.px(24));
        previewPage.addView(btns, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        btns.addView(textBtn("重选", v -> {
            previewPage.setVisibility(View.GONE);
            if (rootView != null) rootView.setBackgroundColor(Color.BLACK);
            cropPage.setVisibility(View.VISIBLE);
            if (cropControls != null) cropControls.setVisibility(View.VISIBLE);
        }));
        previewApplyBtn = textBtn("应用", v -> apply(cropped));
        btns.addView(previewApplyBtn);
        refreshDrivingLock();
    }

    private TextView textBtn(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Theme.accent());
        t.setTextSize(Theme.T_MAIN * Ui.scale);
        int pad = Ui.px(24);
        t.setPadding(pad, pad, pad, pad);
        t.setOnClickListener(l);
        return t;
    }

    private void apply(Bitmap cropped) {
        if (DataHub.get().drivingLocked()) {
            Toast.makeText(this, R.string.toast_wallpaper_locked, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            storeDir.mkdirs();
            String name = "wp_" + System.currentTimeMillis() + ".jpg";
            File out = new File(storeDir, name);
            OutputStream os = new FileOutputStream(out);
            cropped.compress(Bitmap.CompressFormat.JPEG, 92, os);
            os.close();
            LauncherDb.get(this).insertWallpaper("自定义", out.getAbsolutePath(), out.getAbsolutePath(), pendingType);
            LauncherDb.get(this).setActiveWallpaper(out.getAbsolutePath(), out.getAbsolutePath(), pendingType);
            // 通知主页壁纸层（若在栈下）
            com.janeluo.launcher.data.EventCenter.sendEvent(com.janeluo.launcher.data.EventConstant.EVENT_WALLPAPER, out.getAbsolutePath());
            setResult(RESULT_OK);
            Toast.makeText(this, R.string.toast_wallpaper_applied, Toast.LENGTH_SHORT).show();
            finish();
        } catch (Throwable t) {
            Toast.makeText(this, R.string.toast_wallpaper_applied_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onBackPressed() {
        if (cropPage.getVisibility() == View.VISIBLE) {
            cropPage.setVisibility(View.GONE);
            if (cropControls != null) cropControls.setVisibility(View.GONE);
            sourcePage.setVisibility(View.VISIBLE);
        } else if (previewPage.getVisibility() == View.VISIBLE) {
            previewPage.setVisibility(View.GONE);
            cropPage.setVisibility(View.VISIBLE);
        } else {
            super.onBackPressed();
        }
    }

    @Override public int[] getAcceptIds() {
        return new int[]{com.janeluo.launcher.data.EventConstant.VEHICLE_CAR_SPEED};
    }

    @Override public void onReceive(com.janeluo.launcher.data.EventCenter.Event e) { refreshDrivingLock(); }

    /** 行驶锁：设为壁纸 / 应用 置灰（点击仍 Toast 提示） */
    private void refreshDrivingLock() {
        float alpha = DataHub.get().drivingLocked() ? 0.38f : 1f;
        if (cropApplyBtn != null) cropApplyBtn.setAlpha(alpha);
        if (previewApplyBtn != null) previewApplyBtn.setAlpha(alpha);
    }

    private android.content.BroadcastReceiver usbReceiver;

    /** 与 HomeActivity 一致：隐藏原车左侧 dock（SystemUI 导航栏窗口），保留顶部状态栏 */
    private void hideOriginalDock() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        } catch (Throwable ignored) {}
    }

    /** U 盘/媒体挂载监听（P4 来源自动刷新） */
    @Override protected void onResume() {
        super.onResume();
        hideOriginalDock();
        com.janeluo.launcher.data.EventCenter.register(this);
        refreshDrivingLock();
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
        com.janeluo.launcher.data.EventCenter.unregister(this);
        if (usbReceiver != null) {
            try { unregisterReceiver(usbReceiver); } catch (Throwable ignored) {}
            usbReceiver = null;
        }
    }
}
