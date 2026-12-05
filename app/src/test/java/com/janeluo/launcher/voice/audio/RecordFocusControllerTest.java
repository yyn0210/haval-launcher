package com.janeluo.launcher.voice.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** F9：grant 与 cancel 任意交错都不能把焦点留在手里。 */
public class RecordFocusControllerTest {

    /** 关键交错：grant 在 cancel 之后才返回。 */
    @Test public void grantReturningAfterCancelIsAbandoned() throws Exception {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        CountDownLatch requested = new CountDownLatch(1);
        CountDownLatch allowGrant = new CountDownLatch(1);
        AtomicBoolean held = new AtomicBoolean(true);

        Thread grantThread = new Thread(() -> {
            int req = c.begin();
            requested.countDown();
            try { allowGrant.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            // 模拟 AudioService 在 cancel 之后才返回 grant
            held.set(c.onGrant(req, true, abandoner));
        });
        grantThread.start();
        assertTrue(requested.await(2, TimeUnit.SECONDS));

        c.release(abandoner);      // 用户 cancel，此时 grant 还没回来
        allowGrant.countDown();
        grantThread.join(2000);

        assertFalse("迟到的 grant 不能留下焦点", held.get());
        assertFalse(c.holds());
        assertEquals("迟到的 grant 必须 abandon 一次", 1, abandoned.get());
    }

    /** 正常持有后 cancel：abandon 一次，重复 cancel 不再 release。 */
    @Test public void releaseAfterGrantIsIdempotent() {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        int req = c.begin();
        assertTrue(c.onGrant(req, true, abandoner));
        assertTrue(c.release(abandoner));
        assertFalse(c.release(abandoner));
        assertEquals(1, abandoned.get());
    }

    @Test public void cancelBeforeGrantThenNextStartCanAcquire() {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        int first = c.begin();
        c.release(abandoner);
        assertFalse(c.onGrant(first, true, abandoner));

        int second = c.begin();
        assertTrue(c.onGrant(second, true, abandoner));
        assertEquals("只有迟到的旧 grant 被放弃一次", 1, abandoned.get());
    }

    @Test public void newerRequestInvalidatesOlderGrant() {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        int first = c.begin();
        int second = c.begin();
        assertFalse(c.onGrant(first, true, abandoner));
        assertTrue(c.onGrant(second, true, abandoner));
        assertEquals(1, abandoned.get());
    }
}
