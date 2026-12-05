package com.janeluo.launcher.voice.audio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** F9：cancel 释放 focus 必须幂等，且不能误伤新一代。 */
public class FocusOwnershipTest {

    @Test public void cancelReleasesOwnFocusOnce() {
        FocusOwnership f = new FocusOwnership();
        f.acquire(1);
        assertTrue(f.releaseIfOwned(1));   // cancel 释放
        assertFalse(f.releaseIfOwned(1));  // 重复 cancel 不再释放
        assertFalse(f.ownedBy(1));
    }

    @Test public void nextStartCanAcquireAgain() {
        FocusOwnership f = new FocusOwnership();
        f.acquire(1);
        assertTrue(f.releaseIfOwned(1));
        f.acquire(2);
        assertTrue(f.ownedBy(2));
        assertTrue(f.releaseIfOwned(2));
    }

    @Test public void oldGenerationCannotReleaseNewFocus() {
        FocusOwnership f = new FocusOwnership();
        f.acquire(1);
        f.releaseIfOwned(1); // 旧代 cancel
        f.acquire(2);        // 新会话拿到焦点
        assertFalse("旧线程退出不得释放新会话焦点", f.releaseIfOwned(1));
        assertTrue(f.ownedBy(2));
    }
}
