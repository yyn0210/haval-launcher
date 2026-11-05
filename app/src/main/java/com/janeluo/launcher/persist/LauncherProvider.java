package com.janeluo.launcher.persist;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

/**
 * 布局/壁纸跨进程 Provider（authority com.janeluo.launcher.settings，同构原包 LauncherProvider 语义）。
 * 路径：favorites / wallpapers / active_wallpaper / settings
 */
public class LauncherProvider extends ContentProvider {
    public static final String AUTHORITY = "com.janeluo.launcher.settings";
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);
    private static final int U_FAVORITES = 1, U_WALLPAPERS = 2, U_ACTIVE = 3, U_SETTINGS = 4;

    static {
        MATCHER.addURI(AUTHORITY, LauncherDb.T_FAVORITES, U_FAVORITES);
        MATCHER.addURI(AUTHORITY, LauncherDb.T_WALLPAPERS, U_WALLPAPERS);
        MATCHER.addURI(AUTHORITY, LauncherDb.T_ACTIVE_WALLPAPER, U_ACTIVE);
        MATCHER.addURI(AUTHORITY, LauncherDb.T_SETTINGS, U_SETTINGS);
    }

    private LauncherDb db;

    @Override public boolean onCreate() {
        db = LauncherDb.get(getContext());
        return db != null;
    }

    private String table(Uri uri) {
        switch (MATCHER.match(uri)) {
            case U_FAVORITES: return LauncherDb.T_FAVORITES;
            case U_WALLPAPERS: return LauncherDb.T_WALLPAPERS;
            case U_ACTIVE: return LauncherDb.T_ACTIVE_WALLPAPER;
            case U_SETTINGS: return LauncherDb.T_SETTINGS;
            default: throw new IllegalArgumentException("unknown uri " + uri);
        }
    }

    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        return db.getReadableDatabase().query(table(uri), proj, sel, args, null, null, sort);
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.dir/vnd.janeluo.launcher." + table(uri); }

    @Override public Uri insert(Uri uri, ContentValues values) {
        long id = db.getWritableDatabase().insert(table(uri), null, values);
        getContext().getContentResolver().notifyChange(uri, null);
        return uri.buildUpon().appendPath(String.valueOf(id)).build();
    }

    @Override public int delete(Uri uri, String sel, String[] args) {
        int n = db.getWritableDatabase().delete(table(uri), sel, args);
        getContext().getContentResolver().notifyChange(uri, null);
        return n;
    }

    @Override public int update(Uri uri, ContentValues values, String sel, String[] args) {
        int n = db.getWritableDatabase().update(table(uri), values, sel, args);
        getContext().getContentResolver().notifyChange(uri, null);
        return n;
    }
}
