package net.skyah.mod;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

final class AhHistoryFetcher {
    private static final String BASE_URL = PriceCache.BASE + "/history/";
    private static final long TTL_MS = 300_000L;
    private static final int CAP = 32;

    private static final class Entry {
        final long expiresAt;
        final CompletableFuture<AhHistoryModel.History> future;
        volatile AhHistoryModel.History value;

        Entry(long expiresAt, CompletableFuture<AhHistoryModel.History> future) {
            this.expiresAt = expiresAt;
            this.future = future;
        }
    }

    private static final LinkedHashMap<String, Entry> CACHE = new LinkedHashMap<>(32, 0.75f, true);

    private AhHistoryFetcher() {
    }

    private static String cacheKey(String itemId, String res) {
        return itemId.toUpperCase(Locale.ROOT) + "|" + res;
    }

    static synchronized AhHistoryModel.History cached(String itemId, String res) {
        if (itemId == null) {
            return null;
        }
        Entry e = CACHE.get(cacheKey(itemId, res));
        return e == null ? null : e.value;
    }

    static synchronized boolean isDone(String itemId, String res) {
        if (itemId == null || itemId.isBlank()) {
            return true;
        }
        String r = "hour".equals(res) ? "hour" : "day";
        Entry e = CACHE.get(cacheKey(itemId, r));
        return e != null && e.future.isDone();
    }

    static synchronized AhHistoryModel.History peekOrLoad(String itemId, String res) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        String r = "hour".equals(res) ? "hour" : "day";
        String key = cacheKey(itemId, r);
        long now = System.currentTimeMillis();
        Entry prev = CACHE.get(key);
        if (prev == null || (prev.expiresAt <= now && prev.future.isDone())) {
            load(itemId, r);
            prev = CACHE.get(key);
        }
        return prev == null ? null : prev.value;
    }

    static synchronized CompletableFuture<AhHistoryModel.History> load(String itemId, String res) {
        String id = itemId.toUpperCase(Locale.ROOT);
        String r = "hour".equals(res) ? "hour" : "day";
        String key = cacheKey(id, r);
        long now = System.currentTimeMillis();
        Entry prev = CACHE.get(key);
        if (prev != null && prev.expiresAt > now && !prev.future.isCompletedExceptionally()) {
            return prev.future;
        }
        String url = BASE_URL + URLEncoder.encode(id, StandardCharsets.UTF_8) + "?res=" + r;
        CompletableFuture<AhHistoryModel.History> fut = PriceCache.getText(url)
                .thenApply(AhHistoryModel::parse);
        Entry entry = new Entry(now + TTL_MS, fut);
        if (prev != null) {
            entry.value = prev.value;
        }
        fut.thenAccept(h -> {
            if (h != null) {
                entry.value = h;
            }
        });
        if (prev == null && CACHE.size() >= CAP) {
            CACHE.remove(CACHE.keySet().iterator().next());
        }
        CACHE.put(key, entry);
        return fut;
    }
}
