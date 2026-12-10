package net.skyah.mod;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

final class ValueMissReporter {
    static final String URL = "https://api.skyah.net/v1/beta/value/missing";
    static final int MIN_BUNDLE_ITEMS = 1_000;
    static final int MIN_BUNDLE_PETS = 100;
    static final long BURST_WINDOW_MS = 30_000L;
    static final int BURST_MAX_NO_BASE = 15;
    static final int MAX_SESSION_REPORTS = 25;
    static final int BATCH_MAX = 10;
    static final long FLUSH_INTERVAL_MS = 30_000L;
    static final long ERROR_BACKOFF_MS = 10 * 60_000L;
    static final int MAX_CONSECUTIVE_ERRORS = 3;
    private static final int MAX_UNPRICED_PER_ITEM = 5;
    private static final Pattern SAFE_TAG = Pattern.compile("^[A-Za-z0-9_:|\\-]{1,80}$");
    private static final Set<String> IGNORED_TAGS = Set.of(
            "SKYBLOCK_MENU", "PET", "ENCHANTED_BOOK", "SKYBLOCK_COIN", "MENU_GLASS", "UNIQUE_RUNE", "RUNE");

    private static final Set<String> IGNORED_UNPRICED = Set.of(
            "shiny", "rare_color", "edition", "cake_soul", "soulbound");

    private static final Gson GSON = new Gson();
    private static volatile ValueMissReporter shared;

    record Entry(String tag, boolean pet, String reason, List<String> unpriced, long bundleUpdated) {
    }

    private final int minBundleItems;
    private final int minBundlePets;
    private final int sampleBucket;
    private final String modVersion;
    private final LongSupplier clock;
    private final Executor executor;
    private final Function<String, Integer> sender;
    private final Consumer<String> log;

    private final Object lock = new Object();
    private final Set<String> seen = new HashSet<>();
    private final Deque<Long> noBaseWindow = new ArrayDeque<>();
    private final List<Entry> pending = new ArrayList<>();
    private final AtomicBoolean sending = new AtomicBoolean();
    private int reportedCount;
    private long firstPendingAtMs;
    private long lastFlushAtMs;
    private long backoffUntilMs;
    private int consecutiveErrors;
    private boolean tripped;

    ValueMissReporter(int minBundleItems, int minBundlePets, String modVersion, LongSupplier clock,
                      Executor executor, Function<String, Integer> sender, Consumer<String> log) {
        this(minBundleItems, minBundlePets, 0, modVersion, clock, executor, sender, log);
    }

    ValueMissReporter(int minBundleItems, int minBundlePets, int sampleBucket, String modVersion, LongSupplier clock,
                      Executor executor, Function<String, Integer> sender, Consumer<String> log) {
        this.minBundleItems = minBundleItems;
        this.minBundlePets = minBundlePets;
        this.sampleBucket = Math.max(0, Math.min(99, sampleBucket));
        this.modVersion = modVersion == null ? "" : modVersion;
        this.clock = clock;
        this.executor = executor;
        this.sender = sender;
        this.log = log;
    }

    private static ValueMissReporter instance() {
        ValueMissReporter r = shared;
        if (r == null) {
            synchronized (ValueMissReporter.class) {
                if (shared == null) {
                    HttpClient http = PriceCache.http();
                    Executor exec = Executors.newSingleThreadExecutor(task -> {
                        Thread t = new Thread(task, "skyah-value-miss");
                        t.setDaemon(true);
                        return t;
                    });
                    String ua = "skyah-mod/" + SkyAhMod.VERSION;
                    int bucket = ThreadLocalRandom.current().nextInt(100);
                    shared = new ValueMissReporter(MIN_BUNDLE_ITEMS, MIN_BUNDLE_PETS, bucket, SkyAhMod.VERSION,
                            System::currentTimeMillis, exec, body -> post(http, ua, body), SkyAhLog::add);
                }
                r = shared;
            }
        }
        return r;
    }

    static void observe(ValueBundle bundle, LocalValueCalc.Result result) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg == null || !cfg.valueTooltip || !cfg.valueImproveReports) {
            return;
        }
        instance().record(bundle, result);
    }

    static void tick() {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg == null || !cfg.valueTooltip || !cfg.valueImproveReports) {
            return;
        }
        ValueMissReporter r = shared;
        if (r != null) {
            r.flushIfDue();
        }
    }

    boolean isTripped() {
        synchronized (lock) {
            return tripped;
        }
    }

    int pendingCount() {
        synchronized (lock) {
            return pending.size();
        }
    }

    boolean record(ValueBundle bundle, LocalValueCalc.Result result) {
        if (bundle == null || result == null) {
            return false;
        }
        if (bundle.items.size() < minBundleItems || bundle.pets.size() < minBundlePets) {
            return false;
        }
        String tag = result.item();
        if (tag == null || tag.isEmpty() || IGNORED_TAGS.contains(tag) || !SAFE_TAG.matcher(tag).matches()) {
            return false;
        }
        if (result.pet() && !tag.contains("|")) {
            return false;
        }
        boolean noBase = result.estimate() == null;
        List<String> filteredUnpriced = filterUnpriced(result.unpriced());
        if (!noBase && filteredUnpriced.isEmpty()) {
            return false;
        }
        String reason = noBase ? "no_base" : "unpriced";
        ValueBundle.ImprovePolicy policy = bundle.improve;
        if (policy == null || !policy.allows(tag, reason, filteredUnpriced, sampleBucket)) {
            return false;
        }
        int sessionCap = Math.min(MAX_SESSION_REPORTS, policy.maxPerSession());
        String dedupKey = tag + "|" + reason + "|" + String.join(",", filteredUnpriced);
        long now = clock.getAsLong();

        synchronized (lock) {
            if (tripped || reportedCount >= sessionCap) {
                return false;
            }
            if (!seen.add(dedupKey)) {
                return false;
            }
            if (noBase) {
                while (!noBaseWindow.isEmpty() && now - noBaseWindow.peekFirst() > BURST_WINDOW_MS) {
                    noBaseWindow.pollFirst();
                }
                noBaseWindow.addLast(now);
                if (noBaseWindow.size() >= BURST_MAX_NO_BASE) {
                    tripped = true;
                    pending.clear();
                    log.accept("value improve reports paused for this session (too many unpriced items in 30s)");
                    return false;
                }
            }
            if (pending.isEmpty()) {
                firstPendingAtMs = now;
            }
            pending.add(new Entry(tag, result.pet(), reason, filteredUnpriced, bundle.updated));
            reportedCount++;
            return true;
        }
    }

    boolean flushIfDue() {
        long now = clock.getAsLong();
        List<Entry> batch;
        synchronized (lock) {
            if (tripped || pending.isEmpty() || now < backoffUntilMs) {
                return false;
            }
            boolean waitedLongEnough = now - firstPendingAtMs >= FLUSH_INTERVAL_MS
                    && (lastFlushAtMs == 0L || now - lastFlushAtMs >= FLUSH_INTERVAL_MS);
            if (!waitedLongEnough) {
                return false;
            }
            if (!sending.compareAndSet(false, true)) {
                return false;
            }
            int take = Math.min(BATCH_MAX, pending.size());
            batch = new ArrayList<>(pending.subList(0, take));
            pending.subList(0, take).clear();
            lastFlushAtMs = now;
            if (!pending.isEmpty()) {
                firstPendingAtMs = now;
            }
        }
        String body = buildPayload(batch);
        try {
            executor.execute(() -> dispatch(body, batch.size()));
            return true;
        } catch (RuntimeException e) {
            sending.set(false);
            return false;
        }
    }

    private void dispatch(String body, int count) {
        try {
            int code = sender.apply(body);
            synchronized (lock) {
                if (code >= 200 && code < 300) {
                    consecutiveErrors = 0;
                    log.accept("value improve reports: sent " + count + " miss(es)");
                } else if (code == 410) {
                    tripped = true;
                    pending.clear();
                    log.accept("value improve reports: disabled by server for this session");
                } else {
                    consecutiveErrors++;
                    backoffUntilMs = clock.getAsLong() + ERROR_BACKOFF_MS;
                    if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                        tripped = true;
                        pending.clear();
                        log.accept("value improve reports paused after repeated HTTP " + code);
                    }
                }
            }
        } catch (RuntimeException e) {
            synchronized (lock) {
                consecutiveErrors++;
                backoffUntilMs = clock.getAsLong() + ERROR_BACKOFF_MS;
                if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    tripped = true;
                    pending.clear();
                }
            }
        } finally {
            sending.set(false);
        }
    }

    String buildPayload(List<Entry> batch) {
        JsonObject root = new JsonObject();
        root.addProperty("v", 1);
        root.addProperty("mod", modVersion);
        if (!batch.isEmpty() && batch.get(0).bundleUpdated() > 0) {
            root.addProperty("bundle", batch.get(0).bundleUpdated());
        }
        JsonArray arr = new JsonArray();
        for (Entry e : batch) {
            JsonObject obj = new JsonObject();
            obj.addProperty("tag", e.tag());
            if (e.pet()) {
                obj.addProperty("pet", true);
            }
            obj.addProperty("reason", e.reason());
            if (!e.unpriced().isEmpty()) {
                JsonArray up = new JsonArray();
                for (String u : e.unpriced()) {
                    up.add(u);
                }
                obj.add("unpriced", up);
            }
            arr.add(obj);
        }
        root.add("items", arr);
        return GSON.toJson(root);
    }

    private static List<String> filterUnpriced(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String u : raw) {
            if (u == null) {
                continue;
            }
            String clean = u.trim();
            if (clean.isEmpty() || clean.length() > 80 || IGNORED_UNPRICED.contains(clean)) {
                continue;
            }
            out.add(clean);
            if (out.size() >= MAX_UNPRICED_PER_ITEM) {
                break;
            }
        }
        return out;
    }

    private static int post(HttpClient http, String userAgent, String body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(URL))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", userAgent)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            return res.statusCode();
        } catch (Exception e) {
            return 0;
        }
    }
}
