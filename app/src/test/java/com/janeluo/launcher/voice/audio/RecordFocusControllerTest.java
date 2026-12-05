package com.janeluo.launcher.voice.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.AudioManager;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
        AtomicInteger result = new AtomicInteger(-1);

        Thread grantThread = new Thread(() -> {
            int req = c.begin();
            requested.countDown();
            try { allowGrant.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            // 模拟 AudioService 在 cancel 之后才返回 grant
            result.set(c.onGrant(req, true, abandoner).ordinal());
        });
        grantThread.start();
        assertTrue(requested.await(2, TimeUnit.SECONDS));

        c.release(abandoner);      // 用户 cancel，此时 grant 还没回来
        allowGrant.countDown();
        grantThread.join(2000);

        assertEquals("迟到的 grant 必须是 STALE",
                RecordFocusController.GrantResult.STALE.ordinal(), result.get());
        assertFalse(c.holds());
        assertEquals("迟到的 grant 必须 abandon 一次", 1, abandoned.get());
    }

    /** 正常持有后 cancel：abandon 一次，重复 cancel 不再 release。 */
    @Test public void releaseAfterGrantIsIdempotent() {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        int req = c.begin();
        assertEquals(RecordFocusController.GrantResult.HELD, c.onGrant(req, true, abandoner));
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
        assertEquals(RecordFocusController.GrantResult.STALE,
                c.onGrant(first, true, abandoner));

        int second = c.begin();
        assertEquals(RecordFocusController.GrantResult.HELD,
                c.onGrant(second, true, abandoner));
        assertEquals("只有迟到的旧 grant 被放弃一次", 1, abandoned.get());
    }

    @Test public void newerRequestInvalidatesOlderGrant() {
        RecordFocusController c = new RecordFocusController();
        AtomicInteger abandoned = new AtomicInteger();
        RecordFocusController.Abandoner abandoner = abandoned::incrementAndGet;
        int first = c.begin();
        int second = c.begin();
        assertEquals(RecordFocusController.GrantResult.STALE,
                c.onGrant(first, true, abandoner));
        assertEquals(RecordFocusController.GrantResult.HELD,
                c.onGrant(second, true, abandoner));
        assertEquals(1, abandoned.get());
    }

    /** 旧请求晚于新请求返回：不得清掉新请求的焦点。 */
    @Test public void oldGrantReturningAfterNewRequestKeepsNewFocus() throws Exception {
        FakePort port = new FakePort(true);
        AudioFocusHelper helper = new AudioFocusHelper(port);

        Thread oldReq = new Thread(helper::requestRecordFocus);
        oldReq.start();
        assertTrue(port.oldEntered.await(2, TimeUnit.SECONDS));

        // 新请求在旧请求仍阻塞时拿到焦点
        Thread newReq = new Thread(helper::requestRecordFocus);
        newReq.start();
        newReq.join(2000);
        assertTrue("新请求应持有焦点", helper.recordFocusHeld());

        port.allowOld.countDown(); // 旧请求现在才返回 granted
        oldReq.join(2000);

        assertTrue("旧 grant 不得清掉新焦点", helper.recordFocusHeld());
        assertEquals("旧请求必须用自身 listener abandon 一次", 1, port.abandoned.size());
        assertEquals("abandon 的应是旧请求的 listener", port.listeners.get(0), port.abandoned.get(0));

        helper.releaseRecordFocus();
        assertFalse(helper.recordFocusHeld());
        assertEquals("释放新请求再 abandon 一次", 2, port.abandoned.size());
        assertEquals(port.listeners.get(1), port.abandoned.get(1));
    }

    /** 旧请求晚归且 denied：不 abandon、也不能清掉新焦点。 */
    @Test public void oldDeniedReturningAfterNewRequestKeepsNewFocus() throws Exception {
        FakePort port = new FakePort(false);
        AudioFocusHelper helper = new AudioFocusHelper(port);

        Thread oldReq = new Thread(helper::requestRecordFocus);
        oldReq.start();
        assertTrue(port.oldEntered.await(2, TimeUnit.SECONDS));

        Thread newReq = new Thread(helper::requestRecordFocus);
        newReq.start();
        newReq.join(2000);
        assertTrue(helper.recordFocusHeld());

        port.allowOld.countDown();
        oldReq.join(2000);

        assertTrue("旧 denied 不得清掉新焦点", helper.recordFocusHeld());
        assertTrue("旧 denied 不需要 abandon", port.abandoned.isEmpty());

        helper.releaseRecordFocus();
        assertEquals(1, port.abandoned.size());
        assertEquals(port.listeners.get(1), port.abandoned.get(0));
    }

    private static final class FakePort implements AudioFocusHelper.RecordFocusPort {
        final CountDownLatch oldEntered = new CountDownLatch(1);
        final CountDownLatch allowOld = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final List<AudioManager.OnAudioFocusChangeListener> listeners = new ArrayList<>();
        final List<AudioManager.OnAudioFocusChangeListener> abandoned = new ArrayList<>();
        private final boolean oldGranted;

        FakePort(boolean oldGranted) {
            this.oldGranted = oldGranted;
        }

        @Override public int request(AudioManager.OnAudioFocusChangeListener l) {
            int index = calls.getAndIncrement();
            synchronized (listeners) { listeners.add(l); }
            if (index == 0) {
                oldEntered.countDown();
                try { allowOld.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return oldGranted ? AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                        : AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            }
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }

        @Override public void abandon(AudioManager.OnAudioFocusChangeListener l) {
            synchronized (abandoned) { abandoned.add(l); }
        }
    }
}
