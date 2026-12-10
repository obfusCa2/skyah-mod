package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

final class PriceCache {
    static final String BASE = "https://api.skyah.net/v1";
    private static final long LBIN_TTL_MS = 2 * 60_000L;
    private static final long PRICES_TTL_MS = 10 * 60_000L;
    private static final long BAZAAR_TTL_MS = 2 * 60_000L;
    private static final long ERROR_BACKOFF_MS = 60_000L;
    private static final int MAX_BYTES = 12 * 1024 * 1024;

    record Lbin(long lowestBin, long cleanLowestBin, int listings) {
    }

    record AhStats(String name, Long lowestBin, Long cleanLowestBin, int listings, Long dayMedian, int daySales) {
    }

    record BazaarItem(String id, String name, double buy, double sell, double buyDay, double sellDay,
                      long buyWeek, long sellWeek, double npcSell) {
    }

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static volatile Map<String, Lbin> lbinMap = Collections.emptyMap();
    private static volatile Map<String, AhStats> ahMap = Collections.emptyMap();
    private static volatile Map<String, BazaarItem> bzMap = Collections.emptyMap();
    private static volatile Map<String, String> bzByName = Collections.emptyMap();

    private static volatile long lbinNextAt = 0L;
    private static volatile long pricesNextAt = 0L;
    private static volatile long bzNextAt = 0L;

    private static final AtomicBoolean lbinLoading = new AtomicBoolean();
    private static final AtomicBoolean pricesLoading = new AtomicBoolean();
    private static final AtomicBoolean bzLoading = new AtomicBoolean();
    private static final AtomicLong generation = new AtomicLong();

    private PriceCache() {
    }

    static HttpClient http() {
        return HTTP;
    }

    static long generation() {
        return generation.get();
    }

    static void tick(SkyAhConfig cfg, boolean graphKeyBound) {
        if (cfg == null) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean needAh = cfg.priceTooltips || cfg.relistPanel || cfg.undercutCheck;
        boolean needBz = cfg.priceTooltips || cfg.undercutCheck || graphKeyBound;
        if (needAh && now >= lbinNextAt) {
            fetchLbin(now);
        }
        if (needAh && now >= pricesNextAt) {
            fetchPrices(now);
        }
        if (needBz && now >= bzNextAt) {
            fetchBazaar(now);
        }
    }

    static void ensureBazaarCatalog() {
        long now = System.currentTimeMillis();
        if (bzMap.isEmpty() && now >= bzNextAt) {
            fetchBazaar(now);
        }
    }

    static void ensureAhPrices() {
        long now = System.currentTimeMillis();
        if (lbinMap.isEmpty() && now >= lbinNextAt) {
            fetchLbin(now);
        }
        if (ahMap.isEmpty() && now >= pricesNextAt) {
            fetchPrices(now);
        }
    }

    static Lbin lbin(String id) {
        return id == null ? null : lbinMap.get(id.toUpperCase(Locale.ROOT));
    }

    static AhStats ah(String id) {
        return id == null ? null : ahMap.get(id.toUpperCase(Locale.ROOT));
    }

    static Long resolveLowestBin(Lbin lb, AhStats ah) {
        if (lb != null && lb.lowestBin() > 0L) {
            return lb.lowestBin();
        }
        if (ah != null && ah.lowestBin() != null && ah.lowestBin() > 0L) {
            return ah.lowestBin();
        }
        return null;
    }

    static BazaarItem bazaar(String id) {
        return id == null ? null : bzMap.get(id.toUpperCase(Locale.ROOT));
    }

    static String resolveBazaarId(String rawId, String displayName, Map<String, Integer> enchants) {
        String candidate = normalizeItemKey(rawId, enchants, null);
        if (candidate != null && bzMap.containsKey(candidate)) {
            return candidate;
        }
        if (rawId != null) {
            String up = rawId.trim().toUpperCase(Locale.ROOT);
            if (bzMap.containsKey(up)) {
                return up;
            }
        }
        if (displayName != null) {
            String plain = cleanDisplayName(displayName);
            String byName = bzByName.get(plain.toLowerCase(Locale.ROOT));
            if (byName != null) {
                return byName;
            }
        }
        return null;
    }

    static String normalizeItemKey(String rawId, Map<String, Integer> enchants, String petInfoJson) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        String id = rawId.trim().toUpperCase(Locale.ROOT);
        if ("ENCHANTED_BOOK".equals(id) && enchants != null && enchants.size() == 1) {
            Map.Entry<String, Integer> entry = enchants.entrySet().iterator().next();
            int lvl = entry.getValue() == null ? 0 : entry.getValue();
            if (lvl >= 1 && lvl <= 50) {
                return "ENCHANTMENT_" + entry.getKey().trim().toUpperCase(Locale.ROOT) + "_" + lvl;
            }
        }
        if ("PET".equals(id) && petInfoJson != null && !petInfoJson.isBlank()) {
            try {
                JsonObject pet = JsonParser.parseString(petInfoJson).getAsJsonObject();
                String type = str(pet, "type");
                if (type != null) {
                    return "PET_" + type.toUpperCase(Locale.ROOT);
                }
            } catch (Exception ignored) {
            }
        }
        return id;
    }

    static String cleanDisplayName(String displayName) {
        if (displayName == null) {
            return "";
        }
        String s = AhSensor.plain(displayName).trim();
        s = s.replaceFirst("(?i)^(?:BUY|SELL)\\s+", "").trim();
        s = s.replaceFirst("\\s+x\\d[\\d,]*$", "").trim();
        return s;
    }

    static Map<String, Lbin> parseLowestBin(String json) {
        Map<String, Lbin> out = new HashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return out;
        }
        JsonObject items = root.getAsJsonObject().getAsJsonObject("items");
        if (items == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : items.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject o = entry.getValue().getAsJsonObject();
            long lb = lng(o, "lowest_bin", 0L);
            if (lb <= 0L) {
                continue;
            }
            long clean = lng(o, "clean_lowest_bin", lb);
            int listings = (int) lng(o, "listings", 0L);
            out.put(entry.getKey().toUpperCase(Locale.ROOT), new Lbin(lb, clean, listings));
        }
        return out;
    }

    static Map<String, AhStats> parsePrices(String json) {
        Map<String, AhStats> out = new HashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return out;
        }
        JsonObject items = root.getAsJsonObject().getAsJsonObject("items");
        if (items == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : items.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject o = entry.getValue().getAsJsonObject();
            String name = str(o, "name");
            Long lb = lngObj(o, "lowest_bin");
            Long clean = lngObj(o, "clean_lowest_bin");
            int listings = (int) lng(o, "listings", 0L);
            Long dayMed = null;
            int daySales = 0;
            JsonObject day = o.has("day") && o.get("day").isJsonObject() ? o.getAsJsonObject("day") : null;
            if (day != null) {
                dayMed = lngObj(day, "p50");
                if (dayMed == null) {
                    dayMed = lngObj(day, "mean");
                }
                daySales = (int) lng(day, "sales", 0L);
            }
            out.put(entry.getKey().toUpperCase(Locale.ROOT),
                    new AhStats(name, lb, clean, listings, dayMed, daySales));
        }
        return out;
    }

    static Map<String, BazaarItem> parseBazaar(String json) {
        Map<String, BazaarItem> out = new HashMap<>();
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return out;
        }
        JsonObject products = root.getAsJsonObject().getAsJsonObject("products");
        if (products == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : products.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject o = entry.getValue().getAsJsonObject();
            String id = entry.getKey().toUpperCase(Locale.ROOT);
            String name = str(o, "name");
            if (name == null) {
                name = id;
            }
            double buy = dbl(o, "buy", 0.0);
            double sell = dbl(o, "sell", 0.0);
            double buyDay = dbl(o, "buy_day", 0.0);
            double sellDay = dbl(o, "sell_day", 0.0);
            long buyWeek = lng(o, "buy_volume_week", 0L);
            long sellWeek = lng(o, "sell_volume_week", 0L);
            double npc = dbl(o, "npc_sell", 0.0);
            out.put(id, new BazaarItem(id, name, buy, sell, buyDay, sellDay, buyWeek, sellWeek, npc));
        }
        return out;
    }

    static void seedBazaarForTest(Map<String, BazaarItem> map) {
        bzMap = map;
        Map<String, String> names = new HashMap<>();
        for (BazaarItem item : map.values()) {
            if (item.name() != null && !item.name().isEmpty()) {
                names.put(item.name().toLowerCase(Locale.ROOT), item.id());
            }
        }
        bzByName = names;
    }

    private static void fetchLbin(long now) {
        if (!lbinLoading.compareAndSet(false, true)) {
            return;
        }
        lbinNextAt = now + LBIN_TTL_MS;
        getText(BASE + "/lowest-bin.json").whenComplete((body, err) -> {
            try {
                if (err == null && body != null) {
                    Map<String, Lbin> parsed = parseLowestBin(body);
                    if (!parsed.isEmpty()) {
                        lbinMap = parsed;
                        generation.incrementAndGet();
                    }
                } else {
                    lbinNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
                }
            } catch (Exception e) {
                lbinNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
            } finally {
                lbinLoading.set(false);
            }
        });
    }

    private static void fetchPrices(long now) {
        if (!pricesLoading.compareAndSet(false, true)) {
            return;
        }
        pricesNextAt = now + PRICES_TTL_MS;
        getText(BASE + "/prices.json").whenComplete((body, err) -> {
            try {
                if (err == null && body != null) {
                    Map<String, AhStats> parsed = parsePrices(body);
                    if (!parsed.isEmpty()) {
                        ahMap = parsed;
                        generation.incrementAndGet();
                    }
                } else {
                    pricesNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
                }
            } catch (Exception e) {
                pricesNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
            } finally {
                pricesLoading.set(false);
            }
        });
    }

    private static void fetchBazaar(long now) {
        if (!bzLoading.compareAndSet(false, true)) {
            return;
        }
        bzNextAt = now + BAZAAR_TTL_MS;
        getText(BASE + "/bazaar.json").whenComplete((body, err) -> {
            try {
                if (err == null && body != null) {
                    Map<String, BazaarItem> parsed = parseBazaar(body);
                    if (!parsed.isEmpty()) {
                        seedBazaarForTest(parsed);
                        generation.incrementAndGet();
                    }
                } else {
                    bzNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
                }
            } catch (Exception e) {
                bzNextAt = System.currentTimeMillis() + ERROR_BACKOFF_MS;
            } finally {
                bzLoading.set(false);
            }
        });
    }

    static CompletableFuture<String> getText(String url) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", "SkyAH/" + SkyAhMod.VERSION)
                .GET()
                .build();
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray()).thenApply(resp -> {
            if (resp.statusCode() != 200) {
                throw new RuntimeException("HTTP " + resp.statusCode());
            }
            byte[] bytes = resp.body();
            String enc = resp.headers().firstValue("Content-Encoding").orElse("");
            if ("gzip".equalsIgnoreCase(enc)) {
                try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                    bytes = gz.readNBytes(MAX_BYTES + 1);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
            if (bytes.length > MAX_BYTES) {
                throw new RuntimeException("Response too large");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        });
    }

    private static String str(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        try {
            String v = o.get(key).getAsString().trim();
            return v.isEmpty() ? null : v;
        } catch (Exception e) {
            return null;
        }
    }

    private static long lng(JsonObject o, String key, long def) {
        Long v = lngObj(o, key);
        return v == null ? def : v;
    }

    private static Long lngObj(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        try {
            return Math.round(o.get(key).getAsDouble());
        } catch (Exception e) {
            return null;
        }
    }

    private static double dbl(JsonObject o, String key, double def) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        try {
            double v = o.get(key).getAsDouble();
            return Double.isFinite(v) ? v : def;
        } catch (Exception e) {
            return def;
        }
    }
}
