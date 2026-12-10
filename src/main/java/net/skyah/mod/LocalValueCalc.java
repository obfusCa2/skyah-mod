package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static net.skyah.mod.ValueJson.asInt;
import static net.skyah.mod.ValueJson.asList;
import static net.skyah.mod.ValueJson.asMapping;
import static net.skyah.mod.ValueJson.asText;
import static net.skyah.mod.ValueJson.get;
import static net.skyah.mod.ValueJson.isNull;
import static net.skyah.mod.ValueJson.parseIntText;
import static net.skyah.mod.ValueJson.truthy;

final class LocalValueCalc {
    private static final long PRICE_CAP = 2_500_000_000L;
    private static final long EXTRA_REFORGE_MIN_COST = 500_000L;
    private static final long EXTRA_ENCHANT_MIN_COST = 1_000_000L;
    private static final long CROWN_COINS_CAP = 1_000_000_000L;

    private static final long UNLOCKED_INTRODUCTION_MS = 1_631_318_400_000L;

    private static final Set<String> ACROSS_KINDS = Set.of("dye", "skin", "pet_held", "pet_skin");
    private static final String PET_HELD_HIGH_KEY = "pet_held_high";
    private static final long PET_HELD_HIGH_MIN_COST = 10_000_000L;

    private static final Set<String> PLAIN_EXTRAS = Set.of("api", "color", "dungeon_item", "item_tier", "model",
            "potion", "potion_level", "potion_enhanced", "potion_extended");

    private static final Set<String> PRICED_ELSEWHERE = Set.of("skin", "divan_powder_coating", "polarvoid",
            "tuned_transmission", "ethertrans", "art_of_war", "art_of_peace", "wood_singularity", "enrichment",
            "drill_engine", "drill_fuel_tank", "drill_upgrade_module", "power_scroll", "mana_disintegrator",
            "farming_for_dummies", "bookworm_books", "additional_coins", "winning_bid", "party_hat_color",
            "rod_hook", "rod_line", "rod_sinker", "booster_tiers", "boosters", "wet_book_count", "jalapeno_count",
            "handles_found", "chimera_found", "seconds_held", "bottle_of_jyrre_seconds", "toxophilite_combat_xp",
            "potion_splash", "necromancer_souls", "necromancer_master_souls", "is_shiny", "pelts_earned",
            "party_hat_emoji");
    private static final String[] COUNTERS = {"eman_kills", "champion_combat_xp", "compact_blocks", "spider_kills",
            "expertise_kills", "hecatomb_runs", "thunder_charge", "zombie_kills", "blood_god_kills", "runic_kills",
            "farmed_cultivating", "logs_cut"};
    private static final Set<String> COUNTER_SET = Set.of(COUNTERS);
    private static final Set<String> BASE_RARITY_ITEMS = Set.of("ICE_SPRAY_WAND", "STARRED_ICE_SPRAY_WAND",
            "TRAPPER_CREST", "GHOST_BOOTS");
    private static final long[] COUNTER_EDGES = {100, 300, 1_000, 3_000, 10_000, 30_000, 100_000, 300_000,
            1_000_000, 3_000_000, 10_000_000, 30_000_000, 100_000_000, 300_000_000, 1_000_000_000};
    private static final long[] EMAN_KILL_EDGES = {1_000, 5_000, 10_000, 25_000, 50_000, 75_000, 100_000, 150_000,
            200_000};
    private static final long[] THUNDER_CHARGE_EDGES = {50_000, 150_000, 1_000_000, 5_000_000};
    private static final long[] SPIDER_KILL_EDGES = {5_000, 10_000, 25_000, 50_000, 100_000};
    private static final long[] LOGS_CUT_EDGES = {10_000, 40_000, 100_000, 200_000, 400_000, 600_000, 800_000};
    private static final long[] MIDAS_BID_EDGES = {10_000_000, 25_000_000, 50_000_000, 75_000_000, 100_000_000,
            200_000_000, 400_000_000};

    private LocalValueCalc() {
    }

    record Part(String kind, String key, String level, long cost, double share, long value, String measured) {
    }

    record Counter(String key, String level, Long value) {
    }

    record Result(String item, boolean pet, long count, Long base, long upgradesCost, Long estimate,
                  List<Part> parts, List<Counter> counters, List<String> unpriced, double factor) {
    }

    static Result estimate(ValueBundle bundle, ValueRow.Input item) {
        return estimate(bundle, ValueRow.of(item));
    }

    static Result estimate(ValueBundle bundle, JsonObject row) {
        return isPetRow(row) ? estimatePet(bundle, row) : estimateItem(bundle, row);
    }

    private record RawPart(String kind, String key, String detail, long cost) {
        String id() {
            return kind + "|" + key + "|" + detail;
        }
    }

    private static final class Parts {
        String tag = "";
        final List<RawPart> parts = new ArrayList<>();
        final List<String> unpriced = new ArrayList<>();
        final List<String> counters = new ArrayList<>();
    }

    private static Result estimateItem(ValueBundle b, JsonObject row) {
        String rawId = asText(row.get("ea_id"));
        if (rawId == null) {
            rawId = asText(row.get("tag"));
        }
        Parts parts;
        if ("ENCHANTED_BOOK".equals(rawId)) {
            Parts bookParts = standaloneBookParts(b, row);
            parts = !bookParts.parts.isEmpty() ? bookParts : parts(b, row);
        } else {
            parts = parts(b, row);
        }
        Long count = asInt(row.get("count"));
        long units = Math.max(1, count == null ? 1 : count);

        if (parts.tag.equals("ENCHANTED_BOOK") && !parts.parts.isEmpty()) {
            List<Part> bookRows = new ArrayList<>();
            long bookSum = 0;
            for (RawPart part : parts.parts) {
                bookRows.add(new Part(part.kind(), part.key(), part.detail(), part.cost(), 1.0, part.cost(), "bazaar"));
                bookSum += part.cost();
            }
            return new Result(parts.tag, false, units, 0L, bookSum, bookSum * units, bookRows, List.of(),
                    parts.unpriced, 1.0);
        }
        ValueBundle.Item item = b.items.get(parts.tag);
        long bzFallback = item == null && !parts.tag.equals("PET") && !parts.tag.equals("ENCHANTED_BOOK")
                ? b.bazaar(parts.tag) : 0L;

        double factor = item != null && !parts.parts.isEmpty() ? item.recentFactor() : 1.0;
        Long unitBase = null;
        Long unitTotal = null;
        if (item != null) {
            double base = item.base() * item.baseFactor();
            double upgrades = 0;
            for (RawPart part : parts.parts) {
                upgrades += share(b, item, part).share * part.cost();
            }
            unitBase = ValueJson.round(base * factor);
            unitTotal = ValueJson.round((base + upgrades) * factor);
        } else if (bzFallback > 0) {
            double upgrades = 0;
            for (RawPart part : parts.parts) {
                upgrades += share(b, null, part).share * part.cost();
            }
            unitBase = bzFallback;
            unitTotal = ValueJson.round(bzFallback + upgrades);
        }
        boolean scaleCounters = parts.tag.equals("UNIQUE_RUNE") || parts.tag.equals("RUNE")
                || parts.tag.equals("POTION");
        long counted = 0;
        List<Counter> counters = new ArrayList<>();
        List<String> unpriced = new ArrayList<>(parts.unpriced);
        for (String id : parts.counters) {
            int bar = id.indexOf('|');
            String name = bar < 0 ? id : id.substring(0, bar);
            String band = bar < 0 ? "" : id.substring(bar + 1);
            Long value = item == null ? null : item.counters().get(id);
            if (value == null) {
                unpriced.add(name);
            } else {
                counted += value;
            }
            Long shown = value == null ? null : (scaleCounters ? value * units : value);
            counters.add(new Counter(name, band, shown));
        }
        Long kindPrice = unmeasuredKind(b, parts.tag, counters);
        if (kindPrice != null) {
            unitBase = kindPrice;
            unitTotal = kindPrice;
            factor = 1.0;
            counted = 0;
        } else if (scaleCounters) {
            counted *= units;
        }
        List<Part> rows = new ArrayList<>();
        long cost = 0;
        for (RawPart part : parts.parts) {
            Share share = share(b, item, part);
            rows.add(new Part(part.kind(), part.key(), part.detail(), part.cost(), share.share,
                    ValueJson.round(share.share * part.cost() * factor), share.measured));
            cost += part.cost();
        }
        unpriced = sortedDistinct(unpriced);
        return new Result(parts.tag, false, units, unitBase == null ? null : unitBase * units, cost,
                unitTotal == null ? null : unitTotal + unitBase * (units - 1) + counted, rows, counters, unpriced,
                factor);
    }

    private static Long unmeasuredKind(ValueBundle b, String tag, List<Counter> counters) {
        String expected;
        if (tag.equals("UNIQUE_RUNE") || tag.equals("RUNE")) {
            expected = "rune_kind";
        } else if (tag.equals("POTION")) {
            expected = "potion_kind";
        } else {
            return null;
        }
        if (counters.size() != 1) {
            return null;
        }
        Counter only = counters.get(0);
        if (!only.key().equals(expected) || only.value() != null) {
            return null;
        }
        String kind = only.level();
        if (tag.equals("POTION") && kind.endsWith("_splash")) {
            kind = kind.substring(0, kind.length() - "_splash".length());
        }
        int sep = kind.lastIndexOf('_');
        if (sep <= 0) {
            return null;
        }
        String key = tag + "_" + kind.substring(0, sep).toUpperCase(Locale.ROOT);
        long bz = b.bazaar(key);
        if (bz > 0) {
            return bz;
        }
        ValueBundle.Item fb = b.items.get(key);
        if (fb != null && fb.base() > 0) {
            return fb.base();
        }
        long lk = b.lookup(key);
        return lk > 0 ? lk : null;
    }

    private record Share(double share, String measured) {
    }

    private static Share share(ValueBundle b, ValueBundle.Item item, RawPart part) {
        String id = part.id();
        if (item != null && item.parts().containsKey(id)) {
            return new Share(item.parts().get(id), "item");
        }
        if (ACROSS_KINDS.contains(part.kind()) && b.across.containsKey(id)) {
            return new Share(b.across.get(id), "all_items");
        }
        Double kind = item == null ? null : item.shares().get(part.kind());
        if (kind == null) {
            kind = b.all.get(part.kind());
        }
        double s = kind == null ? 1.0 : kind;
        String highKey = highCostTierKey(part.kind(), part.cost());
        if (highKey != null) {
            Double high = b.all.get(highKey);
            if (high != null && high > s) {
                s = high;
            }
        }
        return new Share(s, "kind");
    }

    private static String highCostTierKey(String kind, long cost) {
        return switch (kind) {
            case "dye" -> cost >= 25_000_000L ? "dye_high" : null;
            case "enchant" -> cost >= 15_000_000L ? "enchant_high" : null;
            case "ultimate_enchant" -> cost >= 25_000_000L ? "ultimate_enchant_high" : null;
            case "reforge" -> cost >= 5_000_000L ? "reforge_high" : null;
            default -> null;
        };
    }

    private static final class Candidates {
        String tag = "";
        String reforge;
        final TreeMap<String, Long> enchants = new TreeMap<>();
        final TreeMap<String, String> modifiers = new TreeMap<>();
    }

    private static Candidates candidates(ValueBundle b, JsonObject row) {
        Candidates out = new Candidates();
        JsonObject extras = orEmpty(asMapping(row.get("extras")));
        String tag = asText(row.get("ea_id"));
        if (tag == null) {
            tag = asText(row.get("tag"));
        }
        tag = tag == null ? "" : tag;
        String potion = asText(extras.get("potion"));
        if (potion != null && tag.equals("POTION")) {
            tag = "POTION_" + potion.toUpperCase(Locale.ROOT);
        }

        String slotTag = tag;
        List<String> reachable = reachableSlots(b, slotTag);

        String reforge = asText(row.get("reforge"));
        if (reforge != null && ValueTables.RELEVANT_REFORGES.contains(reforge.toLowerCase(Locale.ROOT))) {
            out.reforge = reforge.toLowerCase(Locale.ROOT);
        }

        TreeMap<String, Long> merged = new TreeMap<>();
        for (String container : new String[]{"enchantments", "ultimate_enchantments"}) {
            JsonObject table = asMapping(row.get(container));
            if (table == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> e : table.entrySet()) {
                String key = e.getKey().trim().toLowerCase(Locale.ROOT);
                Long level = asInt(e.getValue());
                if (level == null || key.isEmpty() || level <= 0) {
                    continue;
                }
                if (level > merged.getOrDefault(key, 0L)) {
                    merged.put(key, level);
                }
            }
        }
        for (Map.Entry<String, Long> e : merged.entrySet()) {
            if (e.getValue() < enchantMinLevel(e.getKey(), tag)) {
                continue;
            }
            String alias = ValueTables.enchantAlias(e.getKey());
            String name = alias == null ? e.getKey() : alias;
            if (e.getValue() > out.enchants.getOrDefault(name, 0L)) {
                out.enchants.put(name, e.getValue());
            }
        }

        TreeMap<String, String> mods = out.modifiers;
        Long stars = asInt(row.get("stars"));
        if (stars != null && stars != 0) {
            mods.put("upgrade_level", String.valueOf(stars));
        }
        if (truthy(row.get("recombulator"))) {
            mods.put("rarity_upgrades", "1");
        }
        String dye = asText(row.get("dye"));
        if (dye != null) {
            mods.put("dye_item", dye);
        }
        if (asText(extras.get("enrichment")) != null) {
            mods.put("talisman_enrichment", "yes");
        }
        Long wood = asInt(extras.get("wood_singularity"));
        if (wood != null) {
            mods.put("wood_singularity_count", String.valueOf(wood));
        }
        Long tuned = asInt(extras.get("tuned_transmission"));
        if (tuned != null && tuned == 4) {
            mods.put("tuned_transmission", "4");
        }
        Long hpc = asInt(row.get("hpb"));
        if (hpc == null) {
            hpc = asInt(extras.get("hpc"));
        }
        if (hpc != null) {
            if (hpc == 15) {
                mods.put("hotpc", "1");
            } else if (hpc > 10) {
                mods.put("hotpc", "0.1");
            } else if (hpc == 10) {
                mods.put("hotpc", "0");
            }
        }
        if (truthy(extras.get("art_of_peace"))) {
            mods.put("artOfPeaceApplied", "1");
        }
        Long artOfWar = asInt(extras.get("art_of_war"));
        if (artOfWar != null) {
            mods.put("art_of_war_count", String.valueOf(artOfWar));
        }
        Long dummies = asInt(extras.get("farming_for_dummies"));
        if (dummies != null) {
            mods.put("farming_for_dummies_count", String.valueOf(dummies));
        }
        JsonElement polarvoid = extras.get("polarvoid");
        if (truthy(polarvoid)) {
            Long count = ValueJson.isBool(polarvoid) ? null : asInt(polarvoid);
            mods.put("polarvoid", String.valueOf(count != null && count > 0 ? count : 1));
        }
        if (truthy(extras.get("divan_powder_coating"))) {
            mods.put("divan_powder_coating", "1");
        }
        JsonElement merge = extras.get("ethermerge");
        String ethermerge = null;
        if (ValueJson.isNumber(merge) || ValueJson.isString(merge)) {
            ethermerge = asText(merge);
        } else if (!ValueJson.isBool(merge) && truthy(extras.get("ethertrans"))) {
            ethermerge = "1";
        }
        if (ethermerge != null) {
            mods.put("ethermerge", ethermerge);
        }
        String skin = asText(row.get("pet_skin"));
        if (skin == null) {
            skin = asText(extras.get("skin"));
        }
        if (skin != null) {
            mods.put("skin", skin);
        }

        JsonElement scrollSource = isNull(row.get("ability_scrolls")) ? row.get("ability_scroll")
                : row.get("ability_scrolls");
        Long scrolls = countScrolls(scrollSource);
        if (scrolls != null && scrolls != 0) {
            mods.put("scroll_count", String.valueOf(scrolls));
        }

        JsonObject runes = asMapping(row.get("runes"));
        if (runes != null && !runes.isEmpty()) {
            String[] identity = runeIdentity(tag, runes);
            if (identity != null) {
                tag = identity[0];
                mods.put(identity[1], identity[2]);
            } else {
                for (String rune : sortedKeys(runes)) {
                    Long level = asInt(runes.get(rune));
                    String key = "RUNE_" + rune.toUpperCase(Locale.ROOT);
                    if (level != null && ValueTables.RUNE_KEYS.contains(key)) {
                        mods.put(key, String.valueOf(level));
                    }
                }
            }
        }

        JsonObject gems = orEmpty(asMapping(row.get("gems")));
        JsonElement rawUnlocked = gems.get("unlocked_slots");
        JsonArray unlocked = asList(rawUnlocked);
        if (unlocked != null) {
            if (!unlocked.isEmpty()) {
                List<String> names = new ArrayList<>();

                Set<String> allowed = reachable != null && truthy(rawUnlocked) ? new HashSet<>(reachable) : null;
                for (JsonElement slot : unlocked) {
                    String name = slotText(slot);
                    if (allowed == null || allowed.contains(name)) {
                        names.add(name);
                    }
                }
                if (!names.isEmpty()) {
                    Collections.sort(names);
                    mods.put("unlocked_slots", String.join(",", names));
                }
            }
        } else if (isNull(rawUnlocked) && beforeUnlockedIntroduction(row.get("item_created_at"))) {
            List<String> names = reachable == null ? new ArrayList<>() : new ArrayList<>(reachable);
            Long cap = asInt(row.get("gemstone_slots"));
            if (cap != null && Math.max(0, cap) < names.size()) {
                names = new ArrayList<>(names.subList(0, (int) Math.max(0, cap)));
            }
            if (!names.isEmpty()) {
                Collections.sort(names);
                mods.put("unlocked_slots", String.join(",", names));
            }
        }
        out.tag = tag;
        return out;
    }

    private static String slotText(JsonElement slot) {
        String text = asText(slot);
        return text == null ? String.valueOf(slot) : text;
    }

    private static boolean beforeUnlockedIntroduction(JsonElement value) {
        Long created = asInt(value);
        return created != null && created < UNLOCKED_INTRODUCTION_MS;
    }

    private static Long countScrolls(JsonElement value) {
        JsonArray list = asList(value);
        if (list != null) {
            return (long) list.size();
        }
        if (ValueJson.isString(value) && !value.getAsString().trim().isEmpty()) {
            long separators = value.getAsString().chars().filter(c -> c == ',' || c == ' ').count();
            return separators + 1;
        }
        return null;
    }

    private static String[] runeIdentity(String tag, JsonObject runes) {
        String prefix;
        if (tag.equals("RUNE") || tag.equals("UNIQUE_RUNE")) {
            prefix = tag;
        } else if (tag.startsWith("UNIQUE_RUNE_")) {
            prefix = "UNIQUE_RUNE";
        } else if (tag.startsWith("RUNE_")) {
            prefix = "RUNE";
        } else {
            return null;
        }
        List<String[]> entries = new ArrayList<>();
        for (String name : sortedKeys(runes)) {
            Long level = asInt(runes.get(name));
            if (level != null) {
                entries.add(new String[]{name.toUpperCase(Locale.ROOT), String.valueOf(level)});
            }
        }
        if (entries.isEmpty()) {
            return null;
        }
        if (prefix.equals(tag)) {
            return new String[]{prefix + "_" + entries.get(0)[0], "RUNE_" + entries.get(0)[0], entries.get(0)[1]};
        }
        int at = tag.indexOf("RUNE_");
        String typeInTag = at < 0 ? "" : tag.substring(at + 5);
        for (String[] entry : entries) {
            if (entry[0].equals(typeInTag)) {
                return new String[]{tag, "RUNE_" + entry[0], entry[1]};
            }
        }
        if (entries.size() == 1) {
            return new String[]{tag, "RUNE_" + entries.get(0)[0], entries.get(0)[1]};
        }
        return null;
    }

    private static long enchantMinLevel(String raw, String tag) {
        String alias = ValueTables.enchantAlias(raw);
        String name = alias == null ? raw : alias;
        if (name.equals("strong_mana") && (tag.startsWith("WISE_WITHER") || tag.startsWith("POWER_WITHER"))) {
            return 9;
        }
        Integer override = ValueTables.enchantMinOverride(name);
        if (override != null) {
            return override;
        }
        return name.startsWith("ultimate_") ? 1 : ValueTables.ENCHANT_DEFAULT_MIN;
    }

    private static Parts standaloneBookParts(ValueBundle b, JsonObject row) {
        Parts out = new Parts();
        out.tag = "ENCHANTED_BOOK";
        TreeMap<String, Long> merged = new TreeMap<>();
        for (String container : new String[]{"enchantments", "ultimate_enchantments"}) {
            JsonObject table = asMapping(row.get(container));
            if (table == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> e : table.entrySet()) {
                String key = e.getKey().trim().toLowerCase(Locale.ROOT);
                Long level = asInt(e.getValue());
                if (level == null || key.isEmpty() || level <= 0) {
                    continue;
                }
                String alias = ValueTables.enchantAlias(key);
                String canon = alias == null ? key : alias;
                if (level > merged.getOrDefault(canon, 0L)) {
                    merged.put(canon, level);
                }
            }
        }
        for (Map.Entry<String, Long> e : merged.entrySet()) {
            String enchant = e.getKey();
            long level = e.getValue();
            long real;
            if (enchantPriceIsExact(b, enchant, level)) {
                Long cost = enchantValue(b, enchant, level, "ENCHANTED_BOOK");
                if (cost == null || cost <= 0) {
                    continue;
                }
                real = cost;
            } else {
                Long book = stackingEnchantCost(b, enchant);
                if (book == null || book <= 0) {
                    continue;
                }
                real = book;
            }
            out.parts.add(new RawPart(enchant.startsWith("ultimate_") ? "ultimate_enchant" : "enchant", enchant,
                    String.valueOf(level), real));
        }
        out.parts.sort(Comparator.comparingLong(RawPart::cost).reversed().thenComparing(RawPart::key));
        return out;
    }

    private static Parts parts(ValueBundle b, JsonObject row) {
        Candidates candidates = candidates(b, row);
        String tag = candidates.tag;
        Parts out = new Parts();
        out.tag = tag;
        JsonObject extras = orEmpty(asMapping(row.get("extras")));

        long reforgeCost = candidates.reforge == null ? 0 : reforgeValue(b, candidates.reforge, false);
        if (candidates.reforge != null && reforgeCost > 0) {
            out.parts.add(new RawPart("reforge", candidates.reforge, "", reforgeCost));
        } else {
            String raw = asText(row.get("reforge"));
            if (raw != null) {
                String name = raw.trim().toLowerCase(Locale.ROOT);
                long cost = reforgeValue(b, name, true);
                if (cost >= EXTRA_REFORGE_MIN_COST) {
                    out.parts.add(new RawPart("reforge", name, "", cost));
                }
            }
        }

        Set<String> seenEnchants = new HashSet<>();
        for (Map.Entry<String, Long> e : candidates.enchants.entrySet()) {
            String enchant = e.getKey();
            long level = e.getValue();
            seenEnchants.add(enchant);
            Long cost = enchantValue(b, enchant, level, tag);
            if (cost == null || cost <= 0) {
                continue;
            }
            long real;
            if (enchantPriceIsExact(b, enchant, level)) {
                real = cost;
            } else {
                Long book = stackingEnchantCost(b, enchant);
                if (book == null) {
                    continue;
                }
                real = book;
            }
            out.parts.add(new RawPart(enchant.startsWith("ultimate_") ? "ultimate_enchant" : "enchant", enchant,
                    String.valueOf(level), real));
        }

        TreeMap<String, Long> extraEnch = new TreeMap<>();
        for (String container : new String[]{"enchantments", "ultimate_enchantments"}) {
            JsonObject table = asMapping(row.get(container));
            if (table == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> e : table.entrySet()) {
                String key = e.getKey().trim().toLowerCase(Locale.ROOT);
                Long level = asInt(e.getValue());
                if (level == null || key.isEmpty() || level <= 0) {
                    continue;
                }
                String alias = ValueTables.enchantAlias(key);
                String canon = alias == null ? key : alias;
                if (seenEnchants.contains(canon) || ValueTables.STACKING_ENCHANTS.contains(canon)) {
                    continue;
                }
                if (level > extraEnch.getOrDefault(canon, 0L)) {
                    extraEnch.put(canon, level);
                }
            }
        }
        for (Map.Entry<String, Long> e : extraEnch.entrySet()) {
            String canon = e.getKey();
            long level = e.getValue();
            if (level <= ValueTables.enchantNaturalMax(canon)) {
                continue;
            }
            if (!enchantPriceIsExact(b, canon, level)) {
                continue;
            }
            Long cost = enchantValue(b, canon, level, tag);
            if (cost != null && cost >= EXTRA_ENCHANT_MIN_COST) {
                out.parts.add(new RawPart(canon.startsWith("ultimate_") ? "ultimate_enchant" : "enchant", canon,
                        String.valueOf(level), cost));
            }
        }

        boolean isStandaloneRune = tag.equals("RUNE") || tag.equals("UNIQUE_RUNE")
                || tag.startsWith("RUNE_") || tag.startsWith("UNIQUE_RUNE_");
        for (Map.Entry<String, String> e : candidates.modifiers.entrySet()) {
            if (isStandaloneRune && e.getKey().startsWith("RUNE_")) {
                continue;
            }
            long cost = modifierValue(b, e.getKey(), e.getValue(), tag);
            if (cost > 0) {
                out.parts.add(new RawPart(modifierKind(e.getKey()), e.getKey(), e.getValue(), cost));
            }
        }

        JsonObject slots = orEmpty(asMapping(orEmpty(asMapping(row.get("gems"))).get("slots")));
        for (String slot : sortedKeys(slots)) {
            JsonElement entry = slots.get(slot);
            JsonObject map = asMapping(entry);
            String qualityText = asText(map != null ? map.get("quality") : entry);
            if (qualityText == null) {
                continue;
            }
            String quality = qualityText.toUpperCase(Locale.ROOT);
            if (!quality.equals("PERFECT") && !quality.equals("FLAWLESS")) {
                continue;
            }
            String gem = map == null ? null : asText(map.get("gem"));
            if (gem == null) {
                gem = slot.split("_", -1)[0];
            }
            gem = gem.toUpperCase(Locale.ROOT);
            long cost = b.gems.getOrDefault(gem + ":" + quality, 0L);
            if (cost > 0) {
                out.parts.add(new RawPart("gem", gem, quality, cost));
            } else {
                out.unpriced.add("gem " + gem);
            }
        }

        for (String name : new String[]{"drill_engine", "drill_fuel_tank", "drill_upgrade_module", "power_scroll"}) {
            String item = asText(extras.get(name));
            if (item == null) {
                continue;
            }
            String id = item.toUpperCase(Locale.ROOT);
            long cost = partPrice(b, id);
            if (cost == 0) {
                out.unpriced.add(name + " " + id);
            } else {
                out.parts.add(new RawPart(name.equals("power_scroll") ? "power_scroll" : "drill_part", id, "", cost));
            }
        }
        counted(b, out, extras, "mana_disintegrator", "mana_disintegrator", "MANA_DISINTEGRATOR");
        for (String name : new String[]{"rod_hook", "rod_line", "rod_sinker"}) {
            String item = asText(extras.get(name));
            if (item == null) {
                continue;
            }
            String id = item.toUpperCase(Locale.ROOT);
            long cost = partPrice(b, id);
            if (cost == 0) {
                out.unpriced.add(name + " " + id);
            } else {
                out.parts.add(new RawPart("rod_part", id, "", cost));
            }
        }
        counted(b, out, extras, "wet_book_count", "wet_book", "WET_BOOK");
        counted(b, out, extras, "jalapeno_count", "jalapeno_book", "JALAPENO_BOOK");

        JsonElement tiers = extras.get("booster_tiers");
        if (tiers != null && tiers.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : tiers.getAsJsonObject().entrySet()) {
                Long tier = asInt(e.getValue());
                booster(b, out, e.getKey(), Math.max(1, tier == null ? 1 : tier));
            }
        } else if (extras.get("boosters") != null && extras.get("boosters").isJsonArray()) {
            for (JsonElement item : extras.get("boosters").getAsJsonArray()) {
                String name = asText(item);
                if (name != null) {
                    booster(b, out, name, 1);
                }
            }
        }

        if (tag.equals("NECRONS_LADDER")) {
            out.counters.add("handles_found|" + Math.max(0, orZero(asInt(extras.get("handles_found")))));
        }
        if (tag.equals("DIANAS_BOOKSHELF")) {
            out.counters.add("chimera_found|" + Math.max(0, orZero(asInt(extras.get("chimera_found")))));
        }
        String rawEaId = asText(row.get("ea_id"));
        if ("POTION".equals(rawEaId)) {
            out.tag = "POTION";
            tag = "POTION";
            String potion = asText(extras.get("potion"));
            if (potion != null && !potion.trim().isEmpty()) {
                long lvl = orZero(asInt(extras.get("potion_level")));
                String splash = truthy(extras.get("potion_splash")) ? "_splash" : "";
                out.counters.add("potion_kind|" + potion.trim().toLowerCase(Locale.ROOT) + "_" + lvl + splash);
            }
        }
        if (isStandaloneRune) {
            JsonObject runesMap = asMapping(row.get("runes"));
            if (runesMap != null) {
                for (String runeName : sortedKeys(runesMap)) {
                    long lvl = orZero(asInt(runesMap.get(runeName)));
                    out.counters.add("rune_kind|" + runeName.trim().toLowerCase(Locale.ROOT) + "_" + lvl);
                }
            }
        }
        if ("UNIQUE_RUNE".equals(rawEaId) || "RUNE".equals(rawEaId)) {
            out.tag = rawEaId;
            tag = rawEaId;
        }
        Long aged = asInt(extras.get("seconds_held"));
        if (aged == null) {
            aged = asInt(extras.get("bottle_of_jyrre_seconds"));
        }
        if (aged != null && aged >= 0) {
            out.counters.add("aged_hours|" + (aged >= 360_000 ? "100h+" : aged >= 36_000 ? "10-100h" : "0-10h"));
        }
        if (truthy(extras.get("necromancer_master_souls"))) {
            out.counters.add("necromancer_souls|master");
        } else if (orZero(asInt(extras.get("necromancer_souls"))) >= 3) {
            out.counters.add("necromancer_souls|3+");
        }
        for (String name : COUNTERS) {
            Long value = asInt(extras.get(name));
            if (value != null && value > 0) {
                out.counters.add(counterId(name, value));
            }
        }
        if (truthy(extras.get("is_shiny"))) {
            out.counters.add("is_shiny|1");
        }
        if (tag.equals("NEW_YEAR_CAKE")) {
            Long year = asInt(row.get("year"));
            if (year != null && year > 0) {
                out.counters.add("cake_year|" + year);
            }
        }
        if (tag.equals("CROWN_OF_AVARICE")) {
            Long coins = asInt(extras.get("collected_coins"));
            if (coins == null) {
                out.unpriced.add("collected_coins");
            } else if (coins > 0) {
                out.parts.add(new RawPart("crown_coins", "collected_coins", "", Math.min(coins, CROWN_COINS_CAP)));
            }
        }
        String hat = asText(extras.get("party_hat_color"));
        if (hat != null && !hat.trim().isEmpty()) {
            out.counters.add("party_hat_color|" + hat.trim().toLowerCase(Locale.ROOT));
        }
        String hatEmoji = asText(extras.get("party_hat_emoji"));
        if (hatEmoji != null && !hatEmoji.trim().isEmpty()) {
            out.counters.add("party_hat_emoji|" + hatEmoji.trim().toLowerCase(Locale.ROOT));
        }
        if (tag.equals("ABICASE")) {
            String model = asText(extras.get("model"));
            if (model != null && !model.trim().isEmpty()) {
                out.counters.add("abicase_model|" + model.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (BASE_RARITY_ITEMS.contains(tag)) {
            Long rarity = asInt(row.get("rarity"));
            if (rarity == null && asText(row.get("rarity")) != null) {
                Integer named = ValueTables.rarityToInt(asText(row.get("rarity")).toUpperCase(Locale.ROOT));
                rarity = named == null ? null : (long) named;
            }
            if (rarity != null) {
                long base = rarity - (truthy(row.get("recombulator")) ? 1 : 0);
                if (base > 0) {
                    out.counters.add("base_rarity|" + base);
                }
            }
        } else if (extras.has("item_tier")) {
            boolean top = orZero(asInt(extras.get("item_tier"))) >= 10;
            boolean full = orZero(asInt(row.get("base_stat_boost"))) >= 50;
            if (top || full) {
                out.counters.add("dungeon_quality|" + (top && full ? "top_50" : top ? "top" : "50"));
            }
        }

        if (asText(row.get("dye")) == null) {
            JsonElement color = extras.get("color");
            Long packed = ValueJson.isIntegral(color) ? asInt(color) : null;
            String text = packed != null ? String.valueOf(packed) : asText(color);
            if (text != null && ValueTables.isRareColor(tag, text)) {
                out.unpriced.add("rare_color");
            }
        }

        Long winning = asInt(row.get("winning_bid"));
        if (winning == null) {
            winning = asInt(extras.get("winning_bid"));
        }
        Long additional = asInt(row.get("additional_coins"));
        if (additional == null) {
            additional = asInt(extras.get("additional_coins"));
        }
        long bid = saturatingAdd(Math.max(0, orZero(winning)), Math.max(0, orZero(additional)));
        boolean isMidas = tag.contains("MIDAS_SWORD") || tag.contains("MIDAS_STAFF");
        if (isMidas && bid > 0) {
            out.counters.add(counterId("midas_bid", bid));
        } else if (isMidas && winning == null && !isNull(row.get("winning_bid"))) {
            out.unpriced.add("winning_bid");
        }

        Set<String> priced = new HashSet<>();
        for (RawPart part : out.parts) {
            priced.add(part.key());
        }
        for (String name : extras.keySet()) {
            if (PLAIN_EXTRAS.contains(name) || PRICED_ELSEWHERE.contains(name) || COUNTER_SET.contains(name)
                    || priced.contains(name) || (tag.equals("CROWN_OF_AVARICE") && name.equals("collected_coins"))) {
                continue;
            }
            out.unpriced.add(name);
        }
        out.parts.removeIf(part -> part.cost() <= 0);

        String skin = asText(row.get("pet_skin"));
        if (skin == null) {
            skin = asText(extras.get("skin"));
        }
        if (skin != null && out.parts.stream().noneMatch(part -> part.kind().equals("skin"))) {
            out.unpriced.add("skin " + skin.toUpperCase(Locale.ROOT));
        }
        String dye = asText(row.get("dye"));
        if (dye != null && out.parts.stream().noneMatch(part -> part.kind().equals("dye"))) {
            out.unpriced.add("dye " + dye.toUpperCase(Locale.ROOT));
        }
        if (!isStandaloneRune) {
            JsonObject runes = asMapping(row.get("runes"));
            if (runes != null) {
                for (String rune : runes.keySet()) {
                    String key = "RUNE_" + rune.toUpperCase(Locale.ROOT);
                    if (out.parts.stream().noneMatch(part -> part.key().equals(key))) {
                        out.unpriced.add("rune " + rune.toUpperCase(Locale.ROOT));
                    }
                }
            }
        }
        out.parts.sort(Comparator.comparingLong(RawPart::cost).reversed().thenComparing(RawPart::key));
        List<String> unpriced = sortedDistinct(out.unpriced);
        out.unpriced.clear();
        out.unpriced.addAll(unpriced);
        Collections.sort(out.counters);
        return out;
    }

    private static void counted(ValueBundle b, Parts out, JsonObject extras, String name, String kind, String item) {
        Long count = asInt(extras.get(name));
        if (count == null || count <= 0) {
            return;
        }
        long price = partPrice(b, item);
        if (price == 0) {
            out.unpriced.add(name);
        } else {
            out.parts.add(new RawPart(kind, item, String.valueOf(count), price * count));
        }
    }

    private static void booster(ValueBundle b, Parts out, String name, long tier) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        String stem = switch (key) {
            case "fighting" -> "FIGHTING_BOOSTER";
            case "foraging_fortune" -> "FORAGING_FORTUNE_BOOSTER";
            case "foraging_wisdom" -> "FORAGING_WISDOM_BOOSTER";
            case "hunting_wisdom" -> "HUNTING_WISDOM_BOOSTER";
            case "sweep" -> "SWEEP_BOOSTER";
            default -> null;
        };
        if (stem == null) {
            return;
        }
        String suffix = tier <= 1 ? (key.equals("hunting_wisdom") ? "_COMMON" : "")
                : tier == 2 ? "_UNCOMMON" : tier == 3 ? "_RARE" : tier == 4 ? "_EPIC" : "_LEGENDARY";
        String id = stem + suffix;
        long cost = partPrice(b, id);
        if (cost == 0) {
            out.unpriced.add("booster " + id);
        } else {
            out.parts.add(new RawPart("booster", id, String.valueOf(tier), cost));
        }
    }

    private static long partPrice(ValueBundle b, String item) {
        String id = item.toUpperCase(Locale.ROOT);
        long price = b.bazaar(id);
        return price == 0 ? b.lookup(id) : price;
    }

    private static String modifierKind(String name) {
        return switch (name) {
            case "upgrade_level" -> "stars";
            case "rarity_upgrades" -> "recombobulator";
            case "hotpc" -> "potato_books";
            case "unlocked_slots" -> "gem_slots";
            case "talisman_enrichment" -> "enrichment";
            case "dye_item" -> "dye";
            case "ethermerge" -> "etherwarp";
            case "art_of_war_count" -> "art_of_war";
            case "artOfPeaceApplied" -> "art_of_peace";
            case "wood_singularity_count" -> "wood_singularity";
            case "scroll_count" -> "ability_scrolls";
            case "farming_for_dummies_count" -> "farming_for_dummies";
            default -> name;
        };
    }

    private static String shortNumber(long value) {
        if (value >= 1_000_000_000) {
            return value / 1_000_000_000 + "B";
        }
        if (value >= 1_000_000) {
            return value / 1_000_000 + "M";
        }
        return value >= 1_000 ? value / 1_000 + "k" : String.valueOf(value);
    }

    static String counterId(String name, long value) {
        long[] edges = switch (name) {
            case "eman_kills" -> EMAN_KILL_EDGES;
            case "spider_kills" -> SPIDER_KILL_EDGES;
            case "thunder_charge" -> THUNDER_CHARGE_EDGES;
            case "logs_cut" -> LOGS_CUT_EDGES;
            case "midas_bid" -> MIDAS_BID_EDGES;
            default -> COUNTER_EDGES;
        };
        int index = 0;
        while (index < edges.length && edges[index] <= value) {
            index++;
        }
        String band = index == 0 ? "0-" + shortNumber(edges[0])
                : index == edges.length ? shortNumber(edges[index - 1]) + "+"
                : shortNumber(edges[index - 1]) + "-" + shortNumber(edges[index]);
        return name + "|" + band;
    }

    private static long reforgeValue(ValueBundle b, String name, boolean withLookup) {
        String stone = ValueTables.reforgeStone(name);
        if (stone == null) {
            return 0;
        }
        long price = b.bazaar(stone);
        if (price <= 0 && withLookup) {
            price = Math.max(0, b.lookup(stone));
        }
        return Math.max(0, price) + ValueTables.reforgeApplyCost(name);
    }

    private static Long bazaarBook(ValueBundle b, String key) {
        long price = b.bazaar(key);
        return price > 0 && price < PRICE_CAP ? price : null;
    }

    private static String enchantUpper(String name) {
        return switch (name) {
            case "ultimate_duplex" -> "ULTIMATE_REITERATE";
            case "prismatic" -> "PRISTINE";
            default -> name.toUpperCase(Locale.ROOT);
        };
    }

    static Long enchantValue(ValueBundle b, String raw, long level, String tag) {
        String alias = ValueTables.enchantAlias(raw);
        String name = alias == null ? raw : alias;
        String upper = enchantUpper(name);
        String key = "ENCHANTMENT_" + upper + "_" + level;
        String levelOneKey = "ENCHANTMENT_" + upper + "_1";
        double[] attribute = ValueTables.enchantToAttribute(name);
        boolean stacking = attribute != null;
        Long direct = bazaarBook(b, key);

        if (name.equals("efficiency") && level >= 6) {
            return direct != null ? direct : nonZero(b.bazaar("SIL_EX"), 8_000_000) * (level - 5);
        }
        if (name.equals("scavenger") && level == 6) {
            return direct != null ? direct : nonZero(b.bazaar("GOLDEN_BOUNTY"), 1_000_000);
        }
        if (name.equals("venomous") && level == 7) {
            return direct != null ? direct : nonZero(b.bazaar("FATEFUL_STINGER"), 5_000_000)
                    + nonZero(b.bazaar("ENCHANTMENT_VENOMOUS_6"), 2_000_000);
        }
        if (name.equals("ender_slayer") && level == 7) {
            return direct != null ? direct : nonZero(b.bazaar("ENCHANTMENT_ENDER_SLAYER_6"), 1_000_000)
                    + nonZero(b.bazaar("ENDSTONE_IDOL"), 50_000_000);
        }
        String[] capstone = capstoneRecipe(name, level);
        if (capstone != null) {
            if (direct != null) {
                return direct;
            }
            long upgradeSum = 0;
            for (int i = 1; i < capstone.length; i++) {
                Long p = bazaarBook(b, capstone[i]);
                if (p != null) {
                    upgradeSum += p;
                }
            }
            if (upgradeSum > 0) {
                String baseKey = capstone[0].isEmpty() ? "ENCHANTMENT_" + upper + "_5" : capstone[0];
                Long basePrice = bazaarBook(b, baseKey);
                return (basePrice == null ? 0L : basePrice) + upgradeSum;
            }
        }

        if (!stacking) {
            if (direct != null) {
                long[] sanitized = sanitizedEnchantPrice(b, upper, level);
                if (sanitized != null && sanitized[0] > 0 && sanitized[0] < PRICE_CAP) {
                    return sanitized[0];
                }
            }
        } else if (direct != null) {
            long levelOne = b.bazaar(levelOneKey);
            if (levelOne == 0 || levelOne <= direct) {
                return direct;
            }
        }

        long levelFive = b.bazaar("ENCHANTMENT_" + upper + "_5");
        if (level > 7 && levelFive > 0 && !stacking) {
            long[] sanitized = sanitizedEnchantPrice(b, upper, 5);
            return scalePow2(sanitized != null ? sanitized[0] : levelFive, level - 5);
        }
        long levelOne = b.bazaar(levelOneKey);
        if (levelOne > 0) {
            if (attribute != null) {
                double factor = tag.equals("FUNGI_CUTTER") && name.equals("cultivating") ? 0.3 : attribute[0];
                return (long) (levelOne + factor * attribute[1] * level / 10.0);
            }
            long[] sanitized = sanitizedEnchantPrice(b, upper, 1);
            return scalePow2(sanitized != null ? sanitized[0] : levelOne, level - 1);
        }
        if (!stacking) {
            long[] sanitized = sanitizedEnchantPrice(b, upper, level);
            if (sanitized != null && sanitized[0] > 0) {
                return sanitized[0];
            }
        }
        return null;
    }

    private static String[] capstoneRecipe(String name, long level) {
        if (name.equals("piscary") && level == 7) {
            return new String[]{"ENCHANTMENT_PISCARY_6", "TROUBLED_BUBBLE"};
        }
        if (name.equals("charm") && level == 6) {
            return new String[]{"ENCHANTMENT_CHARM_5", "CHAIN_END_TIMES"};
        }
        if (name.equals("luck_of_the_sea") && level == 7) {
            return new String[]{"ENCHANTMENT_LUCK_OF_THE_SEA_6", "GOLD_BOTTLE_CAP"};
        }
        if (name.equals("pesterminator") && level == 6) {
            return new String[]{"ENCHANTMENT_PESTERMINATOR_5", "PESTHUNTING_GUIDE"};
        }
        if (name.equals("forest_pledge") && level == 6) {
            return new String[]{"ENCHANTMENT_FOREST_PLEDGE_5", "WATER_HYACINTH"};
        }
        if (name.equals("karma") && level == 6) {
            return new String[]{"ENCHANTMENT_KARMA_5", "FORESTS_FAVOR"};
        }
        if (name.equals("stealth") && level == 6) {
            return new String[]{"ENCHANTMENT_STEALTH_5", "DISTANT_ECHO"};
        }
        if (name.equals("scuba") && level == 6) {
            return new String[]{"ENCHANTMENT_SCUBA_5", "VIBRANT_CORAL"};
        }
        if (name.equals("frail") && level == 7) {
            return new String[]{"ENCHANTMENT_FRAIL_6", "SEVERED_PINCER"};
        }
        if (name.equals("smite") && level == 7) {
            return new String[]{"ENCHANTMENT_SMITE_6", "SEVERED_HAND"};
        }
        if (name.equals("bane_of_arthropods") && level == 7) {
            return new String[]{"ENCHANTMENT_BANE_OF_ARTHROPODS_6", "ENSNARED_SNAIL"};
        }
        if (name.startsWith("turbo_") && level == 6) {
            return new String[]{"", "TURBO_GOURD"};
        }
        if (name.startsWith("turbo_") && level == 7) {
            return new String[]{"", "TURBO_GOURD", "ENCHANTED_TURBO_GOURD"};
        }
        return null;
    }

    private static boolean enchantPriceIsExact(ValueBundle b, String enchant, long level) {
        String alias = ValueTables.enchantAlias(enchant);
        String name = alias == null ? enchant : alias;
        if ((name.equals("efficiency") && level >= 6) || (name.equals("scavenger") && level == 6)
                || (name.equals("venomous") && level == 7) || (name.equals("ender_slayer") && level == 7)) {
            return true;
        }
        String[] capstone = capstoneRecipe(name, level);
        if (capstone != null) {
            for (int i = 1; i < capstone.length; i++) {
                if (bazaarBook(b, capstone[i]) != null) {
                    return true;
                }
            }
        }
        String upper = enchantUpper(name);
        if (bazaarBook(b, "ENCHANTMENT_" + upper + "_" + level) == null) {
            return false;
        }
        long[] sanitized = sanitizedEnchantPrice(b, upper, level);
        return sanitized != null && sanitized[0] > 0 && sanitized[0] < PRICE_CAP;
    }

    private static Long stackingEnchantCost(ValueBundle b, String enchant) {
        String alias = ValueTables.enchantAlias(enchant);
        String name = alias == null ? enchant : alias;
        if (!ValueTables.STACKING_ENCHANTS.contains(name)) {
            return null;
        }
        return bazaarBook(b, "ENCHANTMENT_" + name.toUpperCase(Locale.ROOT) + "_1");
    }

    static long[] sanitizedEnchantPrice(ValueBundle b, String upperFamily, long targetLevel) {
        if (targetLevel < 1 || targetLevel > 10) {
            return null;
        }
        long[] raw = new long[11];
        for (int level = 1; level <= 10; level++) {
            Long price = bazaarBook(b, "ENCHANTMENT_" + upperFamily + "_" + level);
            raw[level] = price == null ? 0 : price;
        }
        int target = (int) targetLevel;
        int previousLevel = 0;
        long previousPrice = 0;
        Long out = null;
        for (int level = 1; level <= target; level++) {
            long direct = raw[level];
            Long accepted;
            if (direct != 0 && previousLevel == 0) {
                accepted = direct;
            } else if (direct != 0) {
                int diff = level - previousLevel;
                long expected = previousPrice >= 500_000 ? (long) (previousPrice * powi(1.3, diff)) : previousPrice;
                accepted = direct >= expected ? direct : scalePow2(previousPrice, diff);
            } else if (previousLevel != 0 && level == target) {
                accepted = scalePow2(previousPrice, level - previousLevel);
            } else {
                accepted = null;
            }
            if (accepted != null) {
                if (direct != 0) {
                    previousLevel = level;
                    previousPrice = accepted;
                }
                if (level == target) {
                    out = accepted;
                }
            }
        }
        return out == null ? null : new long[]{out};
    }

    private static double powi(double x, int n) {
        boolean reciprocal = n < 0;
        int exponent = Math.abs(n);
        double result = 1.0;
        while (true) {
            if ((exponent & 1) != 0) {
                result *= x;
            }
            exponent /= 2;
            if (exponent == 0) {
                break;
            }
            x *= x;
        }
        return reciprocal ? 1.0 / result : result;
    }

    private static long scalePow2(long base, long exponent) {
        if (exponent >= 0) {
            if (exponent >= 63) {
                return base == 0 ? 0 : base > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
            }
            long factor = 1L << exponent;
            long high = Math.multiplyHigh(base, factor);
            long low = base * factor;
            if ((high == 0 && low >= 0) || (high == -1 && low < 0)) {
                return low;
            }
            return base > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
        return (long) (base * Math.pow(2, exponent));
    }

    private static long starCost(ValueBundle b, String tag, long stars) {
        if (stars <= 0) {
            return 0;
        }
        JsonElement table = b.upgradeCosts.get(tag);
        JsonArray costs = asList(table);
        if (costs == null || costs.isEmpty()) {
            return 0;
        }
        long total = 0;
        int take = (int) Math.min(stars, costs.size());
        for (int tier = 0; tier < take; tier++) {
            JsonArray tierCosts = asList(costs.get(tier));
            if (tierCosts == null) {
                continue;
            }
            for (JsonElement cost : tierCosts) {
                if (!cost.isJsonObject()) {
                    continue;
                }
                JsonObject o = cost.getAsJsonObject();
                String type = o.has("type") ? ValueJson.plainText(o.get("type")).toUpperCase(Locale.ROOT) : "";
                String item;
                if (type.equals("ESSENCE")) {
                    item = "ESSENCE_" + (o.has("essence_type") ? ValueJson.plainText(o.get("essence_type")) : "");
                } else if (type.equals("ITEM")) {
                    item = o.has("item_id") ? ValueJson.plainText(o.get("item_id")) : "";
                } else {
                    continue;
                }
                total += starLine(b, item, orZero(asInt(o.get("amount"))));
            }
        }

        if (stars > costs.size()) {
            String[] masters = {"FIRST_MASTER_STAR", "SECOND_MASTER_STAR", "THIRD_MASTER_STAR",
                    "FOURTH_MASTER_STAR", "FIFTH_MASTER_STAR"};
            for (int i = 0; i < masters.length; i++) {
                boolean wanted = i == 4 ? stars == 10 : stars >= 6 + i;
                if (wanted) {
                    total += starLine(b, masters[i], 1);
                }
            }
        }
        return total;
    }

    private static long starLine(ValueBundle b, String item, long amount) {
        long price = b.bazaarOrLookup(item);
        return price != 0 ? price * amount : 1_000_000;
    }

    private static List<String> reachableSlots(ValueBundle b, String tag) {
        if (tag.isEmpty()) {
            return null;
        }
        JsonArray base = asList(b.gemstoneSlots.get(tag));
        if (base == null) {
            return null;
        }
        JsonArray starred = asList(b.gemstoneSlots.get("STARRED_" + tag));
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonArray entries : new JsonArray[]{base, starred == null ? new JsonArray() : starred}) {
            LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
            for (JsonElement entry : entries) {
                String type = entry.isJsonObject() ? asText(entry.getAsJsonObject().get("slot_type")) : null;
                if (type != null && !type.isEmpty()) {
                    counts.merge(type, 1, Integer::sum);
                }
            }
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                for (int index = 0; index < e.getValue(); index++) {
                    String name = e.getKey() + "_" + index;
                    if (seen.add(name)) {
                        out.add(name);
                    }
                }
            }
        }
        return out;
    }

    private static JsonObject pickSlot(ValueBundle b, String tag, String slot) {
        if (tag.isEmpty() || slot.isEmpty()) {
            return null;
        }
        JsonArray base = asList(b.gemstoneSlots.get(tag));
        if (base == null) {
            return null;
        }
        char last = slot.charAt(slot.length() - 1);
        if (last < '0' || last > '9') {
            return null;
        }
        String wanted = slot.length() >= 2 ? slot.substring(0, slot.length() - 2) : slot;
        JsonArray starred = asList(b.gemstoneSlots.get("STARRED_" + tag));
        for (JsonArray entries : new JsonArray[]{base, starred == null ? new JsonArray() : starred}) {
            int index = last - '0';
            for (JsonElement entry : entries) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                if (wanted.equals(asText(entry.getAsJsonObject().get("slot_type")))) {
                    if (index == 0) {
                        return entry.getAsJsonObject();
                    }
                    index--;
                }
            }
        }
        return null;
    }

    private static long slotWorth(ValueBundle b, String tag, String slots) {
        long total = 0;
        for (String raw : slots.split(",", -1)) {
            String slot = raw.trim();
            if (slot.isEmpty()) {
                continue;
            }
            JsonObject entry = pickSlot(b, tag, slot);
            JsonElement costs = entry == null ? null : entry.get("costs");
            if (costs == null || !costs.isJsonArray()) {
                continue;
            }
            for (JsonElement cost : costs.getAsJsonArray()) {
                if (!cost.isJsonObject()) {
                    continue;
                }
                JsonObject o = cost.getAsJsonObject();
                String type = o.has("type") ? ValueJson.plainText(o.get("type")).toUpperCase(Locale.ROOT) : "";
                if (type.equals("ITEM")) {
                    String item = o.has("item_id") ? ValueJson.plainText(o.get("item_id")) : "None";
                    long price = b.lookup(item);
                    if (price == 0) {
                        price = b.bazaar(item);
                    }
                    if (price != 0) {
                        total += price * orZero(asInt(o.get("amount")));
                    }
                } else {
                    total += orZero(asInt(o.get("coins")));
                }
            }
        }
        return total;
    }

    private static long scrollValue(ValueBundle b, String tag, long count) {
        if (count <= 0) {
            return 0;
        }
        if (ValueTables.WITHER_SCROLL_ITEMS.contains(tag)) {
            long total = 0;
            for (String scroll : ValueTables.WITHER_SCROLLS) {
                total += b.bazaar(scroll);
            }
            return total / 3 * count;
        }
        return ValueTables.FROG_SCROLL_ITEMS.contains(tag) ? b.bazaar("FROGS_SPIRIT_SCROLL") * count : 0;
    }

    private static long modifierValue(ValueBundle b, String key, String value, String tag) {
        switch (key) {
            case "upgrade_level":
                return starCost(b, tag, orZero(parseIntText(value)));
            case "unlocked_slots":
                return slotWorth(b, tag, value);
            case "scroll_count":
                return scrollValue(b, tag, orZero(parseIntText(value)));
            default:
                break;
        }
        LinkedHashMap<String, Long> ingredients = new LinkedHashMap<>();
        if (key.equals("skin")) {
            String upper = value.toUpperCase(Locale.ROOT);
            ingredients.merge("PET_SKIN_" + upper, 1L, Long::sum);
            ingredients.merge(upper, 1L, Long::sum);
        } else if (key.equals("dye_item")) {
            ingredients.merge(value.toUpperCase(Locale.ROOT), 1L, Long::sum);
        } else if (!ingredients(ingredients, key, value)) {
            return 0;
        }

        boolean firstOnly = key.startsWith("RUNE_");
        long total = 0;
        for (Map.Entry<String, Long> e : ingredients.entrySet()) {
            long price = b.bazaar(e.getKey());
            if (price == 0) {
                price = b.lookup(e.getKey());
            }
            if (price != 0) {
                total += price * e.getValue();
                if (firstOnly) {
                    break;
                }
            }
        }
        return total;
    }

    private static boolean ingredients(Map<String, Long> out, String key, String value) {
        if (key.startsWith("RUNE_")) {
            out.merge(key + "_" + value, 1L, Long::sum);
            Long level = parseIntText(value);
            if (level != null) {
                long count = ValueTables.SINGLE_RUNES.contains(key) ? 1 : (long) Math.pow(3.5, level - 1);
                if (count > 0) {
                    out.merge(key, count, Long::sum);
                }
                out.merge("UNIQUE_" + key, 1L, Long::sum);
            }
            return true;
        }
        if (key.equals("talisman_enrichment")) {
            out.merge(value.equals("yes") ? "TALISMAN_ENRICHMENT_FEROCITY"
                    : "TALISMAN_ENRICHMENT_" + value.toUpperCase(Locale.ROOT), 1L, Long::sum);
            return true;
        }

        String[] exact = exactRecipe(key, value);
        if (exact != null) {
            for (int i = 2; i < exact.length; i++) {
                out.merge(exact[i], Long.parseLong(exact[0]), Long::sum);
            }
            if (!exact[1].equals(value)) {
                ingredients(out, key, exact[1]);
            }
            return true;
        }
        String item = countedRecipe(key);
        if (item == null) {
            return false;
        }
        Long count = parseIntText(value);
        out.merge(item, count != null && count > 1 ? count : 1, Long::sum);
        return true;
    }

    private static String[] exactRecipe(String key, String value) {
        return switch (key + "=" + value) {
            case "rarity_upgrades=1" -> new String[]{"1", "", "RECOMBOBULATOR_3000"};
            case "ethermerge=1" -> new String[]{"1", "", "ETHERWARP_CONDUIT", "ETHERWARP_MERGER"};
            case "artOfPeaceApplied=1" -> new String[]{"1", "", "THE_ART_OF_PEACE"};
            case "art_of_war_count=1" -> new String[]{"1", "", "THE_ART_OF_WAR"};
            case "divan_powder_coating=1" -> new String[]{"1", "", "DIVAN_POWDER_COATING"};
            case "wood_singularity_count=1" -> new String[]{"1", "", "WOOD_SINGULARITY"};
            case "hotpc=1" -> new String[]{"4", "0.1", "FUMING_POTATO_BOOK"};
            case "hotpc=0.1" -> new String[]{"1", "0", "FUMING_POTATO_BOOK"};
            case "hotpc=0" -> new String[]{"10", "", "HOT_POTATO_BOOK"};
            default -> null;
        };
    }

    private static String countedRecipe(String key) {
        return switch (key) {
            case "tuned_transmission" -> "TRANSMISSION_TUNER";
            case "polarvoid" -> "POLARVOID_BOOK";
            case "farming_for_dummies_count" -> "FARMING_FOR_DUMMIES";
            default -> null;
        };
    }

    static boolean isPetRow(JsonObject row) {
        String type = asText(row.get("pet_type"));
        return (type != null && !type.trim().isEmpty())
                || (ValueJson.isString(row.get("ea_id")) && row.get("ea_id").getAsString().equals("PET"));
    }

    private static Result estimatePet(ValueBundle b, JsonObject row) {
        String type = upperOrNull(asText(row.get("pet_type")));
        String petRarity = upperOrNull(asText(row.get("pet_rarity")));
        String held = upperOrNull(asText(row.get("held_item")));
        boolean tierBoost = "PET_ITEM_TIER_BOOST".equals(held) || "TIER_BOOST".equals(held);
        String rarity;
        if (petRarity != null) {
            rarity = petRarity;
        } else {
            Long shown = asInt(row.get("rarity"));
            String display = shown != null ? ValueTables.intToRarity(shown) : upperOrNull(asText(row.get("rarity")));
            display = display == null ? "" : display;
            rarity = tierBoost && !display.isEmpty() ? ValueTables.dropOneRarity(display) : display;
        }
        String tag = type == null ? "PET" : type + "|" + rarity;
        List<RawPart> parts = new ArrayList<>();
        List<String> unpriced = new ArrayList<>();
        if (held != null) {
            long price = b.bazaarOrLookup(held);
            if (price == 0 && !held.startsWith("PET_ITEM_")) {
                price = b.bazaarOrLookup("PET_ITEM_" + held);
            }
            if (price > 0) {
                parts.add(new RawPart("pet_held", held, "", price));
            } else {
                unpriced.add("pet_held " + held);
            }
        }
        String skin = upperOrNull(asText(row.get("pet_skin")));
        if (skin != null) {
            String skinTag = skin.startsWith("PET_SKIN_") ? skin : "PET_SKIN_" + skin;
            long price = Math.max(b.bazaarOrLookup(skinTag), b.bazaarOrLookup(skin));
            if (price > 0) {
                parts.add(new RawPart("pet_skin", skinTag, "", price));
            } else {
                unpriced.add("pet_skin " + skin);
            }
        }
        parts.sort(Comparator.comparingLong(RawPart::cost).reversed().thenComparing(RawPart::key));
        unpriced = sortedDistinct(unpriced);

        ValueBundle.Pet pet = b.pets.get(tag);
        Long level = asInt(row.get("pet_level"));
        Double exp = parseDoubleLoose(row.get("pet_exp"));
        Double base = pet == null ? null : petBaseValue(pet, rarity, level == null ? 1 : level, exp,
                orZero(asInt(row.get("candy_used"))));
        double factor = base != null && !parts.isEmpty() ? pet.recentFactor() : 1.0;
        List<Part> rows = new ArrayList<>();
        long cost = 0;
        double upgrades = 0;
        for (RawPart part : parts) {
            Share share = petShare(b, pet, part);
            upgrades += share.share * part.cost();
            rows.add(new Part(part.kind(), part.key(), part.detail(), part.cost(), share.share,
                    ValueJson.round(share.share * part.cost() * factor), share.measured));
            cost += part.cost();
        }
        return new Result(tag, true, 1, base == null ? null : ValueJson.round(base * factor), cost,
                base == null ? null : ValueJson.round((base + upgrades) * factor), rows, List.of(), unpriced, factor);
    }

    private static Share petShare(ValueBundle b, ValueBundle.Pet pet, RawPart part) {
        String id = part.id();
        if (pet != null && pet.parts().containsKey(id)) {
            return new Share(pet.parts().get(id), "item");
        }
        if (ACROSS_KINDS.contains(part.kind()) && b.across.containsKey(id)) {
            return new Share(b.across.get(id), "all_items");
        }
        if ("pet_held".equals(part.kind()) && part.cost() >= PET_HELD_HIGH_MIN_COST) {
            Double high = b.all.get(PET_HELD_HIGH_KEY);
            if (high != null) {
                return new Share(high, "kind");
            }
        }
        Double kind = pet == null ? null : pet.shares().get(part.kind());
        if (kind == null) {
            kind = b.all.get(part.kind());
        }
        return new Share(kind == null ? 1.0 : kind, "kind");
    }

    static Double petBaseValue(ValueBundle.Pet pet, String rarity, long level, Double exp, long candyUsed) {
        long maxLevel = Math.max(100, pet.maxLevel());
        long lvl = Math.max(1, Math.min(maxLevel, level));
        long low = pet.low();
        long mid = pet.mid();
        long high = pet.max();
        if (low > 0 && high > 0 && high < low) {
            high = low;
        }
        if (maxLevel >= 200 && mid > 0) {
            if (low > 0 && mid < low) {
                mid = low;
            }
            if (high > 0 && mid > high) {
                mid = high;
            }
        }
        double xpMax100 = Math.max(1.0, ValueTables.petXpForLevel(rarity, 100));
        double xpMax200 = Math.max(xpMax100 + 1.0, ValueTables.petXpForLevel(rarity, 200));
        double xp = exp != null && Double.isFinite(exp) && exp >= 0 ? exp : ValueTables.petXpForLevel(rarity, lvl);
        double raw;
        if (maxLevel >= 200) {
            long aLow = low > 0 ? low : mid > 0 ? mid : high;
            long aMid = mid > 0 ? mid : low > 0 && high > 0 ? low + (high - low) / 8 : low > 0 ? low : high;
            long aHigh = high > 0 ? high : aMid;
            if (aLow <= 0 && aMid <= 0 && aHigh <= 0) {
                return null;
            }
            if (xp <= xpMax100) {
                raw = aLow + clamp01(xp / xpMax100) * (aMid - aLow);
            } else {
                raw = aMid + clamp01((xp - xpMax100) / (xpMax200 - xpMax100)) * (aHigh - aMid);
            }
        } else {
            long aLow = low > 0 ? low : high;
            long aHigh = high > 0 ? high : low;
            if (aLow <= 0 && aHigh <= 0) {
                return null;
            }
            raw = aLow + clamp01(xp / xpMax100) * (aHigh - aLow);
        }
        double candy = candyUsed > 0 && lvl >= 80 && pet.candyFactor() > 0
                ? Math.max(0.75, Math.min(1.0, pet.candyFactor())) : 1.0;
        double base = raw * candy;
        return base > 0 ? base : null;
    }

    private static Double parseDoubleLoose(JsonElement value) {
        if (ValueJson.isNumber(value)) {
            double d = value.getAsDouble();
            return Double.isFinite(d) && d >= 0 ? d : null;
        }
        String text = asText(value);
        if (text == null) {
            return null;
        }
        try {
            double d = Double.parseDouble(text.trim());
            return Double.isFinite(d) && d >= 0 ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double clamp01(double x) {
        return Double.isNaN(x) ? x : Math.max(0.0, Math.min(1.0, x));
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private static long nonZero(long value, long fallback) {
        return value != 0 ? value : fallback;
    }

    private static long saturatingAdd(long a, long b) {
        long sum = a + b;
        return ((a ^ sum) & (b ^ sum)) < 0 ? (a < 0 ? Long.MIN_VALUE : Long.MAX_VALUE) : sum;
    }

    private static JsonObject orEmpty(JsonObject o) {
        return o == null ? new JsonObject() : o;
    }

    private static String upperOrNull(String text) {
        if (text == null) {
            return null;
        }
        String upper = text.trim().toUpperCase(Locale.ROOT);
        return upper.isEmpty() ? null : upper;
    }

    private static List<String> sortedKeys(JsonObject o) {
        List<String> keys = new ArrayList<>(o.keySet());
        Collections.sort(keys);
        return keys;
    }

    private static List<String> sortedDistinct(List<String> values) {
        List<String> out = new ArrayList<>(new java.util.TreeSet<>(values));
        Collections.sort(out);
        return out;
    }
}
