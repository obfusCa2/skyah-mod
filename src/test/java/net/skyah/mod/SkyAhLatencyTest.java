package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for deal latency calculation, opt-in telemetry batching, and debug mode formatting. */
class SkyAhLatencyTest {
    @BeforeEach
    void reset() {
        SkyAhLatency.resetForTests();
    }

    private static Flip sampleFlip(String aid, Long pipelineMs, Long foundMs, Long sentMs, boolean free, long delayedS) {
        Flip f = new Flip();
        f.auctionId = aid;
        f.name = "Heroic Hyperion";
        f.free = free;
        f.delayedS = delayedS;
        if (pipelineMs != null || foundMs != null || sentMs != null) {
            f.timing = new Flip.Timing();
            f.timing.pipelineMs = pipelineMs;
            f.timing.foundMs = foundMs;
            f.timing.sentMs = sentMs;
        }
        return f;
    }

    @Test
    void measureCombinesServerAndClientLatency() {
        long sent = 1_796_295_000_000L;
        Flip f = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d948", 380L, sent - 14L, sent, false, 0L);
        SkyAhLatency.Measure m = SkyAhLatency.measure(f, sent + 40L, sent + 52L, 70L);

        assertTrue(m.hasServer());
        assertTrue(m.hasRtt());
        assertEquals(380L, m.serverMs());
        assertEquals(0L, m.delayMs());
        assertEquals(35L, m.netMs());
        assertEquals(12L, m.tickMs());
        assertEquals(47L, m.clientMs());
        assertEquals(427L, m.totalMs());
        assertEquals(14L, m.foundToSentMs());
    }

    @Test
    void freeFeedDelayIncludedInTotalAndFormattedClearly() {
        long sent = 1_796_295_000_000L;
        Flip f = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d948", 400L, sent - 10L, sent, true, 5L);
        SkyAhLatency.record(f, sent + 20L, sent + 35L, 60L, false);

        assertNotNull(f.latency);
        assertEquals(5_000L, f.latency.delayMs());
        assertEquals(5_445L, f.latency.totalMs());
        assertEquals("5.45s", SkyAhLatency.debugTotalText(f));
        assertEquals("srv 400ms +5s + cli 45ms", SkyAhLatency.debugBreakdownText(f));
        assertEquals("5.45s (400ms+5s+45ms)", SkyAhLatency.debugOverlayBadge(f));
    }

    @Test
    void debugFormattingHandlesKeyedNoRttNoServerAndReplay() {
        long sent = 1_796_295_000_000L;
        Flip keyed = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d948", 390L, null, sent, false, 0L);
        SkyAhLatency.record(keyed, sent + 20L, sent + 32L, 70L, false);
        assertEquals("437ms", SkyAhLatency.debugTotalText(keyed));
        assertEquals("srv 390ms + cli 47ms", SkyAhLatency.debugBreakdownText(keyed));
        assertEquals("437ms (390ms+47ms)", SkyAhLatency.debugOverlayBadge(keyed));

        Flip noRtt = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d949", 1_240L, null, sent, false, 0L);
        SkyAhLatency.record(noRtt, sent + 20L, sent + 35L, -1L, false);
        assertEquals("~1.26s", SkyAhLatency.debugTotalText(noRtt));
        assertEquals("srv 1.24s + cli ~15ms", SkyAhLatency.debugBreakdownText(noRtt));
        assertEquals("~1.26s (1.24s+15ms)", SkyAhLatency.debugOverlayBadge(noRtt));

        Flip noServer = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d950", null, null, sent, false, 0L);
        SkyAhLatency.record(noServer, sent + 20L, sent + 30L, 40L, false);
        assertEquals("30ms*", SkyAhLatency.debugTotalText(noServer));
        assertEquals("cli 30ms (no server time)", SkyAhLatency.debugBreakdownText(noServer));
        assertEquals("cli 30ms", SkyAhLatency.debugOverlayBadge(noServer));

        Flip replay = new Flip();
        assertEquals("n/a", SkyAhLatency.debugTotalText(replay));
        assertEquals("no timing (replay/test)", SkyAhLatency.debugBreakdownText(replay));
        assertEquals("DBG n/a", SkyAhLatency.debugOverlayBadge(replay));
    }

    @Test
    void optInTelemetryRequiresBothUserOptInAndServerRequestAndNeverForReplays() {
        long t0 = 1_796_295_000_000L;
        Flip live = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d948", 300L, t0 - 5L, t0, false, 0L);

        // User opted in, but server did NOT send latency_on: queues nothing.
        assertFalse(SkyAhLatency.serverRequested());
        SkyAhLatency.record(live, t0 + 10L, t0 + 20L, 40L, true);
        assertEquals(0, SkyAhLatency.pendingCount());
        assertNull(SkyAhLatency.takeBatchJson(t0 + 60_000L, true));

        // Server requests latency_on, but user did NOT opt in: still queues nothing.
        SkyAhLatency.serverOn();
        assertTrue(SkyAhLatency.serverRequested());
        SkyAhLatency.record(live, t0 + 10L, t0 + 20L, 40L, false);
        assertEquals(0, SkyAhLatency.pendingCount());
        assertNull(SkyAhLatency.takeBatchJson(t0 + 60_000L, true));

        // Replay frames are never queued even when both user opt-in and server request are active.
        Flip replay = sampleFlip("4d53e88fb3e9481d96e1e2a7d094d949", 300L, t0 - 5L, t0, false, 0L);
        replay.replay = true;
        SkyAhLatency.record(replay, t0 + 10L, t0 + 20L, 40L, true);
        assertEquals(0, SkyAhLatency.pendingCount());

        // Both user opt-in AND server request on live deal: queued, waits for flush interval, then valid JSON.
        SkyAhLatency.record(live, t0 + 10L, t0 + 20L, 40L, true);
        assertEquals(1, SkyAhLatency.pendingCount());
        assertNull(SkyAhLatency.takeBatchJson(t0 + 10_000L, false));

        String json = SkyAhLatency.takeBatchJson(t0 + SkyAhLatency.FLUSH_INTERVAL_MS + 100L, false);
        assertNotNull(json);
        assertTrue(json.length() <= SkyAhLatency.MAX_FRAME_CHARS);
        assertEquals(0, SkyAhLatency.pendingCount());

        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("latency", obj.get("type").getAsString());
        assertEquals(1, obj.get("v").getAsInt());
        JsonArray samples = obj.getAsJsonArray("samples");
        assertEquals(1, samples.size());
        JsonObject s = samples.get(0).getAsJsonObject();
        assertEquals("4d53e88fb3e9481d96e1e2a7d094d948", s.get("aid").getAsString());
        assertEquals(300L, s.get("server_ms").getAsLong());
        assertEquals(30L, s.get("client_ms").getAsLong());
        assertEquals(330L, s.get("total_ms").getAsLong());
        assertEquals(40L, s.get("rtt_ms").getAsLong());

        // Server turns latency off mid-session: clears pending queue and blocks further queuing.
        SkyAhLatency.record(live, t0 + 10L, t0 + 20L, 40L, true);
        assertEquals(1, SkyAhLatency.pendingCount());
        SkyAhLatency.serverOff("server");
        assertFalse(SkyAhLatency.serverRequested());
        assertEquals(0, SkyAhLatency.pendingCount());
        SkyAhLatency.record(live, t0 + 10L, t0 + 20L, 40L, true);
        assertEquals(0, SkyAhLatency.pendingCount());
    }

    @Test
    void batchingRespectsSizeCapRateLimitAndClearOnOptOut() {
        long t0 = 1_796_295_000_000L;
        SkyAhLatency.serverOn();
        for (int i = 0; i < 20; i++) {
            Flip f = sampleFlip(String.format("4d53e88fb3e9481d96e1e2a7d094d9%02d", i), 250L + i, t0 - 8L, t0, false, 0L);
            SkyAhLatency.record(f, t0 + 10L, t0 + 22L, 50L, true);
        }
        assertEquals(20, SkyAhLatency.pendingCount());

        // Size threshold triggers immediate batch (capped at MAX_BATCH and MAX_FRAME_CHARS).
        String first = SkyAhLatency.takeBatchJson(t0 + 100L, false);
        assertNotNull(first);
        assertTrue(first.length() <= SkyAhLatency.MAX_FRAME_CHARS);
        JsonArray firstSamples = JsonParser.parseString(first).getAsJsonObject().getAsJsonArray("samples");
        assertTrue(firstSamples.size() >= 1 && firstSamples.size() <= SkyAhLatency.MAX_BATCH);

        // Min flush gap prevents immediate second batch.
        assertNull(SkyAhLatency.takeBatchJson(t0 + 5_000L, false));

        // Turning telemetry off wipes queued samples immediately.
        SkyAhLatency.clearTelemetry();
        assertEquals(0, SkyAhLatency.pendingCount());
        assertNull(SkyAhLatency.takeBatchJson(t0 + 60_000L, true));
    }

    @Test
    void configDefaultsKeepTelemetryAndDebugOff() {
        SkyAhConfig cfg = new SkyAhConfig();
        assertFalse(cfg.latencyTelemetry);
        assertFalse(cfg.debugMode);
    }
}
