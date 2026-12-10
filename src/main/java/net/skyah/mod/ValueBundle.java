package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

final class ValueBundle {
    static final int SCHEMA = 2;

    record Item(long base, double baseFactor, double recentFactor, Map<String, Double> shares,
                Map<String, Double> parts, Map<String, Long> counters) {
    }

    record Pet(long low, long mid, long max, int maxLevel, double candyFactor, double recentFactor,
               Map<String, Double> shares, Map<String, Double> parts) {
    }

    record ImprovePolicy(String mode, List<String> tags, Set<String> reasons, int maxPerSession, int samplePct) {
        static final ImprovePolicy OFF = new ImprovePolicy("off", List.of(), Set.of(), 0, 0);

        boolean active() {
            return !"off".equals(mode) && maxPerSession > 0 && samplePct > 0 && !reasons.isEmpty();
        }

        boolean allows(String tag, String reason, List<String> unpriced, int sampleBucket) {
            if (!active() || sampleBucket < 0 || sampleBucket >= samplePct || !reasons.contains(reason)) {
                return false;
            }
            return switch (mode) {
                case "all" -> true;
                case "only" -> matchesAny(tag, unpriced);
                case "except" -> !matchesAny(tag, unpriced);
                default -> false;
            };
        }

        private boolean matchesAny(String tag, List<String> unpriced) {
            if (matchesList(tag)) {
                return true;
            }
            if (unpriced != null) {
                for (String u : unpriced) {
                    if (matchesList(u)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean matchesList(String value) {
            if (value == null || value.isEmpty() || tags.isEmpty()) {
                return false;
            }
            for (String pattern : tags) {
                if (pattern.endsWith("*")) {
                    if (value.startsWith(pattern.substring(0, pattern.length() - 1))) {
                        return true;
                    }
                } else if (value.equals(pattern)) {
                    return true;
                }
            }
            return false;
        }

        static ImprovePolicy parse(JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return OFF;
            }
            JsonObject o = e.getAsJsonObject();
            String rawMode = ValueJson.asText(o.get("mode"));
            if (rawMode == null) {
                return OFF;
            }
            String mode = rawMode.trim().toLowerCase(Locale.ROOT);
            if (!mode.equals("all") && !mode.equals("only") && !mode.equals("except")) {
                return OFF;
            }
            Long maxRaw = ValueJson.asInt(o.get("max_per_session"));
            int max = maxRaw == null ? 25 : (int) Math.max(0, Math.min(25, maxRaw));
            Long pctRaw = ValueJson.asInt(o.get("sample_pct"));
            int pct = pctRaw == null ? 100 : (int) Math.max(0, Math.min(100, pctRaw));
            if (max <= 0 || pct <= 0) {
                return OFF;
            }
            Set<String> reasons = new HashSet<>();
            if (o.has("reasons") && o.get("reasons").isJsonArray()) {
                for (JsonElement r : o.getAsJsonArray("reasons")) {
                    String s = ValueJson.asText(r);
                    if ("no_base".equals(s) || "unpriced".equals(s)) {
                        reasons.add(s);
                    }
                }
            }
            if (reasons.isEmpty()) {
                reasons.add("no_base");
                reasons.add("unpriced");
            }
            List<String> tags = new ArrayList<>();
            if (o.has("tags") && o.get("tags").isJsonArray()) {
                for (JsonElement t : o.getAsJsonArray("tags")) {
                    String s = ValueJson.asText(t);
                    if (s != null && !s.isBlank() && s.length() <= 80) {
                        tags.add(s.trim());
                        if (tags.size() >= 500) {
                            break;
                        }
                    }
                }
            }
            return new ImprovePolicy(mode, List.copyOf(tags), Set.copyOf(reasons), max, pct);
        }
    }

    final long updated;
    final long liveUpdated;
    final Map<String, Long> bazaar;
    final Map<String, Long> lookup;

    final Map<String, Long> gems;
    final JsonObject upgradeCosts;
    final JsonObject gemstoneSlots;
    final Map<String, Double> all;
    final Map<String, Double> across;
    final Map<String, Item> items;
    final Map<String, Pet> pets;
    final ImprovePolicy improve;

    private ValueBundle(JsonObject root) {
        this.updated = number(root.get("updated"));
        this.liveUpdated = number(root.get("live_updated"));
        this.bazaar = prices(root.get("bazaar"));
        this.lookup = prices(root.get("lookup"));
        this.upgradeCosts = object(root.get("upgrade_costs"));
        this.gemstoneSlots = object(root.get("gemstone_slots"));
        this.all = shares(root.get("all"));
        this.across = shares(root.get("across"));
        Map<String, Long> gemPrices = new HashMap<>();
        for (Map.Entry<String, Long> e : bazaar.entrySet()) {
            String[] parts = e.getKey().split("_", -1);
            if (parts.length == 3 && parts[2].equals("GEM") && ValueTables.GEM_QUALITIES.contains(parts[0])) {
                gemPrices.put(parts[1] + ":" + parts[0], e.getValue());
            }
        }
        this.gems = gemPrices;
        Map<String, Item> itemMap = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : object(root.get("items")).entrySet()) {
            if (!e.getValue().isJsonObject()) {
                continue;
            }
            JsonObject o = e.getValue().getAsJsonObject();
            long base = number(o.get("base"));
            if (base <= 0) {
                continue;
            }
            itemMap.put(e.getKey(), new Item(base, factor(o.get("bf")), factor(o.get("rf")), shares(o.get("shares")),
                    shares(o.get("parts")), prices(o.get("counters"), true)));
        }
        this.items = itemMap;
        Map<String, Pet> petMap = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : object(root.get("pets")).entrySet()) {
            if (!e.getValue().isJsonObject()) {
                continue;
            }
            JsonObject o = e.getValue().getAsJsonObject();
            long maxLevel = number(o.get("max_lvl"));
            petMap.put(e.getKey(), new Pet(number(o.get("low")), number(o.get("mid")), number(o.get("max")),
                    maxLevel > 0 ? (int) Math.max(100, maxLevel) : 100, factor(o.get("candy")), factor(o.get("rf")),
                    shares(o.get("shares")), shares(o.get("parts"))));
        }
        this.pets = petMap;
        this.improve = ImprovePolicy.parse(root.get("improve"));
    }

    static ValueBundle parse(Reader json) throws IOException {
        JsonElement root;
        try {
            root = JsonParser.parseReader(json);
        } catch (RuntimeException e) {
            throw new IOException("value bundle is not JSON");
        }
        if (!root.isJsonObject()) {
            throw new IOException("value bundle is not an object");
        }
        JsonObject o = root.getAsJsonObject();
        if (number(o.get("schema")) != SCHEMA) {
            throw new IOException("value bundle schema " + o.get("schema") + " is not " + SCHEMA);
        }
        return new ValueBundle(o);
    }

    static ValueBundle parse(byte[] body) throws IOException {
        boolean gzip = body.length > 2 && (body[0] & 0xFF) == 0x1F && (body[1] & 0xFF) == 0x8B;
        try (Reader reader = new InputStreamReader(gzip ? new GZIPInputStream(new ByteArrayInputStream(body))
                : new ByteArrayInputStream(body), StandardCharsets.UTF_8)) {
            return parse(reader);
        }
    }

    long bazaar(String id) {
        return bazaar.getOrDefault(id, 0L);
    }

    long lookup(String id) {
        return lookup.getOrDefault(id, 0L);
    }

    long bazaarOrLookup(String id) {
        long price = bazaar(id);
        return price > 0 ? price : Math.max(0, lookup(id));
    }

    private static JsonObject object(JsonElement e) {
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static long number(JsonElement e) {
        Long n = ValueJson.asInt(e);
        return n == null ? 0 : n;
    }

    private static double factor(JsonElement e) {
        return ValueJson.isNumber(e) ? e.getAsDouble() : 1.0;
    }

    private static Map<String, Long> prices(JsonElement e) {
        return prices(e, false);
    }

    private static Map<String, Long> prices(JsonElement e, boolean keepZero) {
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object(e).entrySet()) {
            if (ValueJson.isNumber(entry.getValue())) {
                long price = number(entry.getValue());
                if (price > 0 || keepZero) {
                    out.put(entry.getKey(), price);
                }
            }
        }
        return out;
    }

    private static Map<String, Double> shares(JsonElement e) {
        Map<String, Double> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object(e).entrySet()) {
            if (ValueJson.isNumber(entry.getValue())) {
                out.put(entry.getKey(), entry.getValue().getAsDouble());
            }
        }
        return out;
    }
}
