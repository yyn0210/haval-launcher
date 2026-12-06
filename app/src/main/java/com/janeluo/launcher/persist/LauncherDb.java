package com.janeluo.launcher.persist;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.janeluo.launcher.util.L;

import java.util.ArrayList;
import java.util.List;

/**
 * 持久化（SQLiteOpenHelper 同构 favorites/壁纸两表语义，brief「决定」）：
 * - favorites：布局表（_id/screen/cellX/cellY/spanX/spanY/itemType/widgetType/sizeMode/title/intent/icon/del）
 * - wallpapers + active_wallpaper：壁纸两表（thememanager 同构）
 * - settings：KV（当前页/演示模式外的杂项）
 */
public final class LauncherDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "h6_launcher.db";
    private static final int VERSION = 1;

    public static final String T_FAVORITES = "favorites";
    public static final String T_WALLPAPERS = "wallpapers";
    public static final String T_ACTIVE_WALLPAPER = "active_wallpaper";
    public static final String T_SETTINGS = "settings";

    private static LauncherDb sInstance;

    public static LauncherDb get(Context ctx) {
        if (sInstance == null) sInstance = new LauncherDb(ctx.getApplicationContext());
        return sInstance;
    }

    private LauncherDb(Context c) { super(c, DB_NAME, null, VERSION); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + T_FAVORITES + "(" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "screen INTEGER DEFAULT 0," +
                "cellX INTEGER DEFAULT 0, cellY INTEGER DEFAULT 0," +
                "spanX INTEGER DEFAULT 2, spanY INTEGER DEFAULT 1," +
                "itemType INTEGER DEFAULT 0," +   // 0=小组件 1=应用快捷
                "widgetType INTEGER DEFAULT 0," +
                "sizeMode INTEGER DEFAULT 0," +
                "title TEXT, intent TEXT, icon BLOB," +
                "del INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE " + T_WALLPAPERS + "(" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT, path TEXT, previewPath TEXT," +
                "type INTEGER DEFAULT 0," +       // 0=内置 1=本地 2=U盘
                "source INTEGER DEFAULT 0," +
                "del INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE " + T_ACTIVE_WALLPAPER + "(" +
                "screenId INTEGER PRIMARY KEY," +
                "path TEXT, previewPath TEXT, type INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE " + T_SETTINGS + "(" +
                "key TEXT PRIMARY KEY, value TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        // v1 首版，无迁移
    }

    // ================= favorites =================

    public List<Favorite> loadFavorites() {
        List<Favorite> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(T_FAVORITES, null, "del=0", null, null, null, "_id");
        while (c != null && c.moveToNext()) out.add(Favorite.from(c));
        if (c != null) c.close();
        return out;
    }

    public long insertFavorite(Favorite f) {
        SQLiteDatabase db = getWritableDatabase();
        long id = db.insert(T_FAVORITES, null, f.toValues());
        // 回填新行 id：调用方常在 insert 后立即用同一 Favorite 创建组件/拼按实例 id 的设置键
        // （如 QuickTilesWidget quick_tiles.visible.<id>），不回填会以 id=0 写入、重启后读不到。
        // 失败时 SQLiteDatabase.insert 返回 -1，保持原值不动。favorites 为全局表，此回填为共享路径，
        // 对其它组件仅是把内存 id 与库中 _id 对齐，不改变落库内容。
        if (id != -1 && f.id != id) f.id = id;
        return id;
    }

    public int updateFavorite(Favorite f) {
        SQLiteDatabase db = getWritableDatabase();
        return db.update(T_FAVORITES, f.toValues(), "_id=?", new String[]{String.valueOf(f.id)});
    }

    /**
     * 撤销删除：按原 _id 写回，让按实例 id 拼的 settings key（如 quick_tiles.visible.&lt;id&gt;）继续命中。
     * 原行若仍以软删（del=1）存在，update 会连字段和 del 一起复位；行已被 clearFavorites 清掉时
     * 按原 _id 重新 insert（AUTOINCREMENT 不复用旧 id，不会与现存卡片冲突）。
     * 失败返回 -1，调用方可据此判断撤销未落库。
     */
    public long restoreFavorite(Favorite f) {
        if (f.id <= 0) return insertFavorite(f);
        if (updateFavorite(f) > 0) return f.id;
        return insertFavorite(f);
    }

    public void deleteFavorite(long id) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("del", 1);
        db.update(T_FAVORITES, cv, "_id=?", new String[]{String.valueOf(id)});
    }

    public void clearFavorites() {
        getWritableDatabase().delete(T_FAVORITES, null, null);
    }

    public int maxScreen() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT MAX(screen) FROM " + T_FAVORITES + " WHERE del=0", null);
        int max = 0;
        if (c != null && c.moveToFirst()) max = c.getInt(0);
        if (c != null) c.close();
        return max;
    }

    // ================= 壁纸 =================

    public List<Favorite> loadWallpapers() {
        List<Favorite> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query(T_WALLPAPERS, null, "del=0", null, null, null, "_id");
        while (c != null && c.moveToNext()) out.add(Favorite.fromWallpaper(c));
        if (c != null) c.close();
        return out;
    }

    public long insertWallpaper(String title, String path, String previewPath, int type) {
        ContentValues cv = new ContentValues();
        cv.put("title", title); cv.put("path", path); cv.put("previewPath", previewPath);
        cv.put("type", type); cv.put("source", 0); cv.put("del", 0);
        return getWritableDatabase().insert(T_WALLPAPERS, null, cv);
    }

    public void setActiveWallpaper(String path, String previewPath, int type) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("screenId", 0); cv.put("path", path); cv.put("previewPath", previewPath); cv.put("type", type);
        db.replace(T_ACTIVE_WALLPAPER, null, cv);
    }

    public String activeWallpaperPath() {
        Cursor c = getReadableDatabase().query(T_ACTIVE_WALLPAPER, new String[]{"path"}, "screenId=0", null, null, null, null);
        String p = null;
        if (c != null && c.moveToFirst()) p = c.getString(0);
        if (c != null) c.close();
        return p;
    }

    public String activeWallpaperPreview() {
        Cursor c = getReadableDatabase().query(T_ACTIVE_WALLPAPER, new String[]{"previewPath"}, "screenId=0", null, null, null, null);
        String p = null;
        if (c != null && c.moveToFirst()) p = c.getString(0);
        if (c != null) c.close();
        return p;
    }

    // ================= settings KV =================

    public void putSetting(String key, String value) {
        ContentValues cv = new ContentValues();
        cv.put("key", key); cv.put("value", value);
        getWritableDatabase().replace(T_SETTINGS, null, cv);
    }

    public String getSetting(String key, String def) {
        Cursor c = getReadableDatabase().query(T_SETTINGS, new String[]{"value"}, "key=?", new String[]{key}, null, null, null);
        String v = def;
        if (c != null && c.moveToFirst()) v = c.getString(0);
        if (c != null) c.close();
        return v;
    }

    /** 布局记录 */
    public static final class Favorite {
        public long id;
        public int screen, cellX, cellY, spanX, spanY;
        public int itemType;
        public int widgetType, sizeMode;
        public String title, intent;
        public byte[] icon;

        public ContentValues toValues() {
            ContentValues cv = new ContentValues();
            if (id > 0) cv.put("_id", id);
            cv.put("screen", screen); cv.put("cellX", cellX); cv.put("cellY", cellY);
            cv.put("spanX", spanX); cv.put("spanY", spanY);
            cv.put("itemType", itemType); cv.put("widgetType", widgetType); cv.put("sizeMode", sizeMode);
            cv.put("title", title); cv.put("intent", intent);
            if (icon != null) cv.put("icon", icon);
            cv.put("del", 0);
            return cv;
        }

        static Favorite from(Cursor c) {
            Favorite f = new Favorite();
            f.id = c.getLong(c.getColumnIndexOrThrow("_id"));
            f.screen = c.getInt(c.getColumnIndexOrThrow("screen"));
            f.cellX = c.getInt(c.getColumnIndexOrThrow("cellX"));
            f.cellY = c.getInt(c.getColumnIndexOrThrow("cellY"));
            f.spanX = c.getInt(c.getColumnIndexOrThrow("spanX"));
            f.spanY = c.getInt(c.getColumnIndexOrThrow("spanY"));
            f.itemType = c.getInt(c.getColumnIndexOrThrow("itemType"));
            f.widgetType = c.getInt(c.getColumnIndexOrThrow("widgetType"));
            f.sizeMode = c.getInt(c.getColumnIndexOrThrow("sizeMode"));
            f.title = c.getString(c.getColumnIndexOrThrow("title"));
            f.intent = c.getString(c.getColumnIndexOrThrow("intent"));
            f.icon = c.getBlob(c.getColumnIndexOrThrow("icon"));
            return f;
        }

        static Favorite fromWallpaper(Cursor c) {
            Favorite f = new Favorite();
            f.id = c.getLong(c.getColumnIndexOrThrow("_id"));
            f.title = c.getString(c.getColumnIndexOrThrow("title"));
            f.intent = c.getString(c.getColumnIndexOrThrow("path"));
            return f;
        }

        public Favorite copy() {
            Favorite n = new Favorite();
            n.screen = screen; n.cellX = cellX; n.cellY = cellY; n.spanX = spanX; n.spanY = spanY;
            n.itemType = itemType; n.widgetType = widgetType; n.sizeMode = sizeMode;
            n.title = title; n.intent = intent; n.icon = icon;
            return n;
        }
    }

}
