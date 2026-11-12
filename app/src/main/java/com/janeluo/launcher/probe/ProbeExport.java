package com.janeluo.launcher.probe;

import android.content.Context;
import android.os.Environment;

import com.janeluo.launcher.util.L;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 探针报告落盘：优先 /sdcard/Download/H6Probe（可直接 adb pull / 文件管理器查看），
 * 无存储权限时自动退回应用外部目录，不弹运行时授权（行车场景尽量少打断）。
 */
public final class ProbeExport {
    public static final class Result {
        public final File dir;
        public final File txt;
        public final File json;
        public final String error;

        Result(File dir, File txt, File json, String error) {
            this.dir = dir;
            this.txt = txt;
            this.json = json;
            this.error = error;
        }

        public boolean ok() { return error == null; }
    }

    public static Result exportAll(Context ctx) {
        ProbeReport.Report report;
        try {
            report = ProbeReport.capture(ctx);
        } catch (Throwable t) {
            L.e("probe export capture", t);
            return new Result(null, null, null, "采集失败: " + t);
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date(report.generatedAt));
        File dir = chooseDir(ctx);
        if (dir == null) {
            return new Result(null, null, null, "没有可写目录");
        }
        File txt = new File(dir, "probe_" + stamp + ".txt");
        File json = new File(dir, "probe_" + stamp + ".json");
        try {
            write(new File(dir, "latest.txt"), report.toText());
            write(new File(dir, "latest.json"), report.toJson());
            write(txt, report.toText());
            write(json, report.toJson());
            L.i("probe exported -> " + dir.getAbsolutePath());
            return new Result(dir, txt, json, null);
        } catch (Throwable t) {
            L.e("probe export write", t);
            // 公共目录写失败（权限/只读挂载）时退回应用外部目录再试一次
            File fallback = ctx.getExternalFilesDir("probe");
            if (fallback != null && !fallback.equals(dir)) {
                try {
                    if (!fallback.exists()) fallback.mkdirs();
                    File txt2 = new File(fallback, "probe_" + stamp + ".txt");
                    File json2 = new File(fallback, "probe_" + stamp + ".json");
                    write(new File(fallback, "latest.txt"), report.toText());
                    write(new File(fallback, "latest.json"), report.toJson());
                    write(txt2, report.toText());
                    write(json2, report.toJson());
                    return new Result(fallback, txt2, json2, null);
                } catch (Throwable e2) {
                    L.e("probe export fallback", e2);
                    return new Result(fallback, null, null, "写入失败: " + e2);
                }
            }
            return new Result(dir, null, null, "写入失败: " + t);
        }
    }

    private static File chooseDir(Context ctx) {
        try {
            File downloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            if (downloads != null) {
                File dir = new File(downloads, "H6Probe");
                if (dir.exists() || dir.mkdirs()) {
                    File probe = new File(dir, ".write_test");
                    try {
                        if (probe.exists() || probe.createNewFile()) {
                            //noinspection ResultOfMethodCallIgnored
                            probe.delete();
                            return dir;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        File ext = ctx.getExternalFilesDir("probe");
        if (ext != null && (ext.exists() || ext.mkdirs())) return ext;
        return ctx.getFilesDir();
    }

    private static void write(File f, String content) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(content);
        }
    }

    private ProbeExport() {}
}
