package com.janeluo.launcher.voice;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码级回归：VoiceAssistant 的降级路径与常用日志不允许出现用户原文。
 *
 * 这是唯一能覆盖 Android 类（无法在 JVM 单测里 new）的可行方式：
 * 锁住调用形态，防止以后又把 text 拼进 VoiceProbe.log。
 */
public class VoiceAssistantPrivacyTest {

    private static File source() {
        String rel = "src/main/java/com/janeluo/launcher/voice/VoiceAssistant.java";
        File f = new File(rel);
        if (!f.isFile()) f = new File("app/" + rel);
        return f;
    }

    private static String read() throws Exception {
        File f = source();
        assertTrue("找不到 VoiceAssistant.java: " + f.getAbsolutePath(), f.isFile());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test public void degradationLogUsesLengthNotText() throws Exception {
        String src = read();
        assertTrue("降级日志应只记长度",
                src.contains("degraded=fastpath \" + LogPrivacy.textHint(\"partial\", partial)"));
        assertFalse("不得把 partial 原文写进日志",
                src.contains("\"降级=本地快表 接管: \" + partial"));
    }

    @Test public void userAndAssistantLogsUseLength() throws Exception {
        String src = read();
        assertTrue(src.contains("LogPrivacy.textHint(\"用户\", text)"));
        assertTrue(src.contains("LogPrivacy.textHint(\"助手\", text)"));
        assertTrue(src.contains("LogPrivacy.textHint(\"建议词\", text)"));
        assertFalse(src.contains("\"用户: \" + text"));
        assertFalse(src.contains("\"助手: \" + text"));
        assertFalse(src.contains("\"建议词: \" + text"));
    }
}
