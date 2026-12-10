package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ItemDetailClient {
    private static final long DETAIL_CACHE_TTL_MS = 60_000L;
    private static final int DETAIL_CACHE_CAP = 32;
    private static final int LORE_CACHE_CAP = 256;
    private static final long LORE_INFLIGHT_MS = 4_000L;
    private static final long LORE_TIMEOUT_MS = 3_500L;
    private static final long LORE_MISS_TTL_MS = 30_000L;

    private static final Set<String> KEEP_EA_KEYS = Set.of(
            "id", "rarity_upgrades", "upgrade_level", "dungeon_item_level", "dungeon_item",
            "item_tier", "modifier", "hot_potato_count", "ability_scroll", "ability_scrolls",
            "drill_part_engine", "drill_part_fuel_tank", "drill_part_upgrade_module",
            "ethermerge", "ethertrans", "divan_powder_coating", "polarvoid",
            "art_of_war_count", "artOfPeaceApplied", "farming_for_dummies_count",
            "power_ability_scroll", "tuned_transmission", "wood_singularity_count",
            "enchantments", "gems", "gemstone_slots", "runes", "attributes", "dye_item", "skin",
            "petInfo", "new_years_cake", "baseStatBoostPercentage", "talisman_enrichment",
            "is_shiny", "edition", "party_hat_color", "party_hat_emoji", "model", "thunder_charge",
            "compact_blocks", "expertise_kills", "hecatomb_s_runs", "farmed_cultivating",
            "champion_combat_xp", "bookworm_books", "toxophilite_combat_xp", "logs_cut", "pelts_earned",
            "eman_kills", "spider_kills", "zombie_kills", "raider_kills", "runic_kills", "blood_god_kills",
            "jalapeno_count", "wet_book_count", "mana_disintegrator_count", "book_of_stats",
            "winning_bid", "additional_coins", "collected_coins", "handles_found", "chimera_found",
            "seconds_held", "bottle_of_jyrre_seconds", "necromancer_souls",
            "hook", "line", "sinker", "booster_tiers", "boosters",
            "raffle_year", "potion", "potion_level", "potion_type", "enhanced", "extended", "splash"
    );
    private static final Set<String> LORE_DEPENDENT_IDS = Set.of(
            "BONE_BOOMERANG", "ITEM_SPIRIT_BOW", "LAST_BREATH",
            "SPIDER_QUEENS_STINGER", "VENOMS_TOUCH", "NEW_YEAR_CAKE"
    );

    private static final Pattern LISTED_PRICE_RE = Pattern.compile(
            "(?:Buy it now|Starting bid|Top bid):\\s*([0-9][0-9,]*)\\s*coins",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PET_LVL_RE = Pattern.compile("\\[Lvl\\s+(\\d{1,3})\\]");

    record Quota(int tokens, int max, int refillSec, int nextSec, int cooldownMs, String tier, long capturedAtMs) {
        Quota(int tokens, int max, int refillSec, int nextSec, String tier, long capturedAtMs) {
            this(tokens, max, refillSec, nextSec, 0, tier, capturedAtMs);
        }

        int liveTokens(long nowMs) {
            if (max <= 0 || refillSec <= 0) {
                return Math.max(0, tokens);
            }
            if (tokens >= max) {
                return max;
            }
            long elapsedSec = Math.max(0L, (nowMs - capturedAtMs) / 1000L);
            if (nextSec <= 0 || elapsedSec < nextSec) {
                return tokens;
            }
            long gained = 1L + (elapsedSec - nextSec) / refillSec;
            return (int) Math.min(max, tokens + gained);
        }

        int liveNextSec(long nowMs) {
            if (max <= 0 || refillSec <= 0) {
                return 0;
            }
            int cur = liveTokens(nowMs);
            if (cur >= max) {
                return 0;
            }
            long elapsedSec = Math.max(0L, (nowMs - capturedAtMs) / 1000L);
            if (nextSec > 0 && elapsedSec < nextSec) {
                return (int) (nextSec - elapsedSec);
            }
            long rem = (elapsedSec - Math.max(0, nextSec)) % refillSec;
            return (int) Math.max(1L, refillSec - rem);
        }

        boolean isActive() {
            return "active".equals(tier);
        }

        boolean isKeyInactive() {
            return "key".equals(tier);
        }
    }

    record Estimate(long fair, long quicksell, long q1, long q3, int n, double ess,
                    int confidence, Long sellTimeSec) {
    }

    record Summary(long avgPrice, int totalSales, Long sellTimeP70, Long lbin, int active, int bucketMinutes) {
    }

    record Chip(String key, String val, String label, boolean on) {
    }

    record Bucket(long epochSec, long typical, long avg, long min, long max,
                  int count, long sellTimeSec, String aid, String reforge) {
    }

    record Sample(long epochSec, long price, long rawPrice, long sellTimeSec,
                  String aid, String reforge, int stars) {
    }

    record SoldLore(String name, List<String> lines) {
    }

    record ActiveListing(String aid, long price, String name, int stars, boolean recomb,
                         String reforge, long startedAtSec) {
    }

    record DetailResult(boolean ok, String error, long retryMs, String eaId, String mode, String range,
                        boolean engineOk, Estimate estimate, Summary summary,
                        List<Chip> chips, List<Bucket> buckets, List<Sample> samples,
                        List<ActiveListing> activeList, Quota quota, String webRef) {
        DetailResult(boolean ok, String error, long retryMs, String eaId, String mode, String range,
                     boolean engineOk, Estimate estimate, Summary summary,
                     List<Chip> chips, List<Bucket> buckets, List<Sample> samples,
                     List<ActiveListing> activeList, Quota quota) {
            this(ok, error, retryMs, eaId, mode, range, engineOk, estimate, summary,
                    chips, buckets, samples, activeList, quota, null);
        }
    }

    record ItemQuery(String eaId, String displayName, String auctionId, JsonObject compactItem,
                     Long listedPrice, Long localValue, ItemStack iconStack) {
        ItemQuery(String eaId, String displayName, String auctionId, JsonObject compactItem,
                  Long listedPrice, Long localValue) {
            this(eaId, displayName, auctionId, compactItem, listedPrice, localValue, null);
        }

        boolean hasBuildContext() {
            return (auctionId != null && !auctionId.isBlank()) || compactItem != null;
        }

        int stackCount() {
            if (compactItem != null && compactItem.has("count")) {
                try {
                    return Math.max(1, compactItem.get("count").getAsInt());
                } catch (Exception ignored) {
                }
            }
            return 1;
        }
    }

    private record CacheEntry(long expiresAtMs, DetailResult result) {
    }

    private static final AtomicInteger NEXT_REQ_ID = new AtomicInteger(1);
    private static final Map<Integer, Consumer<DetailResult>> PENDING = new LinkedHashMap<>();
    private static final Map<Integer, String> PENDING_CACHE_KEY = new LinkedHashMap<>();
    private static final LinkedHashMap<String, CacheEntry> DETAIL_CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static final LinkedHashMap<String, SoldLore> LORE_CACHE = new LinkedHashMap<>(64, 0.75f, true);
    private static final Map<String, Long> LORE_INFLIGHT = new LinkedHashMap<>();
    private static final Map<String, Long> LORE_MISSING = new LinkedHashMap<>();
    private static volatile Quota latestQuota = null;
    private static volatile long nextAllowedRequestAtMs = 0L;
    private static volatile String lastOpenedEaId = null;
    private static volatile long lastOpenedAtMs = 0L;
    private static final long SAME_ITEM_FREE_WINDOW_MS = 120_000L;

    private ItemDetailClient() {
    }

    static ItemQuery fromStack(ItemStack stack, String eaId, String displayName) {
        if (stack == null || stack.isEmpty()) {
            return new ItemQuery(eaId, displayName, null, null, null, null);
        }
        List<String> lore = McCompat.lore(stack);
        Long listedPrice = parseListedPrice(lore);
        LocalValueCalc.Result localRes = ValueTooltip.peekEstimate(stack);
        Long localValue = localRes != null && localRes.estimate() != null && localRes.estimate() > 0L
                ? localRes.estimate() : null;

        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        JsonObject compactItem = null;
        if (data != null && !data.isEmpty()) {
            JsonElement raw = ValueTooltip.json(data.copyTag());
            if (raw.isJsonObject()) {
                JsonObject eaRoot = raw.getAsJsonObject();
                if (!eaRoot.has("id") && eaRoot.has("ExtraAttributes") && eaRoot.get("ExtraAttributes").isJsonObject()) {
                    eaRoot = eaRoot.getAsJsonObject("ExtraAttributes");
                }
                JsonObject filteredEa = compactEa(eaRoot);
                if (filteredEa != null) {
                    compactItem = new JsonObject();
                    compactItem.add("ea", filteredEa);
                    String hover = stack.getHoverName().getString();
                    compactItem.addProperty("name", hover);
                    compactItem.addProperty("count", Math.max(1, stack.getCount()));
                    String rarity = ValueRow.rarityFromLore(McCompat.loreUnobfuscated(stack));
                    if (rarity == null || rarity.isBlank()) {
                        rarity = ValueRow.rarityFromLore(lore);
                    }
                    if (rarity != null && !rarity.isBlank()) {
                        compactItem.addProperty("rarity", rarity);
                    }
                    if (eaId != null && LORE_DEPENDENT_IDS.contains(eaId) && !lore.isEmpty()) {
                        JsonArray loreArr = new JsonArray();
                        for (int i = 0; i < Math.min(lore.size(), 16); i++) {
                            loreArr.add(lore.get(i));
                        }
                        compactItem.add("lore", loreArr);
                    }
                    DyedItemColor dye = stack.get(DataComponents.DYED_COLOR);
                    if (dye != null) {
                        compactItem.addProperty("color", dye.rgb() & 0xFFFFFF);
                    }
                    Integer petLvl = parsePetLevelFromName(hover);
                    if (petLvl != null) {
                        compactItem.addProperty("pet_level", petLvl);
                    }
                }
            }
        }
        ItemStack icon = stack.copyWithCount(1);
        return new ItemQuery(eaId, displayName, null, compactItem, listedPrice, localValue, icon);
    }

    static ItemQuery fromFlip(Flip flip, ItemStack slotStack, String eaId, String displayName) {
        ItemQuery base = fromStack(slotStack, eaId, displayName);
        String aid = flip != null && flip.auctionId != null && !flip.auctionId.isBlank()
                ? flip.auctionId.trim() : null;
        Long listed = flip != null && flip.price > 0L
                ? flip.price : base.listedPrice();
        Long localVal = base.localValue();
        if (localVal == null && flip != null) {
            if (flip.realSell != null && flip.realSell > 0L) {
                localVal = flip.realSell;
            } else if (flip.targetSellPrice != null && flip.targetSellPrice > 0L) {
                localVal = flip.targetSellPrice;
            }
        }
        return new ItemQuery(eaId, displayName, aid, base.compactItem(), listed, localVal, base.iconStack());
    }

    static JsonObject compactEa(JsonObject ea) {
        if (ea == null || !ea.has("id")) {
            return null;
        }
        JsonObject out = new JsonObject();
        for (String k : ea.keySet()) {
            if (KEEP_EA_KEYS.contains(k)) {
                out.add(k, ea.get(k));
            }
        }
        return out.size() > 0 ? out : null;
    }

    static Long parseListedPrice(List<String> lore) {
        if (lore == null) {
            return null;
        }
        for (String line : lore) {
            if (line == null || line.isEmpty()) {
                continue;
            }
            String plain = AhSensor.plain(line);
            Matcher m = LISTED_PRICE_RE.matcher(plain);
            if (m.find()) {
                try {
                    long v = Long.parseLong(m.group(1).replace(",", ""));
                    if (v > 0L) {
                        return v;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    static Integer parsePetLevelFromName(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        Matcher m = PET_LVL_RE.matcher(AhSensor.plain(name));
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v >= 1 && v <= 200) {
                    return v;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    static Quota latestQuota() {
        return latestQuota;
    }

    static void clearQuota() {
        latestQuota = null;
        nextAllowedRequestAtMs = 0L;
        lastOpenedEaId = null;
        lastOpenedAtMs = 0L;
        synchronized (ItemDetailClient.class) {
            DETAIL_CACHE.clear();
            LORE_INFLIGHT.clear();
            LORE_MISSING.clear();
        }
    }

    static void noteCooldown(long retryMs) {
        if (retryMs > 0L) {
            long target = System.currentTimeMillis() + Math.min(30_000L, retryMs);
            if (target > nextAllowedRequestAtMs) {
                nextAllowedRequestAtMs = target;
            }
        }
    }

    static long pacingDelayMs(ItemQuery query, String mode, String range, Map<String, String> filters, boolean force) {
        if (query == null || query.eaId() == null || query.eaId().isBlank()) {
            return 0L;
        }
        if (!force && cachedDetail(query, mode, range, filters) != null) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        String normEa = query.eaId().toUpperCase(Locale.ROOT);
        if (normEa.equals(lastOpenedEaId) && now - lastOpenedAtMs < SAME_ITEM_FREE_WINDOW_MS) {
            return 0L;
        }
        return Math.max(0L, nextAllowedRequestAtMs - now);
    }

    static synchronized SoldLore cachedLore(String aid) {
        if (aid == null || aid.isEmpty()) {
            return null;
        }
        return LORE_CACHE.get(aid);
    }

    static synchronized boolean isLoreMissing(String aid) {
        if (aid == null || aid.isEmpty() || LORE_CACHE.containsKey(aid)) {
            return false;
        }
        long now = System.currentTimeMillis();
        Long missUntil = LORE_MISSING.get(aid);
        if (missUntil != null) {
            if (missUntil > now) {
                return true;
            }
            LORE_MISSING.remove(aid);
        }
        Long sentAt = LORE_INFLIGHT.get(aid);
        if (sentAt != null && now - sentAt >= LORE_TIMEOUT_MS) {
            LORE_INFLIGHT.remove(aid);
            LORE_MISSING.put(aid, now + LORE_MISS_TTL_MS);
            return true;
        }
        return false;
    }

    static void requestLore(String aid) {
        if (aid != null && !aid.isEmpty()) {
            requestLoreBatch(List.of(aid));
        }
    }

    static void requestLoreBatch(Collection<String> aids) {
        if (aids == null || aids.isEmpty()) {
            return;
        }
        FlipsSocket sock = SkyAhMod.SOCKET;
        if (sock == null || !sock.isOpen()) {
            return;
        }
        long now = System.currentTimeMillis();
        List<String> toSend = new ArrayList<>(4);
        synchronized (ItemDetailClient.class) {
            Set<String> seen = new LinkedHashSet<>();
            for (String raw : aids) {
                if (raw == null || raw.isEmpty() || !seen.add(raw)) {
                    continue;
                }
                if (LORE_CACHE.containsKey(raw)) {
                    continue;
                }
                Long missUntil = LORE_MISSING.get(raw);
                if (missUntil != null && missUntil > now) {
                    continue;
                }
                Long prev = LORE_INFLIGHT.get(raw);
                if (prev != null && now - prev < LORE_INFLIGHT_MS) {
                    continue;
                }
                LORE_INFLIGHT.put(raw, now);
                toSend.add(raw);
                if (toSend.size() >= 4) {
                    break;
                }
            }
        }
        if (toSend.isEmpty()) {
            return;
        }
        JsonObject req = new JsonObject();
        req.addProperty("type", "item_lore");
        JsonArray ids = new JsonArray();
        for (String id : toSend) {
            ids.add(id);
        }
        req.add("ids", ids);
        sock.send(req.toString());
    }

    static synchronized DetailResult cachedDetail(ItemQuery query, String mode, String range,
                                                  Map<String, String> filters) {
        String key = detailCacheKey(query, mode, range, filters);
        CacheEntry e = DETAIL_CACHE.get(key);
        if (e != null && e.expiresAtMs() > System.currentTimeMillis()) {
            return e.result();
        }
        return null;
    }

    static boolean requestDetail(ItemQuery query, String mode, String range,
                                 Map<String, String> filters, boolean force,
                                 Consumer<DetailResult> callback) {
        if (query == null || query.eaId() == null || query.eaId().isBlank()) {
            return false;
        }
        String cacheKey = detailCacheKey(query, mode, range, filters);
        if (!force) {
            DetailResult hit = cachedDetail(query, mode, range, filters);
            if (hit != null) {
                if (callback != null) {
                    callback.accept(hit);
                }
                return true;
            }
        }
        FlipsSocket sock = SkyAhMod.SOCKET;
        if (sock == null || !sock.isOpen()) {
            return false;
        }
        int reqId = NEXT_REQ_ID.getAndIncrement();
        JsonObject req = buildRequest(reqId, query, mode, range, filters);
        synchronized (ItemDetailClient.class) {
            if (PENDING.size() > 24) {
                PENDING.clear();
                PENDING_CACHE_KEY.clear();
            }
            if (callback != null) {
                PENDING.put(reqId, callback);
            }
            PENDING_CACHE_KEY.put(reqId, cacheKey);
        }
        if (!sock.send(req.toString())) {
            synchronized (ItemDetailClient.class) {
                PENDING.remove(reqId);
                PENDING_CACHE_KEY.remove(reqId);
            }
            return false;
        }
        long sentAt = System.currentTimeMillis();
        String normEa = query.eaId().toUpperCase(Locale.ROOT);
        boolean sameItem = normEa.equals(lastOpenedEaId) && sentAt - lastOpenedAtMs < SAME_ITEM_FREE_WINDOW_MS;
        if (!sameItem) {
            Quota q = latestQuota;
            int cd = q != null && q.cooldownMs() > 0 ? q.cooldownMs() : 1_000;
            nextAllowedRequestAtMs = Math.max(nextAllowedRequestAtMs, sentAt + cd);
        }
        return true;
    }

    static JsonObject buildRequest(int reqId, ItemQuery query, String mode, String range,
                                   Map<String, String> filters) {
        JsonObject req = new JsonObject();
        req.addProperty("type", "item_detail");
        req.addProperty("req_id", reqId);
        req.addProperty("ea_id", query.eaId().toUpperCase(Locale.ROOT));
        req.addProperty("mode", mode == null ? "engine" : mode);
        req.addProperty("range", range == null ? "1w" : range);
        if (query.auctionId() != null && !query.auctionId().isBlank()) {
            req.addProperty("auction_id", query.auctionId());
        }
        if (query.compactItem() != null) {
            req.add("item", query.compactItem());
        }
        if (filters != null && !filters.isEmpty()) {
            JsonObject f = new JsonObject();
            for (Map.Entry<String, String> e : filters.entrySet()) {
                String k = e.getKey();
                String v = e.getValue();
                if (k == null || v == null || v.isBlank()) {
                    continue;
                }
                if ("recombobulated".equals(k) || "ethertrans".equals(k) || "divan_powder_coating".equals(k)) {
                    f.addProperty(k, "true".equalsIgnoreCase(v));
                } else if ("stars_min".equals(k) || "stars".equals(k)) {
                    try {
                        f.addProperty(k, Integer.parseInt(v));
                    } catch (NumberFormatException ignored) {
                    }
                } else {
                    f.addProperty(k, v);
                }
            }
            if (f.size() > 0) {
                req.add("filters", f);
            }
        }
        return req;
    }

    private static String detailCacheKey(ItemQuery query, String mode, String range, Map<String, String> filters) {
        StringBuilder sb = new StringBuilder();
        sb.append(query.eaId().toUpperCase(Locale.ROOT))
                .append('|').append(mode == null ? "engine" : mode)
                .append('|').append(range == null ? "1w" : range);
        if (query.auctionId() != null) {
            sb.append("|aid:").append(query.auctionId());
        } else if (query.compactItem() != null) {
            sb.append("|item:").append(query.compactItem().toString().hashCode());
        }
        if (filters != null && !filters.isEmpty()) {
            List<String> keys = new ArrayList<>(filters.keySet());
            Collections.sort(keys);
            for (String k : keys) {
                sb.append('|').append(k).append('=').append(filters.get(k));
            }
        }
        return sb.toString();
    }

    static void onDetailFrame(String json) {
        long now = System.currentTimeMillis();
        JsonObject o;
        try {
            JsonElement el = JsonParser.parseString(json);
            if (!el.isJsonObject()) {
                return;
            }
            o = el.getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        int reqId = (int) optLong(o, "req_id", 0L);
        DetailResult res = parseDetailResult(o, now);
        if (res == null) {
            return;
        }
        if (res.quota() != null) {
            latestQuota = res.quota();
        }
        if ("cooldown".equals(res.error()) && res.retryMs() > 0L) {
            noteCooldown(res.retryMs());
        } else if (res.ok() && res.eaId() != null && !res.eaId().isEmpty()) {
            lastOpenedEaId = res.eaId().toUpperCase(Locale.ROOT);
            lastOpenedAtMs = now;
        }
        Consumer<DetailResult> cb;
        synchronized (ItemDetailClient.class) {
            cb = PENDING.remove(reqId);
            String ckey = PENDING_CACHE_KEY.remove(reqId);
            if (res.ok() && ckey != null) {
                if (DETAIL_CACHE.size() >= DETAIL_CACHE_CAP) {
                    DETAIL_CACHE.remove(DETAIL_CACHE.keySet().iterator().next());
                }
                DETAIL_CACHE.put(ckey, new CacheEntry(now + DETAIL_CACHE_TTL_MS, res));
            }
        }
        if (cb != null) {
            cb.accept(res);
        }
    }

    static void onLoreFrame(String json) {
        Map<String, SoldLore> parsed = parseLoreResult(json);
        List<String> missing = parseLoreMissing(json);
        if (parsed.isEmpty() && missing.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (ItemDetailClient.class) {
            for (Map.Entry<String, SoldLore> e : parsed.entrySet()) {
                LORE_INFLIGHT.remove(e.getKey());
                LORE_MISSING.remove(e.getKey());
                if (LORE_CACHE.size() >= LORE_CACHE_CAP) {
                    LORE_CACHE.remove(LORE_CACHE.keySet().iterator().next());
                }
                LORE_CACHE.put(e.getKey(), e.getValue());
            }
            for (String missId : missing) {
                if (!LORE_CACHE.containsKey(missId)) {
                    LORE_INFLIGHT.remove(missId);
                    LORE_MISSING.put(missId, now + LORE_MISS_TTL_MS);
                }
            }
        }
    }

    static List<String> parseLoreMissing(String json) {
        List<String> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return out;
            }
            JsonElement arr = root.getAsJsonObject().get("missing");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement el : arr.getAsJsonArray()) {
                    if (el != null && el.isJsonPrimitive()) {
                        String id = el.getAsString();
                        if (id != null && !id.isEmpty()) {
                            out.add(id);
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    static DetailResult parseDetailResult(JsonObject o, long nowMs) {
        if (o == null) {
            return null;
        }
        boolean ok = optBool(o, "ok", false);
        String error = optStr(o, "error");
        String eaId = optStr(o, "ea_id");
        String mode = optStr(o, "mode");
        String range = optStr(o, "range");
        boolean engineOk = optBool(o, "engine_ok", false);
        String webRef = optStr(o, "web_ref");
        Quota quota = parseQuota(o.get("quota"), nowMs);

        if (!ok) {
            long retryMs = optLong(o, "retry_ms", 0L);
            return new DetailResult(false, error == null ? "error" : error, Math.max(0L, retryMs),
                    eaId == null ? "" : eaId, mode == null ? "base" : mode,
                    range == null ? "1w" : range, false, null, null,
                    List.of(), List.of(), List.of(), List.of(), quota, null);
        }

        Estimate est = parseEstimate(o.get("estimate"));
        Summary sum = parseSummary(o.get("summary"));
        List<Chip> chips = parseChips(o.get("chips"));
        List<Bucket> buckets = parseBuckets(o.get("buckets"));
        List<Sample> samples = parseSamples(o.get("samples"));
        List<ActiveListing> activeList = parseActiveList(o.get("active_list"));

        return new DetailResult(true, null, 0L, eaId == null ? "" : eaId,
                mode == null ? "base" : mode, range == null ? "1w" : range,
                engineOk, est, sum, chips, buckets, samples, activeList, quota, webRef);
    }

    static String buildWebItemUrl(ItemQuery query, DetailResult detail) {
        String slug = (detail != null && detail.eaId() != null && !detail.eaId().isBlank())
                ? detail.eaId().trim().toUpperCase(Locale.ROOT)
                : (query != null && query.eaId() != null ? query.eaId().trim().toUpperCase(Locale.ROOT) : "");
        JsonObject compact = query != null ? query.compactItem() : null;
        JsonObject ea = compact != null && compact.has("ea") && compact.get("ea").isJsonObject()
                ? compact.getAsJsonObject("ea") : null;
        JsonObject petObj = parsePetInfoJson(ea != null ? ea.get("petInfo") : null);
        if (("PET".equals(slug) || slug.isEmpty()) && petObj != null) {
            String pt = optStr(petObj, "type");
            if (pt != null && !pt.isBlank()) {
                slug = "PET_" + pt.trim().toUpperCase(Locale.ROOT);
            }
        }
        String base = "https://skyah.net/item/" + enc(slug);
        List<String> params = new ArrayList<>();

        String ref = (query != null && query.auctionId() != null && !query.auctionId().isBlank())
                ? query.auctionId().trim()
                : (detail != null && detail.engineOk() && detail.webRef() != null && !detail.webRef().isBlank()
                ? detail.webRef().trim() : null);
        if (ref != null) {
            addParam(params, "auction", ref);
        }

        boolean isPet = slug.startsWith("PET_") || "PET".equals(slug);
        if (isPet) {
            if (petObj != null) {
                String tier = optStr(petObj, "tier");
                if (tier != null && !tier.isBlank()) {
                    addParam(params, "pet_rarity", tier.trim().toUpperCase(Locale.ROOT));
                }
                String held = optStr(petObj, "heldItem");
                if (held != null && !held.isBlank()) {
                    addParam(params, "pet_held_item", held.trim());
                }
                String skin = optStr(petObj, "skin");
                if (skin != null && !skin.isBlank()) {
                    addParam(params, "pet_skin", skin.trim());
                }
            }
            if (compact != null) {
                int lvl = (int) optLong(compact, "pet_level", 0L);
                if (lvl >= 1 && lvl <= 200) {
                    int maxCap = (slug.equals("PET_GOLDEN_DRAGON") || slug.equals("PET_JADE_DRAGON")
                            || slug.equals("PET_ROSE_DRAGON") || lvl > 100) ? 200 : 100;
                    int lo = Math.max(1, lvl - 5);
                    int hi = Math.min(maxCap, lvl + 5);
                    if (lvl == 100 || lvl == 200) {
                        lo = lvl;
                        hi = lvl;
                    }
                    addParam(params, "pet_level_min", Integer.toString(lo));
                    addParam(params, "pet_level_max", Integer.toString(hi));
                }
            }
        } else if (ea != null) {
            String reforge = optStr(ea, "modifier");
            if (reforge != null && !reforge.isBlank()) {
                addParam(params, "reforge", reforge.trim().toLowerCase(Locale.ROOT));
            }
            int stars = (int) optLong(ea, "upgrade_level", 0L);
            if (stars <= 0) {
                stars = (int) optLong(ea, "dungeon_item_level", 0L);
            }
            if (stars > 0 && stars <= 10) {
                addParam(params, "stars", Integer.toString(stars));
            }
            if (optLong(ea, "rarity_upgrades", 0L) > 0L) {
                addParam(params, "recombobulated", "true");
            }
            if (optLong(ea, "ethermerge", 0L) > 0L || optLong(ea, "ethertrans", 0L) > 0L) {
                addParam(params, "ethertrans", "true");
            }
            if (optLong(ea, "artOfPeaceApplied", 0L) > 0L) {
                addParam(params, "art_of_peace", "true");
            }
            if (optLong(ea, "art_of_war_count", 0L) > 0L) {
                addParam(params, "art_of_war", "true");
            }
            if (optLong(ea, "divan_powder_coating", 0L) > 0L) {
                addParam(params, "divan_powder_coating", "true");
            }
            if (optLong(ea, "wood_singularity_count", 0L) > 0L) {
                addParam(params, "wood_singularity", "true");
            }
            if (optBool(ea, "is_shiny", false) || optLong(ea, "is_shiny", 0L) > 0L) {
                addParam(params, "is_shiny", "true");
            }
            String dye = optStr(ea, "dye_item");
            if (dye != null && !dye.isBlank()) {
                addParam(params, "dye", dye.trim());
            }
            String enrich = optStr(ea, "talisman_enrichment");
            if (enrich != null && !enrich.isBlank()) {
                addParam(params, "enrichment", enrich.trim());
            }
            String pScroll = optStr(ea, "power_ability_scroll");
            if (pScroll != null && !pScroll.isBlank()) {
                addParam(params, "power_scroll", pScroll.trim());
            }
            String engine = optStr(ea, "drill_part_engine");
            if (engine != null && !engine.isBlank()) {
                addParam(params, "drill_engine", engine.trim());
            }
            String tank = optStr(ea, "drill_part_fuel_tank");
            if (tank != null && !tank.isBlank()) {
                addParam(params, "drill_fuel_tank", tank.trim());
            }
            String modPart = optStr(ea, "drill_part_upgrade_module");
            if (modPart != null && !modPart.isBlank()) {
                addParam(params, "drill_upgrade_module", modPart.trim());
            }
            JsonElement scrollsEl = ea.has("ability_scroll") ? ea.get("ability_scroll") : ea.get("ability_scrolls");
            if (scrollsEl != null && scrollsEl.isJsonArray()) {
                for (JsonElement s : scrollsEl.getAsJsonArray()) {
                    if (s != null && s.isJsonPrimitive()) {
                        String sv = s.getAsString().trim();
                        if (!sv.isEmpty()) {
                            addParam(params, "ability_scroll", sv);
                        }
                    }
                }
            }
            if ("NEW_YEAR_CAKE".equals(slug)) {
                int yr = (int) optLong(ea, "new_years_cake", 0L);
                if (yr > 0) {
                    addParam(params, "year_min", Integer.toString(yr));
                    addParam(params, "year_max", Integer.toString(yr));
                }
            }
            if (compact != null) {
                int cnt = (int) optLong(compact, "count", 1L);
                if (cnt > 1) {
                    addParam(params, "count_min", Integer.toString(cnt));
                    addParam(params, "count_max", Integer.toString(cnt));
                }
            }
        }
        return params.isEmpty() ? base : base + "?" + String.join("&", params);
    }

    private static JsonObject parsePetInfoJson(JsonElement el) {
        if (el == null || el.isJsonNull()) {
            return null;
        }
        if (el.isJsonObject()) {
            return el.getAsJsonObject();
        }
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            try {
                JsonElement parsed = JsonParser.parseString(el.getAsString());
                if (parsed.isJsonObject()) {
                    return parsed.getAsJsonObject();
                }
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    private static void addParam(List<String> params, String key, String val) {
        params.add(enc(key) + "=" + enc(val));
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    static Map<String, SoldLore> parseLoreResult(String json) {
        Map<String, SoldLore> out = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return out;
            }
            JsonElement loreEl = root.getAsJsonObject().get("lore");
            if (loreEl == null || !loreEl.isJsonObject()) {
                return out;
            }
            JsonObject loreMap = loreEl.getAsJsonObject();
            for (String aid : loreMap.keySet()) {
                JsonElement entry = loreMap.get(aid);
                if (entry == null || !entry.isJsonObject()) {
                    continue;
                }
                JsonObject eo = entry.getAsJsonObject();
                String name = optStr(eo, "name");
                List<String> lines = new ArrayList<>();
                JsonElement arr = eo.get("lore");
                if (arr != null && arr.isJsonArray()) {
                    for (JsonElement line : arr.getAsJsonArray()) {
                        if (line != null && line.isJsonPrimitive()) {
                            lines.add(line.getAsString());
                        }
                    }
                }
                out.put(aid, new SoldLore(name == null ? "" : name, lines));
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private static Quota parseQuota(JsonElement el, long nowMs) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        int tokens = (int) optLong(o, "tokens", 0L);
        int max = (int) optLong(o, "max", 0L);
        int refill = (int) optLong(o, "refill_s", 0L);
        int next = (int) optLong(o, "next_s", 0L);
        int cooldownMs = (int) optLong(o, "cooldown_ms", 0L);
        String tier = optStr(o, "tier");
        return new Quota(tokens, max, refill, next, Math.max(0, cooldownMs), tier == null ? "free" : tier, nowMs);
    }

    private static Estimate parseEstimate(JsonElement el) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        long fair = optLong(o, "fair", 0L);
        long qs = optLong(o, "quicksell", 0L);
        long q1 = optLong(o, "q1", 0L);
        long q3 = optLong(o, "q3", 0L);
        int n = (int) optLong(o, "n", 0L);
        double ess = optDouble(o, "ess", 0.0);
        int conf = (int) optLong(o, "confidence", 0L);
        long st = optLong(o, "sell_time_s", 0L);
        return new Estimate(fair, qs, q1, q3, n, ess, conf, st > 0L ? st : null);
    }

    private static Summary parseSummary(JsonElement el) {
        if (el == null || !el.isJsonObject()) {
            return new Summary(0L, 0, null, null, 0, 60);
        }
        JsonObject o = el.getAsJsonObject();
        long avg = optLong(o, "avg_price", 0L);
        int total = (int) optLong(o, "total_sales", 0L);
        long st = optLong(o, "sell_time_p70", 0L);
        long lbin = optLong(o, "lbin", 0L);
        int active = (int) optLong(o, "active", 0L);
        int bm = (int) optLong(o, "bucket_minutes", 60L);
        return new Summary(avg, total, st > 0L ? st : null, lbin > 0L ? lbin : null, active, bm);
    }

    private static List<Chip> parseChips(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<Chip> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                continue;
            }
            JsonObject o = item.getAsJsonObject();
            String k = optStr(o, "key");
            String v = optStr(o, "val");
            String lbl = optStr(o, "label");
            boolean on = optBool(o, "on", false);
            if (k != null && v != null && lbl != null) {
                out.add(new Chip(k, v, lbl, on));
            }
        }
        return out;
    }

    private static List<ActiveListing> parseActiveList(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<ActiveListing> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                continue;
            }
            JsonObject o = item.getAsJsonObject();
            String aid = optStr(o, "aid");
            long price = optLong(o, "price", 0L);
            if (aid == null || aid.isEmpty() || price <= 0L) {
                continue;
            }
            String name = optStr(o, "name");
            int stars = (int) optLong(o, "stars", 0L);
            boolean recomb = optBool(o, "recomb", false);
            String reforge = optStr(o, "reforge");
            long startedAt = optLong(o, "started_at", 0L);
            out.add(new ActiveListing(aid, price, name == null ? "" : name, Math.max(0, stars),
                    recomb, reforge == null ? "" : reforge, Math.max(0L, startedAt)));
            if (out.size() >= 20) {
                break;
            }
        }
        return out;
    }

    private static List<Bucket> parseBuckets(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<Bucket> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                continue;
            }
            JsonObject o = item.getAsJsonObject();
            long t = optLong(o, "t", 0L);
            long typ = optLong(o, "typ", 0L);
            long avg = optLong(o, "avg", typ);
            if (t <= 0L || (typ <= 0L && avg <= 0L)) {
                continue;
            }
            long min = optLong(o, "min", typ);
            long max = optLong(o, "max", typ);
            int n = (int) optLong(o, "n", 1L);
            long s = optLong(o, "s", 0L);
            String aid = optStr(o, "aid");
            String rf = optStr(o, "rf");
            out.add(new Bucket(t, typ > 0L ? typ : avg, avg, min, max, n, s,
                    aid == null ? "" : aid, rf == null ? "" : rf));
        }
        return out;
    }

    private static List<Sample> parseSamples(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<Sample> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                continue;
            }
            JsonObject o = item.getAsJsonObject();
            long t = optLong(o, "t", 0L);
            long p = optLong(o, "p", 0L);
            if (t <= 0L || p <= 0L) {
                continue;
            }
            long raw = optLong(o, "raw", p);
            long s = optLong(o, "s", 0L);
            String aid = optStr(o, "aid");
            String rf = optStr(o, "rf");
            int st = (int) optLong(o, "st", 0L);
            out.add(new Sample(t, p, raw > 0L ? raw : p, s,
                    aid == null ? "" : aid, rf == null ? "" : rf, st));
        }
        return out;
    }

    private static String optStr(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return null;
        }
        try {
            return e.getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long optLong(JsonObject o, String key, long def) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return def;
        }
        try {
            return Math.round(e.getAsDouble());
        } catch (Exception ignored) {
            return def;
        }
    }

    private static double optDouble(JsonObject o, String key, double def) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return def;
        }
        try {
            double v = e.getAsDouble();
            return Double.isFinite(v) ? v : def;
        } catch (Exception ignored) {
            return def;
        }
    }

    private static boolean optBool(JsonObject o, String key, boolean def) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return def;
        }
        try {
            return e.getAsBoolean();
        } catch (Exception ignored) {
            return def;
        }
    }
}
