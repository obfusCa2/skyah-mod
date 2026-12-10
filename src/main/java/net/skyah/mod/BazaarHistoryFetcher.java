package net.skyah.mod;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** On-demand async cache for skyah.net/api/bazaar/product?id=<ID>. */
final class BazaarHistoryFetcher {
    private static final String PRODUCT_URL = "https://skyah.net/api/bazaar/product?id=";
    private static final long TTL_MS = 60_000L;
    private static final int CAP = 32;

    private static final class Entry {
        final long expiresAt;
        final CompletableFuture<BazaarHistoryModel.Product> future;
        volatile BazaarHistoryModel.Product value;

        Entry(long expiresAt, CompletableFuture<BazaarHistoryModel.Product> future) {
            this.expiresAt = expiresAt;
            this.future = future;
        }
    }

    private static final LinkedHashMap<String, Entry> CACHE = new LinkedHashMap<>(32, 0.75f, true);

    private BazaarHistoryFetcher() {
    }

    static synchronized BazaarHistoryModel.Product cached(String productId) {
        if (productId == null) {
            return null;
        }
        Entry e = CACHE.get(productId.toUpperCase(Locale.ROOT));
        return e == null ? null : e.value;
    }

    static synchronized CompletableFuture<BazaarHistoryModel.Product> load(String productId) {
        String id = productId.toUpperCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Entry prev = CACHE.get(id);
        if (prev != null && prev.expiresAt > now && !prev.future.isCompletedExceptionally()) {
            return prev.future;
        }
        String url = PRODUCT_URL + URLEncoder.encode(id, StandardCharsets.UTF_8);
        CompletableFuture<BazaarHistoryModel.Product> fut = PriceCache.getText(url)
                .thenApply(BazaarHistoryModel::parse);
        Entry entry = new Entry(now + TTL_MS, fut);
        if (prev != null) {
            entry.value = prev.value;
        }
        fut.thenAccept(p -> {
            if (p != null) {
                entry.value = p;
            }
        });
        if (prev == null && CACHE.size() >= CAP) {
            CACHE.remove(CACHE.keySet().iterator().next());
        }
        CACHE.put(id, entry);
        return fut;
    }
}
