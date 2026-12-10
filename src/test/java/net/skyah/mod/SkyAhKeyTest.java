package net.skyah.mod;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyAhKeyTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final long EVENING = ZonedDateTime.of(2026, 10, 12, 21, 45, 0, 0, BERLIN).toInstant().toEpochMilli();
    private static final long MIN = 60_000L;

    @Test
    void untilTextUsesThePlayersClock() {
        assertEquals("21:45", SkyAhKey.untilText(EVENING, BERLIN, Locale.GERMANY));
        assertEquals("15:45", SkyAhKey.untilText(EVENING, ZoneId.of("America/New_York"), Locale.GERMANY));
        assertEquals("9:45 PM", SkyAhKey.untilText(EVENING, BERLIN, Locale.US).replace(' ', ' '));
    }

    @Test
    void windowTextNamesAnyLength() {
        assertEquals("2 hours", SkyAhKey.windowText(120 * MIN));
        assertEquals("1 hour", SkyAhKey.windowText(60 * MIN));
        assertEquals("90 minutes", SkyAhKey.windowText(90 * MIN));
        assertEquals("1 minute", SkyAhKey.windowText(30_000L));
    }

    @Test
    void warningScalesWithShortWindows() {
        assertEquals(10 * MIN, SkyAhKey.warnMs(0L));
        assertEquals(10 * MIN, SkyAhKey.warnMs(120 * MIN));
        assertEquals(10 * MIN, SkyAhKey.warnMs(24 * 60 * MIN));
        assertEquals(5 * MIN, SkyAhKey.warnMs(20 * MIN));
    }

    @Test
    void renewalIsAnyLaterEnd() {
        long now = EVENING;
        assertTrue(SkyAhKey.isRenewal(now - 5 * MIN, now + 120 * MIN));   // after it ran out
        assertTrue(SkyAhKey.isRenewal(now + 50 * MIN, now + 120 * MIN));  // renewed early
        assertTrue(SkyAhKey.isRenewal(now + 2 * MIN, now + 30 * MIN));    // short window
        assertFalse(SkyAhKey.isRenewal(0L, now + 120 * MIN));             // first state after connect
        assertFalse(SkyAhKey.isRenewal(now + 60 * MIN, now + 60 * MIN));  // same window again
        assertFalse(SkyAhKey.isRenewal(now + 60 * MIN, Long.MAX_VALUE));  // made permanent
        assertFalse(SkyAhKey.isRenewal(now + 60 * MIN, 0L));              // key gone
    }

    @Test
    void tipTakesTheServerWindow() {
        assertTrue(SkyAhKey.activateTip().contains("unlocks deals for a limited time."));
        SkyAhKey.update("{\"type\":\"key\",\"active_until_ms\":" + EVENING + ",\"window_s\":10800}");
        assertTrue(SkyAhKey.activateTip().contains("unlocks deals for 3 hours."));
        SkyAhKey.update("{\"type\":\"key\",\"active_until_ms\":" + EVENING + "}");
        assertTrue(SkyAhKey.activateTip().contains("unlocks deals for 3 hours."));
        SkyAhKey.reset();
    }

    @Test
    void focusActionRechecksOrRetriesWithCooldown() {
        long now = 100_000L;
        // No key -> never acts.
        assertEquals(SkyAhKey.FocusAction.NONE,
                SkyAhKey.focusAction(now, 0L, false, false, 4402, 4402, false));
        // Inactive key on open free socket -> probe server immediately.
        assertEquals(SkyAhKey.FocusAction.PROBE_KEY,
                SkyAhKey.focusAction(now, 0L, true, true, 4402, 4402, false));
        // Inactive key or free-closed in disconnect backoff -> retry socket immediately.
        assertEquals(SkyAhKey.FocusAction.RETRY_SOCKET,
                SkyAhKey.focusAction(now, 0L, true, false, 4402, 4402, false));
        assertEquals(SkyAhKey.FocusAction.RETRY_SOCKET,
                SkyAhKey.focusAction(now, 0L, true, false, 0, FreeMode.CLOSED_CODE, false));
        // Active key near expiry / after opening website -> probe key.
        assertEquals(SkyAhKey.FocusAction.PROBE_KEY,
                SkyAhKey.focusAction(now, 0L, true, true, 0, 0, true));
        // Healthy active key not near expiry -> do nothing.
        assertEquals(SkyAhKey.FocusAction.NONE,
                SkyAhKey.focusAction(now, 0L, true, true, 0, 0, false));
        // Cooldown blocks rapid alt-tab bursts.
        assertEquals(SkyAhKey.FocusAction.NONE,
                SkyAhKey.focusAction(now, now - 1_000L, true, true, 4402, 4402, false));
        assertEquals(SkyAhKey.FocusAction.PROBE_KEY,
                SkyAhKey.focusAction(now, now - SkyAhKey.FOCUS_COOLDOWN_MS, true, true, 4402, 4402, false));
    }

    @Test
    void activatedSwitchRaisesOneShotNoticeOnActiveKeyFrame() {
        SkyAhKey.reset();
        long future = System.currentTimeMillis() + 60 * MIN;
        SkyAhKey.markActivatedSwitch();
        assertFalse(SkyAhKey.consumeActivatedNotice());
        SkyAhKey.update("{\"type\":\"key\",\"active_until_ms\":" + future + "}");
        assertTrue(SkyAhKey.consumeActivatedNotice());
        assertFalse(SkyAhKey.consumeActivatedNotice());
        SkyAhKey.reset();
    }

    @Test
    void keyActiveReconnectIsImmediateUntilLoopGuard() {
        assertEquals(FlipsSocket.KEY_ACTIVE_RECONNECT_MS,
                FlipsSocket.reconnectDelayMs(FlipsSocket.KEY_ACTIVE_CODE, true, true, 0, 800));
        assertEquals(FlipsSocket.KEY_ACTIVE_RECONNECT_MS,
                FlipsSocket.reconnectDelayMs(FlipsSocket.KEY_ACTIVE_CODE, true, true, 3, 800));
        // Loop guard: falls back to backoff once attempts >= 4.
        assertTrue(FlipsSocket.reconnectDelayMs(FlipsSocket.KEY_ACTIVE_CODE, true, true, 4, 0) >= 16_000L);
        // Switching to free feed still uses 1s + jitter.
        assertEquals(1_500L, FlipsSocket.reconnectDelayMs(4402, true, false, 0, 500));
    }

    @Test
    void activeKeyFrameClearsStaleRefusedState() {
        SkyAhKey.reset();
        FlipsSocket socket = new FlipsSocket();
        long future = System.currentTimeMillis() + 60 * MIN;

        // Recovering from 4402 on a custom keyed URL clears keyedRefused and raises one-shot notice.
        socket.keyedRefused = 4402;
        socket.keyed = false;
        socket.handleKeyFrame("{\"type\":\"key\",\"active_until_ms\":" + future + "}");
        assertEquals(0, socket.keyedRefused);
        assertTrue(socket.keyed);
        assertTrue(SkyAhKey.consumeActivatedNotice());
        assertFalse(SkyAhKey.consumeActivatedNotice());

        // Malformed or empty key frame never clears keyedRefused or raises the notice.
        socket.keyedRefused = 4402;
        socket.handleKeyFrame("{\"type\":\"key\",\"active_until_ms\":null}");
        assertEquals(4402, socket.keyedRefused);
        assertFalse(SkyAhKey.consumeActivatedNotice());
        socket.handleKeyFrame("not json");
        assertEquals(4402, socket.keyedRefused);
        assertFalse(SkyAhKey.consumeActivatedNotice());

        // Recovering from 4401 clears keyedRefused without raising the activation notice.
        socket.keyedRefused = 4401;
        socket.keyed = false;
        socket.handleKeyFrame("{\"type\":\"key\",\"permanent\":true}");
        assertEquals(0, socket.keyedRefused);
        assertTrue(socket.keyed);
        assertFalse(SkyAhKey.consumeActivatedNotice());
        SkyAhKey.reset();
    }
}
