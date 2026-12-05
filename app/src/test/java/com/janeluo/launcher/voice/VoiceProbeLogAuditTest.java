package com.janeluo.launcher.voice;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 全仓 VoiceProbe 调用审计（契约 v1.1 §10）。
 *
 * 目的：让"新加一处把用户原文拼进日志"必然失败，而不是靠人肉 grep。
 *
 * 机制：
 *  - 扫描 app/src/main/java 下所有 VoiceProbe.log/channel 调用，按调用表达式（归一化空白）算 SHA-1；
 *  - 与 app/src/test/resources/voiceprobe-allowlist.txt 比对：白名单外的新调用/被修改的调用直接失败；
 *  - 白名单里出现不再使用的条目也失败，防止残留绕过。
 *
 * 维护：确认新调用不含用户内容后，用
 *   python <repo>/tools/voiceprobe-allowlist.py
 * 重新生成（与 `--check` 校验同一份解析规则），并在评审里单独审视新增条目。
 */
public class VoiceProbeLogAuditTest {

    private static final String ALLOWLIST = "/voiceprobe-allowlist.txt";
    private static final int MIN_EXPECTED_CALLS = 150;

    private static File mainSourceRoot() {
        String rel = "src/main/java";
        File f = new File(rel);
        if (f.isDirectory()) return f;
        return new File("app/" + rel);
    }

    @Test public void everyVoiceProbeCallIsWhitelisted() throws Exception {
        File root = mainSourceRoot();
        assertTrue("找不到源码目录: " + root.getAbsolutePath(), root.isDirectory());

        List<Call> calls = scan(root);
        assertTrue("扫描到的 VoiceProbe 调用过少，解析器可能失效: " + calls.size(),
                calls.size() >= MIN_EXPECTED_CALLS);

        Set<String> allowed = loadAllowlist();
        assertTrue("白名单为空或未打包", allowed.size() >= MIN_EXPECTED_CALLS);

        Set<String> used = new HashSet<>();
        StringBuilder unexpected = new StringBuilder();
        for (Call c : calls) {
            used.add(c.hash);
            if (!allowed.contains(c.hash)) {
                unexpected.append('\n').append(c.where()).append("  ").append(c.preview());
            }
        }
        assertTrue("发现白名单外的 VoiceProbe 调用（可能把用户原文拼进了日志）："
                        + unexpected + "\n若确认安全，请重新生成 voiceprobe-allowlist.txt",
                unexpected.length() == 0);

        StringBuilder stale = new StringBuilder();
        for (String h : allowed) {
            if (!used.contains(h)) stale.append('\n').append(h);
        }
        assertTrue("白名单存在失效条目（调用已删除或改写），请重新生成："
                + stale, stale.length() == 0);
    }

    /**
     * 负向回归：在临时源码树里注入一处“原文进日志”，审计必须把它判为白名单外。
     * 不依赖人工验证，防止审计器本身退化成空跑。
     */
    @Test public void injectedLeakInTempTreeIsCaught() throws Exception {
        File tmp = Files.createTempDirectory("vp-audit").toFile();
        try {
            File pkg = new File(tmp, "com/demo");
            assertTrue(pkg.mkdirs());
            String code = "package com.demo;\n"
                    + "import com.janeluo.launcher.voice.VoiceProbe;\n"
                    + "public class Leak {\n"
                    + "  void f(String text) { VoiceProbe.log(\"ASR\", \"leak \" + text); }\n"
                    + "}\n";
            Files.write(new File(pkg, "Leak.java").toPath(), code.getBytes(StandardCharsets.UTF_8));

            List<Call> found = scan(tmp);
            assertEquals("应恰好扫描到一处注入调用", 1, found.size());
            assertFalse("注入的原文日志必须被判为白名单外",
                    loadAllowlist().contains(found.get(0).hash));
        } finally {
            deleteRecursively(tmp);
        }
    }

    // ---------------- 扫描 ----------------

    private static List<Call> scan(File root) throws Exception {
        List<Call> out = new ArrayList<>();
        collect(root, root, out);
        return out;
    }

    private static void deleteRecursively(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static final class Call {
        final String path;
        final int line;
        final String normalized;
        final String hash;

        Call(String path, int line, String normalized) throws Exception {
            this.path = path;
            this.line = line;
            this.normalized = normalized;
            this.hash = sha1(normalized);
        }

        String where() { return path + ":" + line; }

        String preview() {
            return normalized.length() > 180 ? normalized.substring(0, 180) + "…" : normalized;
        }
    }

    private static void collect(File root, File dir, List<Call> out) throws Exception {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().equals("build")) collect(root, f, out);
                continue;
            }
            if (!f.getName().endsWith(".java")) continue;
            String src = read(f);
            int idx = 0;
            while (true) {
                int hit = src.indexOf("VoiceProbe.", idx);
                if (hit < 0) break;
                String method = null;
                int callStart = -1;
                if (src.startsWith("VoiceProbe.log", hit)) {
                    method = "log";
                    callStart = hit + "VoiceProbe.log".length();
                } else if (src.startsWith("VoiceProbe.channel", hit)) {
                    method = "channel";
                    callStart = hit + "VoiceProbe.channel".length();
                }
                if (method == null) {
                    idx = hit + 1;
                    continue;
                }
                int open = src.indexOf('(', callStart);
                if (open < 0) break;
                int end = matchParen(src, open);
                if (end < 0) break;
                String call = src.substring(hit, end + 1);
                String normalized = call.replaceAll("\\s+", " ").trim();
                int line = countLines(src, hit);
                String rel = root.toURI().relativize(f.toURI()).getPath();
                out.add(new Call(rel, line, normalized));
                idx = end + 1;
            }
        }
    }

    /** 从 '(' 开始找到匹配的 ')'，跳过字符串/字符/注释。 */
    private static int matchParen(String s, int open) {
        int depth = 0;
        int i = open;
        int n = s.length();
        boolean inStr = false, inChar = false, inLine = false, inBlock = false;
        while (i < n) {
            char c = s.charAt(i);
            char nx = i + 1 < n ? s.charAt(i + 1) : '\0';
            if (inLine) {
                if (c == '\n') inLine = false;
                i++;
                continue;
            }
            if (inBlock) {
                if (c == '*' && nx == '/') { inBlock = false; i += 2; continue; }
                i++;
                continue;
            }
            if (inStr) {
                if (c == '\\') { i += 2; continue; }
                if (c == '"') inStr = false;
                i++;
                continue;
            }
            if (inChar) {
                if (c == '\\') { i += 2; continue; }
                if (c == '\'') inChar = false;
                i++;
                continue;
            }
            if (c == '/' && nx == '/') { inLine = true; i += 2; continue; }
            if (c == '/' && nx == '*') { inBlock = true; i += 2; continue; }
            if (c == '"') { inStr = true; i++; continue; }
            if (c == '\'') { inChar = true; i++; continue; }
            if (c == '(') depth++;
            if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
            i++;
        }
        return -1;
    }

    private static int countLines(String s, int end) {
        int n = 1;
        for (int i = 0; i < end; i++) if (s.charAt(i) == '\n') n++;
        return n;
    }

    private static String read(File f) throws Exception {
        StringBuilder sb = new StringBuilder((int) f.length());
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private static Set<String> loadAllowlist() throws Exception {
        Set<String> out = new LinkedHashSet<>();
        java.io.InputStream in = VoiceProbeLogAuditTest.class.getResourceAsStream(ALLOWLIST);
        assertTrue("缺少白名单资源 " + ALLOWLIST, in != null);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                out.add(tab < 0 ? line : line.substring(0, tab));
            }
        }
        return out;
    }

    private static String sha1(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
