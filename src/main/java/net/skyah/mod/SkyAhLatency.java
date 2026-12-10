package net.skyah.mod;

import com.google.gson.Gson;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Per-flip latency trace (snapshot -> server -> this client) for the log,
 *  /skyah latency, optional debug display on opened deals, and opt-in telemetry
 *  batches. pipeline_ms is computed on the server clock and the network leg is
 *  RTT/2 from WebSocket pings, so the player's PC clock does not matter. */
public final class SkyAhLatency {
    private static final Gson GSON = new Gson();
    private static final int MAX = 100;
    static final int MAX_BATCH = 15;
    static final int MAX_QUEUE = 60;
    static final int MAX_FRAME_CHARS = 3_800;
    static final long FLUSH_INTERVAL_MS = 30_000L;
    static final long MIN_FLUSH_GAP_MS = 15_000L;
    static final long SAMPLE_MAX_AGE_MS = 5 * 60_000L;

    /** Measured delivery latency for one live deal. */
    public record Measure(
            long serverMs,
            long delayMs,
            long netMs,
            long tickMs,
            long clientMs,
            long totalMs,
            long rttMs,
            long foundToSentMs,
            long sentMs,
            long recvMs,
            long shownMs,
            boolean preApi,
            boolean free
    ) {
        public boolean hasServer() {
            return serverMs >= 0L;
        }

        public boolean hasRtt() {
            return netMs >= 0L;
        }
    }

    private record PendingSample(long queuedAt, Map<String, Object> payload) {
    }

    // {total, server pipeline, network, tick}
    private static final Deque<long[]> RECENT = new ArrayDeque<>();
    private static final Deque<PendingSample> PENDING = new ArrayDeque<>();
    private static long lastFlushAt = 0L;
    /** Whether the server asked this connection for latency telemetry ({"type":"latency_on"}). */
    private static volatile boolean serverEnabled = false;

    private SkyAhLatency() {
    }

    /** Pure measurement of server pipeline, optional free delay, network RTT/2 and client tick delay. */
    public static Measure measure(Flip flip, long receivedAt, long shownAt, long rttMs) {
        long tick = Math.max(0L, shownAt - receivedAt);
        long net = rttMs >= 0L ? rttMs / 2L : -1L;
        long client = (net >= 0L ? net : 0L) + tick;
        Flip.Timing t = flip != null ? flip.timing : null;
        long server = (t != null && t.pipelineMs != null && t.pipelineMs >= 0L) ? t.pipelineMs : -1L;
        long foundToSent = (t != null && t.foundMs != null && t.sentMs != null && t.sentMs >= t.foundMs)
                ? (t.sentMs - t.foundMs) : -1L;
        long sentMs = (t != null && t.sentMs != null && t.sentMs > 0L) ? t.sentMs : 0L;
        boolean preApi = flip != null && flip.preApi;
        boolean free = flip != null && flip.free;
        long delay = free && flip.delayedS > 0L ? flip.delayedS * 1_000L : 0L;
        long total = server >= 0L ? server + delay + client : -1L;
        return new Measure(server, delay, net, tick, client, total,
                rttMs >= 0L ? rttMs : -1L, foundToSent, sentMs,
                Math.max(0L, receivedAt), Math.max(0L, shownAt), preApi, free);
    }

    public static void log(Flip flip, long receivedAt, long shownAt, long rttMs) {
        boolean telemetry = SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.latencyTelemetry;
        record(flip, receivedAt, shownAt, rttMs, telemetry);
    }

    /** {"type":"latency_on"} from the server: server wants opt-in latency telemetry on this connection. */
    static void serverOn() {
        serverEnabled = true;
        SkyAhLog.add("latency telemetry requested by server");
    }

    /** Connection ended, switched, or server sent {"type":"latency_off"}: stop queuing and clear buffer. */
    static void serverOff(String why) {
        boolean was = serverEnabled;
        serverEnabled = false;
        clearTelemetry();
        if (was && why != null && !why.isEmpty()) {
            SkyAhLog.add("latency telemetry off (" + why + ")");
        }
    }

    /** True when the current server connection requested latency telemetry. */
    public static boolean serverRequested() {
        return serverEnabled;
    }

    /** Measures, attaches to the flip, logs locally, updates /skyah latency stats, and queues
     *  a compact sample for server upload only when BOTH user opt-in and server request are active. */
    public static Measure record(Flip flip, long receivedAt, long shownAt, long rttMs, boolean telemetryEnabled) {
        Measure m = measure(flip, receivedAt, shownAt, rttMs);
        if (flip != null) {
            flip.latency = m;
        }
        if (!m.hasServer()) {
            SkyAhLog.add("lat " + name(flip) + ": no server timing, net ~"
                    + (m.hasRtt() ? m.netMs() + "ms" : "?") + ", shown +" + m.tickMs() + "ms");
        } else {
            String foundToSent = m.foundToSentMs() >= 0L ? m.foundToSentMs() + "ms" : "?";
            String freeDelay = m.delayMs() > 0L ? ", free +" + (m.delayMs() / 1_000L) + "s" : "";
            SkyAhLog.add("lat " + name(flip) + ": snapshot->server " + m.serverMs() + "ms"
                    + " (found->sent " + foundToSent + ")" + freeDelay
                    + ", net ~" + (m.hasRtt() ? m.netMs() + "ms" : "?")
                    + ", shown +" + m.tickMs() + "ms = ~" + m.totalMs() + "ms after snapshot");
            synchronized (RECENT) {
                RECENT.addLast(new long[]{m.totalMs(), m.serverMs(), Math.max(0L, m.netMs()), m.tickMs()});
                while (RECENT.size() > MAX) {
                    RECENT.removeFirst();
                }
            }
        }
        boolean replay = flip != null && flip.replay != null && flip.replay;
        if (telemetryEnabled && serverEnabled && !replay) {
            enqueueTelemetry(flip, m, shownAt);
        }
        return m;
    }

    private static void enqueueTelemetry(Flip flip, Measure m, long now) {
        Map<String, Object> sample = new LinkedHashMap<>();
        if (flip != null && flip.auctionId != null && !flip.auctionId.isBlank()) {
            sample.put("aid", flip.auctionId);
        }
        if (m.hasServer()) {
            sample.put("server_ms", m.serverMs());
        }
        if (m.delayMs() > 0L) {
            sample.put("delay_ms", m.delayMs());
        }
        if (m.foundToSentMs() >= 0L) {
            sample.put("found_to_sent_ms", m.foundToSentMs());
        }
        if (m.hasRtt()) {
            sample.put("net_ms", m.netMs());
            sample.put("rtt_ms", m.rttMs());
        }
        sample.put("tick_ms", m.tickMs());
        sample.put("client_ms", m.clientMs());
        if (m.hasServer()) {
            sample.put("total_ms", m.totalMs());
        }
        if (m.sentMs() > 0L) {
            sample.put("sent_ms", m.sentMs());
        }
        if (m.recvMs() > 0L) {
            sample.put("recv_ms", m.recvMs());
        }
        if (m.shownMs() > 0L) {
            sample.put("shown_ms", m.shownMs());
        }
        if (m.preApi()) {
            sample.put("pre_api", true);
        }
        if (m.free()) {
            sample.put("free", true);
        }
        synchronized (PENDING) {
            PENDING.addLast(new PendingSample(now, sample));
            while (PENDING.size() > MAX_QUEUE) {
                PENDING.removeFirst();
            }
        }
    }

    /** Clears all queued telemetry samples immediately (called when telemetry is turned off). */
    public static void clearTelemetry() {
        synchronized (PENDING) {
            PENDING.clear();
        }
    }

    /** Periodic flush called from the client tick loop (about once per second). */
    public static void tick(long now, boolean telemetryEnabled, FlipsSocket socket) {
        if (!telemetryEnabled || !serverEnabled) {
            clearTelemetry();
            return;
        }
        if (socket == null || !socket.isOpen()) {
            pruneStale(now);
            return;
        }
        String frame = takeBatchJson(now, false);
        if (frame != null) {
            boolean sent = socket.send(frame);
            SkyAhLog.add(sent ? "latency telemetry sent (" + frame.length() + " chars)" : "latency telemetry dropped (offline)");
        }
    }

    /** Best-effort flush on graceful socket stop when opt-in telemetry and server request are both active. */
    public static void flushNow(long now, boolean telemetryEnabled, FlipsSocket socket) {
        if (!telemetryEnabled || !serverEnabled) {
            clearTelemetry();
            return;
        }
        if (socket == null || !socket.isOpen()) {
            return;
        }
        String frame = takeBatchJson(now, true);
        if (frame != null) {
            socket.send(frame);
        }
    }

    private static void pruneStale(long now) {
        synchronized (PENDING) {
            while (!PENDING.isEmpty() && now - PENDING.peekFirst().queuedAt() > SAMPLE_MAX_AGE_MS) {
                PENDING.removeFirst();
            }
        }
    }

    /** Builds the next bounded telemetry JSON frame when due, or null if nothing should be sent yet. */
    static String takeBatchJson(long now, boolean force) {
        List<Map<String, Object>> taken = new ArrayList<>();
        synchronized (PENDING) {
            while (!PENDING.isEmpty() && now - PENDING.peekFirst().queuedAt() > SAMPLE_MAX_AGE_MS) {
                PENDING.removeFirst();
            }
            if (PENDING.isEmpty()) {
                return null;
            }
            if (!force) {
                long sinceFlush = lastFlushAt > 0L ? now - lastFlushAt : Long.MAX_VALUE;
                long oldestAge = now - PENDING.peekFirst().queuedAt();
                boolean sizeReady = PENDING.size() >= MAX_BATCH && sinceFlush >= MIN_FLUSH_GAP_MS;
                boolean timeReady = oldestAge >= FLUSH_INTERVAL_MS && sinceFlush >= MIN_FLUSH_GAP_MS;
                if (!sizeReady && !timeReady) {
                    return null;
                }
            }
            while (!PENDING.isEmpty() && taken.size() < MAX_BATCH) {
                PendingSample next = PENDING.peekFirst();
                taken.add(next.payload());
                String candidate = buildBatchJson(taken);
                if (candidate.length() > MAX_FRAME_CHARS && taken.size() > 1) {
                    taken.remove(taken.size() - 1);
                    break;
                }
                PENDING.removeFirst();
            }
            if (taken.isEmpty()) {
                return null;
            }
            lastFlushAt = now;
        }
        return buildBatchJson(taken);
    }

    private static String buildBatchJson(List<Map<String, Object>> samples) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "latency");
        msg.put("v", 1);
        msg.put("samples", samples);
        return GSON.toJson(msg);
    }

    /** Formats milliseconds compactly for debug display (e.g. 427ms, 1.42s, 75s). */
    public static String formatMs(long ms) {
        if (ms < 0L) {
            return "?";
        }
        if (ms < 1_000L) {
            return ms + "ms";
        }
        if (ms < 60_000L) {
            return String.format(Locale.ROOT, "%.2fs", ms / 1_000.0);
        }
        return (ms / 1_000L) + "s";
    }

    /** Short total latency value for the Deal panel debug row (server + client summed). */
    public static String debugTotalText(Flip flip) {
        Measure m = flip != null ? flip.latency : null;
        if (m == null) {
            return "n/a";
        }
        String approx = m.hasRtt() ? "" : "~";
        if (m.hasServer()) {
            return approx + formatMs(m.totalMs());
        }
        return approx + formatMs(m.clientMs()) + "*";
    }

    /** Breakdown line under the Deal panel Latency row (server + client components). */
    public static String debugBreakdownText(Flip flip) {
        Measure m = flip != null ? flip.latency : null;
        if (m == null) {
            return "no timing (replay/test)";
        }
        String cli = (m.hasRtt() ? "" : "~") + formatMs(m.clientMs());
        if (!m.hasServer()) {
            return "cli " + cli + " (no server time)";
        }
        if (m.delayMs() > 0L) {
            return "srv " + formatMs(m.serverMs()) + " +" + (m.delayMs() / 1_000L) + "s + cli " + cli;
        }
        return "srv " + formatMs(m.serverMs()) + " + cli " + cli;
    }

    /** Compact one-line latency badge for the BIN buy overlay header when debug mode is on. */
    public static String debugOverlayBadge(Flip flip) {
        Measure m = flip != null ? flip.latency : null;
        if (m == null) {
            return "DBG n/a";
        }
        String approx = m.hasRtt() ? "" : "~";
        if (!m.hasServer()) {
            return "cli " + approx + formatMs(m.clientMs());
        }
        String freePart = m.delayMs() > 0L ? "+" + (m.delayMs() / 1_000L) + "s" : "";
        return approx + formatMs(m.totalMs()) + " (" + formatMs(m.serverMs()) + freePart + "+" + formatMs(m.clientMs()) + ")";
    }

    public static String summary() {
        List<long[]> rows;
        synchronized (RECENT) {
            rows = new ArrayList<>(RECENT);
        }
        if (rows.isEmpty()) {
            return "no live flips with timing yet";
        }
        return "last " + rows.size() + " flips: total p50 " + pct(rows, 0, 50) + "ms / p90 " + pct(rows, 0, 90)
                + "ms | server p50 " + pct(rows, 1, 50) + "ms | net p50 " + pct(rows, 2, 50)
                + "ms | tick p50 " + pct(rows, 3, 50) + "ms";
    }

    /** Test helper: resets buffers, server gate, and flush clock between unit tests. */
    static void resetForTests() {
        serverEnabled = false;
        synchronized (RECENT) {
            RECENT.clear();
        }
        synchronized (PENDING) {
            PENDING.clear();
            lastFlushAt = 0L;
        }
    }

    static int pendingCount() {
        synchronized (PENDING) {
            return PENDING.size();
        }
    }

    private static long pct(List<long[]> rows, int col, int p) {
        List<Long> v = new ArrayList<>(rows.size());
        for (long[] r : rows) {
            v.add(r[col]);
        }
        Collections.sort(v);
        int i = Math.min(v.size() - 1, (int) ((long) v.size() * p / 100));
        return v.get(i);
    }

    private static String name(Flip f) {
        if (f == null) {
            return "?";
        }
        if (f.name != null) {
            return f.name;
        }
        return f.auctionId != null ? f.auctionId : "?";
    }
}
