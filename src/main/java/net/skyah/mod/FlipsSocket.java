package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.java_websocket.WebSocket;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.framing.Framedata;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

public class FlipsSocket {
    private volatile WebSocketClient client;
    private volatile boolean stopped = true;
    private final AtomicLong generation = new AtomicLong();
    private int attempts;

    private volatile long openedAt = 0L;
    public volatile int lastCloseCode = 0;
    public volatile String lastCloseReason = "";

    public volatile int keyedRefused = 0;

    static final int KEY_ACTIVE_CODE = 4410;

    static final long KEY_ACTIVE_RECONNECT_MS = 150L;

    volatile boolean keyed = false;
    public volatile long lastMessageAt = 0L;

    public volatile long rttMs = -1L;
    private volatile long pingSentAt = 0L;

    public String lastCloseLabel() {
        int code = lastCloseCode;
        if (code == 0) {
            return "";
        }
        if (code == 4401) {
            return " (auth failed, check key)";
        }
        if (code == 4402) {
            return " (key inactive - activate on skyah.net/mod)";
        }
        if (code == 4409) {
            return " (key in use by another client)";
        }
        if (code == 1013) {
            return " (server full)";
        }
        if (code == FreeMode.CLOSED_CODE) {
            return " (free mode closed, get a key on skyah.net/mod)";
        }
        return " (closed " + code + ")";
    }

    public synchronized void start() {
        stopped = false;
        connect();
    }

    public synchronized void stop() {
        SkyAhLatency.flushNow(System.currentTimeMillis(),
                SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.latencyTelemetry, this);
        stopped = true;
        generation.incrementAndGet();
        SkyAhBazaarRecorder.stopped();
        SkyAhListings.ended("connection stopped");
        SkyAhLatency.serverOff("connection stopped");
        FreeMode.reset();
        WebSocketClient c = client;
        client = null;
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized void restart() {
        stop();
        attempts = 0;
        keyedRefused = 0;
        start();
    }

    public synchronized void switchFeed() {
        keyedRefused = 0;
        attempts = 0;
        if (stopped) {
            start();
            return;
        }
        SkyAhBazaarRecorder.disconnected();
        SkyAhListings.ended("feed switch");
        SkyAhLatency.serverOff("feed switch");
        FreeMode.reset();
        connect();
    }

    public synchronized void retryNow() {
        if (stopped || isOpen()) {
            return;
        }
        keyedRefused = 0;
        attempts = 0;
        SkyAhLog.add("reconnecting now (window focus)");
        connect();
    }

    public boolean running() {
        return !stopped;
    }

    public boolean isOpen() {
        WebSocketClient c = client;
        return c != null && c.isOpen();
    }

    static String connectUrl() {
        FlipsSocket s = SkyAhMod.SOCKET;
        return feedUrl(s != null && s.keyedRefused != 0);
    }

    private static String feedUrl(boolean refused) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        return FreeMode.feedUrl(cfg.effectiveUrl(), FreeMode.keyedFeed(cfg.hasKey(), cfg.enabled, refused), !cfg.enabled);
    }

    static String frameType(String json) {
        if (json == null || !json.contains("\"type\"")) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement t = root.getAsJsonObject().get("type");
            return t != null && t.isJsonPrimitive() ? t.getAsString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean ignored(String type) {
        return "bz_coach".equals(type) || "dbg_on".equals(type);
    }

    public boolean send(String json) {
        WebSocketClient c = client;
        if (c == null || !c.isOpen()) {
            return false;
        }
        try {
            c.send(json);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void handleKeyFrame(String message) {
        boolean wasInactive = keyedRefused == 4402;
        if (wasInactive) {
            SkyAhKey.markActivatedSwitch();
        }
        if (SkyAhKey.update(message)) {
            if (keyedRefused != 0) {
                keyedRefused = 0;
                keyed = true;
            }
        } else if (wasInactive) {
            SkyAhKey.clearActivatedSwitch();
        }
    }

    private void connect() {
        long gen = generation.incrementAndGet();
        WebSocketClient previous = client;
        if (previous != null) {
            try {
                previous.close();
            } catch (Exception ignored) {
            }
        }
        try {
            SkyAhConfig cfg = SkyAhMod.CONFIG;
            String baseUrl = cfg.effectiveUrl();
            boolean useFree = !FreeMode.keyedFeed(cfg.hasKey(), cfg.enabled, keyedRefused != 0)
                    && FreeMode.hasFreeTwin(baseUrl);
            keyed = cfg.hasKey() && !useFree;
            String url = useFree ? FreeMode.feedUrl(baseUrl, false, !cfg.enabled) : baseUrl;

            String key = cfg.apiKey == null ? "" : cfg.apiKey.trim();
            if (!key.isEmpty()) {
                SkyAhLog.add("using key (" + key.length() + " chars)");
            }
            URI uri = URI.create(url);
            String shown = url.replaceAll("key=[^&]+", "key=***");
            java.util.Map<String, String> headers = new java.util.HashMap<>();
            if (!key.isEmpty()) {
                headers.put("Authorization", "Bearer " + key);
            }
            WebSocketClient c = new WebSocketClient(uri, headers) {
                @Override
                public void onOpen(ServerHandshake handshake) {
                    if (gen != generation.get()) {
                        try {
                            close();
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    openedAt = System.currentTimeMillis();
                    FreeMode.reset();
                    ItemDetailClient.clearQuota();
                    SkyAhListings.ended("new connection");
                    SkyAhLatency.serverOff("new connection");
                    SkyAhLog.add("connected [" + SkyAhMod.BUILD + "]: " + shown);
                    SkyAhBazaarRecorder.connected();
                    SkyAhMod.sendSettings(true);
                    startPinger(gen, this);
                }

                @Override
                public void onWebsocketPong(WebSocket conn, Framedata f) {
                    super.onWebsocketPong(conn, f);
                    long sent = pingSentAt;
                    if (sent > 0L) {
                        pingSentAt = 0L;
                        long rtt = System.currentTimeMillis() - sent;
                        long prev = rttMs;
                        rttMs = prev < 0 ? rtt : (prev * 3 + rtt) / 4;
                    }
                }

                @Override
                public void onMessage(String message) {
                    if (gen != generation.get()) {
                        return;
                    }

                    String type = frameType(message);
                    if ("key".equals(type)) {
                        handleKeyFrame(message);
                        return;
                    }
                    if ("version".equals(type)) {
                        SkyAhMod.versionMessage(message);
                        return;
                    }
                    if ("bz_on".equals(type)) {
                        SkyAhBazaarRecorder.serverOn();
                        return;
                    }
                    if ("free".equals(type)) {
                        FreeMode.hello(message);
                        return;
                    }
                    if ("ah_on".equals(type)) {
                        SkyAhListings.serverOn();
                        return;
                    }
                    if ("latency_on".equals(type)) {
                        SkyAhLatency.serverOn();
                        return;
                    }
                    if ("latency_off".equals(type)) {
                        SkyAhLatency.serverOff("server");
                        return;
                    }
                    if ("buys".equals(type)) {
                        int n = SkyAhMod.BUYS.mergeServerJson(message, System.currentTimeMillis());
                        SkyAhLog.add("buys synced (" + n + " open from server, " + SkyAhMod.BUYS.size() + " tracked)");
                        return;
                    }
                    if ("report_ack".equals(type)) {
                        ModReportLogic.onServerAck(message);
                        return;
                    }
                    if ("item_detail_res".equals(type)) {
                        ItemDetailClient.onDetailFrame(message);
                        return;
                    }
                    if ("item_lore_res".equals(type)) {
                        ItemDetailClient.onLoreFrame(message);
                        return;
                    }
                    if (ignored(type)) {
                        return;
                    }
                    long receivedAt = System.currentTimeMillis();
                    lastMessageAt = receivedAt;
                    Flip flip = Flip.parse(message);
                    if (flip == null) {
                        return;
                    }
                    flip.receivedAt = receivedAt;
                    boolean replayFrame = flip.replay != null && flip.replay;
                    Minecraft mc = Minecraft.getInstance();
                    if (mc == null) {
                        return;
                    }
                    mc.execute(() -> {
                        FlipChat.received(flip);

                        if (!SkyAhMod.CONFIG.enabled || replayFrame && !SkyAhMod.CONFIG.showReplay) {
                            return;
                        }
                        FlipChat.show(flip);
                        if (!replayFrame) {
                            boolean telemetry = SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.latencyTelemetry;
                            SkyAhLatency.record(flip, receivedAt, System.currentTimeMillis(), rttMs, telemetry);
                        }
                    });
                }

                @Override
                public void onClose(int code, String reason, boolean remote) {
                    if (gen != generation.get()) {
                        return;
                    }
                    lastCloseCode = code;
                    lastCloseReason = reason == null ? "" : reason;
                    SkyAhBazaarRecorder.disconnected();
                    SkyAhListings.ended("disconnected");
                    SkyAhLatency.serverOff("disconnected");
                    FreeMode.reset();

                    if (openedAt > 0L && System.currentTimeMillis() - openedAt > 30_000L) {
                        attempts = 0;
                    }
                    openedAt = 0L;
                    SkyAhLog.add("closed: " + code
                            + (reason == null || reason.isBlank() ? "" : " " + reason));
                    boolean fast = false;
                    boolean keyActivated = false;
                    if (keyed && (code == 4401 || code == 4402)) {
                        boolean switchToFree = keyedRefused == 0 && FreeMode.hasFreeTwin(baseUrl);
                        keyedRefused = code;
                        fast = switchToFree;
                        if (switchToFree) {
                            SkyAhLog.add(code == 4402 ? "key inactive: free feed until it is activated"
                                    : "key not accepted: free feed");
                        } else if (code == 4402) {
                            SkyAhLog.add("key inactive: activate on skyah.net/mod");
                        }
                    } else if (code == KEY_ACTIVE_CODE) {
                        keyedRefused = 0;
                        fast = true;
                        keyActivated = true;
                        SkyAhKey.markActivatedSwitch();
                        SkyAhLog.add("key active: back to live deals");
                    }
                    if (code == 4401) {
                        SkyAhLog.add("auth failed: check your API key in /skyah menu");
                    } else if (code == 4409) {
                        SkyAhLog.add("key in use: closing stale sockets should free it");
                    } else if (code == FreeMode.CLOSED_CODE) {
                        SkyAhLog.add("free mode closed on the server: a key on skyah.net/mod gives live deals");
                    }
                    if (!stopped) {
                        scheduleReconnect(gen, fast, keyActivated);
                    }
                }

                @Override
                public void onError(Exception ex) {
                    if (gen != generation.get()) {
                        return;
                    }
                    SkyAhLog.add("error: " + ex.getClass().getSimpleName()
                            + (ex.getMessage() == null ? "" : " " + ex.getMessage()));
                }
            };
            c.setConnectionLostTimeout(60);
            client = c;
            c.connect();
        } catch (Exception e) {
            SkyAhLog.add("connect failed: " + e.getMessage());
            scheduleReconnect(gen, false, false);
        }
    }

    private void startPinger(long gen, WebSocketClient c) {
        Thread t = new Thread(() -> {
            while (!stopped && gen == generation.get() && c.isOpen()) {
                try {
                    pingSentAt = System.currentTimeMillis();
                    c.sendPing();
                } catch (Exception ignored) {
                }
                try {
                    Thread.sleep(20_000L);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "skyah-ping");
        t.setDaemon(true);
        t.start();
    }

    static long reconnectDelayMs(int closeCode, boolean fast, boolean keyActivated, int attempts, int jitterMs) {
        if (keyActivated && attempts < 4) {
            return KEY_ACTIVE_RECONNECT_MS;
        }
        int delaySec;
        if (fast && attempts < 4) {
            delaySec = 1;
        } else if (closeCode == 4409) {
            delaySec = 15;
        } else if (closeCode == FreeMode.CLOSED_CODE) {
            delaySec = Math.min(300, 30 << Math.min(attempts, 4));
        } else if (closeCode == 4401 || closeCode == 4402) {
            delaySec = Math.min(closeCode == 4401 ? 60 : 30, 5 << Math.min(attempts, 4));
        } else {
            delaySec = Math.min(30, 1 << Math.min(attempts, 5));
        }
        return delaySec * 1000L + Math.max(0, jitterMs);
    }

    private void scheduleReconnect(long gen, boolean fast, boolean keyActivated) {
        if (stopped) {
            return;
        }
        int jitterMs = ThreadLocalRandom.current().nextInt(1000);
        long delayMs = reconnectDelayMs(lastCloseCode, fast, keyActivated, attempts, jitterMs);
        attempts++;
        if (keyActivated && delayMs == KEY_ACTIVE_RECONNECT_MS) {
            SkyAhLog.add("reconnecting in " + delayMs + "ms (key active)");
        } else {
            SkyAhLog.add("reconnecting in " + (delayMs / 1000L) + "s (attempt " + attempts + ")");
        }
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                return;
            }
            if (!stopped && gen == generation.get()) {
                connect();
            }
        }, "skyah-reconnect");
        t.setDaemon(true);
        t.start();
    }
}
