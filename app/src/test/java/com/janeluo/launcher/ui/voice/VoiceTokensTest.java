package com.janeluo.launcher.ui.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 设计基线 §6 的几何契约：没有设备时至少锁住「卡片右对齐、固定尺寸、视觉/热区」，
 * 防止后续改动把三形态位置/尺寸带偏。真正的像素级视觉回归仍需真机/模拟器。
 */
public class VoiceTokensTest {

    @Test public void cardIsFixedAndCentered() {
        assertEquals(720, VoiceTokens.CARD_W);
        assertEquals(512, VoiceTokens.CARD_H);
        assertEquals(600, VoiceTokens.CARD_X);
        assertEquals(600, VoiceTokens.cardX(1920, VoiceTokens.CARD_W));
        assertEquals(300, VoiceTokens.cardX(1320, VoiceTokens.CARD_W));
        assertEquals("窄屏不能为负", 0, VoiceTokens.cardX(640, VoiceTokens.CARD_W));
        assertEquals(104, VoiceTokens.CARD_Y);
    }

    @Test public void visualIs52ButTouchIs56() {
        assertEquals(52, VoiceTokens.CLOSE_SIZE);
        assertEquals(52, VoiceTokens.EXPAND_SIZE);
        assertEquals(56, VoiceTokens.TOUCH_MIN);
        assertTrue("热区必须大于视觉尺寸", VoiceTokens.TOUCH_MIN > VoiceTokens.CLOSE_SIZE);
        assertTrue(VoiceTokens.CHIP_H >= 56);
    }

    @Test public void coreSizesMatchDesign() {
        assertEquals(28, VoiceTokens.CORE_CAPSULE);
        assertEquals(36, VoiceTokens.CORE_HEADER);
        assertEquals(168, VoiceTokens.CORE_FULL);
        assertEquals(656, VoiceTokens.CONTENT_W);
        assertEquals(52, VoiceTokens.CAPSULE_H);
    }
}
