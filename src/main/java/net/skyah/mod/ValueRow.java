package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.skyah.mod.ValueJson.get;
import static net.skyah.mod.ValueJson.isNull;
import static net.skyah.mod.ValueJson.present;
import static net.skyah.mod.ValueJson.strictInt;
import static net.skyah.mod.ValueJson.stripped;

final class ValueRow {
    private static final Pattern LEVEL = Pattern.compile("\\[lvl\\s*([0-9]+)\\]", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR = Pattern.compile("year\\s*([0-9]{1,4})", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAMP = Pattern.compile("[0-9]{10,}");
    private static final String[] FRAGMENT_SYMBOLS = {"⚚", "âšš"};

    private ValueRow() {
    }

    record Input(JsonObject attributes, int count, Long color, String rarity, String name, List<String> lore) {
        Input {
            lore = lore == null ? List.of() : lore;
        }
    }

    static String plain(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length() && text.charAt(i + 1) != '\n') {
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static String plainUnobfuscated(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        boolean obf = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length() && text.charAt(i + 1) != '\n') {
                char code = Character.toLowerCase(text.charAt(++i));
                if (code == 'k') {
                    obf = true;
                } else if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f') || code == 'r') {
                    obf = false;
                }
            } else if (!obf) {
                out.append(c);
            }
        }
        return out.toString();
    }

    static String rarityFromLore(List<String> lore) {
        if (lore == null) {
            return null;
        }
        for (int i = lore.size() - 1; i >= 0; i--) {
            String raw = lore.get(i);
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            if (raw.indexOf('§') >= 0) {
                String r = matchRarityLine(plainUnobfuscated(raw));
                if (r != null) {
                    return r;
                }
            }
            String r = matchRarityLine(plain(raw));
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private static String matchRarityLine(String raw) {
        String line = raw == null ? "" : raw.trim();
        if (line.isEmpty()) {
            return null;
        }
        List<String> starts = new ArrayList<>(6);
        starts.add(line);
        if (line.length() > 2 && line.charAt(1) == ' ') {
            starts.add(line.substring(2).trim());
        } else if (line.length() > 2 && !Character.isWhitespace(line.charAt(0)) && Character.isUpperCase(line.charAt(1))) {
            starts.add(line.substring(1).trim());
        }
        for (int j = 0, n = starts.size(); j < n; j++) {
            String s = starts.get(j);
            if (s.startsWith("SHINY ")) {
                String rest = s.substring(6).trim();
                starts.add(rest);
                if (rest.length() > 2 && rest.charAt(1) == ' ') {
                    starts.add(rest.substring(2).trim());
                } else if (rest.length() > 2 && Character.isUpperCase(rest.charAt(1))) {
                    starts.add(rest.substring(1).trim());
                }
            }
        }
        for (String start : starts) {
            for (String name : new String[]{"VERY SPECIAL", "LEGENJERRY", "LEGENDARY", "UNCOMMON", "ULTIMATE",
                    "SPECIAL", "MYTHIC", "DIVINE", "COMMON", "EPIC", "RARE"}) {
                if (start.startsWith(name) && (start.length() == name.length()
                        || !Character.isLetterOrDigit(start.charAt(name.length())))) {
                    return "LEGENJERRY".equals(name) ? "LEGENDARY" : name.replace(' ', '_');
                }
            }
        }
        return null;
    }

    static JsonObject of(Input in) {
        JsonObject ea = in.attributes() == null ? new JsonObject() : in.attributes();
        String id = ValueJson.isString(ea.get("id")) ? ea.get("id").getAsString() : null;
        String name = plain(in.name());
        JsonObject row = new JsonObject();
        put(row, "ea_id", id);
        row.addProperty("count", in.count());
        put(row, "reforge", ValueJson.isString(ea.get("modifier")) && !ea.get("modifier").getAsString().isEmpty()
                ? ea.get("modifier").getAsString() : null);

        JsonElement stars = get(ea, "upgrade_level");
        Long starCount = strictInt(stars);
        if (starCount == null || starCount <= 0) {
            stars = ea.has("dungeon_item_level") ? get(ea, "dungeon_item_level") : stars;
        }
        put(row, "stars", strictInt(stars));
        row.addProperty("recombulator", present(get(ea, "rarity_upgrades")));
        put(row, "hpb", strictInt(get(ea, "hot_potato_count")));
        put(row, "base_stat_boost", strictInt(get(ea, "baseStatBoostPercentage")));

        JsonObject pet = petInfo(get(ea, "petInfo"));
        String petTier = pet == null ? null : textOf(pet.get("tier"));
        Integer rarity = in.rarity() == null ? null : ValueTables.rarityToInt(in.rarity().toUpperCase(Locale.ROOT));
        if (rarity == null && petTier != null) {
            rarity = ValueTables.rarityToInt(petTier.toUpperCase(Locale.ROOT));
        }
        put(row, "rarity", rarity == null ? null : (long) rarity);

        if ("NEW_YEAR_CAKE".equals(id)) {
            Long year = firstNumber(YEAR, name);
            for (String line : in.lore()) {
                if (year != null) {
                    break;
                }
                year = firstNumber(YEAR, plain(line));
            }
            put(row, "year", year != null ? year : strictInt(get(ea, "new_years_cake")));
        }
        put(row, "dye", stripped(get(ea, "dye_item")));
        row.add("extras", extras(id, name, in.lore(), ea, in.color()));

        JsonObject normal = new JsonObject();
        JsonObject ultimate = new JsonObject();
        if (get(ea, "enchantments") != null && get(ea, "enchantments").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : get(ea, "enchantments").getAsJsonObject().entrySet()) {
                String key = e.getKey().toLowerCase(Locale.ROOT);
                Long level = strictInt(e.getValue());
                if (level != null) {
                    (key.startsWith("ultimate_") ? ultimate : normal).addProperty(key, level);
                }
            }
        }
        if (!normal.isEmpty()) {
            row.add("enchantments", normal);
        }
        if (!ultimate.isEmpty()) {
            row.add("ultimate_enchantments", ultimate);
        }

        JsonObject gems = normalizeGems(get(ea, "gems"));
        if (gems != null && !gems.isEmpty()) {
            row.add("gems", gems);
        } else if (get(ea, "gems") != null) {
            row.add("gems", get(ea, "gems"));
        }
        if (get(ea, "runes") != null) {
            row.add("runes", get(ea, "runes"));
        }
        if (get(ea, "attributes") != null) {
            row.add("attributes", get(ea, "attributes"));
        }
        JsonElement scrolls = present(get(ea, "ability_scrolls")) ? get(ea, "ability_scrolls") : get(ea, "ability_scroll");
        if (scrolls != null && scrolls.isJsonArray()) {
            List<String> sorted = new ArrayList<>();
            for (JsonElement scroll : scrolls.getAsJsonArray()) {
                sorted.add(ValueJson.plainText(scroll));
            }
            Collections.sort(sorted);
            JsonArray list = new JsonArray();
            sorted.forEach(list::add);
            scrolls = list;
        }
        if (scrolls != null) {
            row.add("ability_scrolls", scrolls);
        }

        if (pet != null) {
            put(row, "pet_type", textOf(pet.get("type")));
            put(row, "pet_rarity", petTier);
            put(row, "held_item", textOf(pet.get("heldItem")));
            JsonElement candy = pet.get("candyUsed");
            put(row, "candy_used", ValueJson.isBool(candy) || ValueJson.isIntegral(candy) ? strictInt(candy) : null);
            put(row, "pet_skin", present(pet.get("skin")) ? textOf(pet.get("skin")) : null);
        }
        if ("PET".equals(id) || !isNull(ea.get("petInfo"))) {
            Long level = firstNumber(LEVEL, name);
            for (String line : in.lore()) {
                if (level != null) {
                    break;
                }
                level = firstNumber(LEVEL, plain(line));
            }
            if (level == null && pet != null) {
                Double exp = petExp(pet);
                if (exp != null) {
                    level = ValueTables.petLevelFromExp(orEmpty(textOf(pet.get("type"))),
                            petTier == null ? "COMMON" : petTier, exp);
                }
            }
            put(row, "pet_level", level);
        }

        JsonElement exp = pet != null && !isNull(pet.get("exp")) ? pet.get("exp") : get(ea, "exp");
        if (exp != null && exp.isJsonPrimitive()) {
            put(row, "pet_exp", ValueJson.plainText(exp));
        }
        put(row, "gemstone_slots", fieldText(get(ea, "gemstone_slots")));
        String stamp = fieldText(get(ea, "timestamp"));
        if (stamp != null && STAMP.matcher(stamp).matches()) {
            put(row, "item_created_at", ValueJson.parseIntText(stamp));
        }
        put(row, "winning_bid", fieldText(get(ea, "winning_bid")));
        put(row, "additional_coins", fieldText(get(ea, "additional_coins")));
        return row;
    }

    static Double petExp(JsonObject pet) {
        JsonElement exp = pet.get("exp");
        if (ValueJson.isNumber(exp)) {
            double d = exp.getAsDouble();
            return Double.isFinite(d) && d >= 0 ? d : null;
        }
        Long n = strictInt(exp);
        return n != null && n >= 0 ? (double) n : null;
    }

    static JsonObject petInfo(JsonElement value) {
        if (!present(value)) {
            return null;
        }
        if (value.isJsonObject()) {
            return value.getAsJsonObject();
        }
        if (ValueJson.isString(value)) {
            try {
                JsonElement parsed = JsonParser.parseString(value.getAsString());
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private static JsonObject extras(String id, String name, List<String> lore, JsonObject ea, Long color) {
        JsonObject extras = new JsonObject();
        String enrichment = enrichment(ea);
        if (enrichment != null && !enrichment.isEmpty()) {
            extras.addProperty("enrichment", enrichment);
        }
        if (id != null && ValueTables.FRAGMENT_BOW_IDS.contains(id)) {
            boolean symbol = hasFragmentSymbol(name);
            for (String line : lore) {
                symbol = symbol || hasFragmentSymbol(plain(line));
            }
            if (symbol) {
                extras.addProperty("fragment_bow", true);
                for (String line : lore) {
                    String text = plain(line);
                    if (hasFragmentSymbol(text)) {
                        Long count = lastNumber(text);
                        if (count != null) {
                            extras.addProperty("fragments", count);
                        }
                        break;
                    }
                }
            }
        }
        number(extras, "wood_singularity", get(ea, "wood_singularity_count"));
        if (present(get(ea, "is_shiny"))) {
            extras.addProperty("is_shiny", true);
        }
        if (present(get(ea, "ethermerge"))) {
            extras.addProperty("ethertrans", true);
        }
        number(extras, "tuned_transmission", get(ea, "tuned_transmission"));
        if (present(get(ea, "artOfPeaceApplied"))) {
            extras.addProperty("art_of_peace", true);
        }
        number(extras, "art_of_war", get(ea, "art_of_war_count"));
        number(extras, "farming_for_dummies", get(ea, "farming_for_dummies_count"));
        text(extras, "power_scroll", get(ea, "power_ability_scroll"));
        text(extras, "drill_engine", get(ea, "drill_part_engine"));
        text(extras, "drill_fuel_tank", get(ea, "drill_part_fuel_tank"));
        text(extras, "drill_upgrade_module", get(ea, "drill_part_upgrade_module"));
        JsonElement polarvoid = get(ea, "polarvoid");
        if (present(polarvoid)) {
            Long count = ValueJson.isBool(polarvoid) ? null : strictInt(polarvoid);
            extras.addProperty("polarvoid", count != null && count > 0 ? count : 1L);
        }
        if (present(get(ea, "divan_powder_coating"))) {
            extras.addProperty("divan_powder_coating", true);
        }
        text(extras, "skin", get(ea, "skin"));
        for (String key : new String[]{"party_hat_color", "party_hat_emoji", "model", "edition"}) {
            JsonElement value = get(ea, key);
            if (value != null && (ValueJson.isString(value) || ValueJson.isBool(value) || ValueJson.isIntegral(value))) {
                String text = ValueJson.plainText(value).trim();
                if (!text.isEmpty()) {
                    extras.addProperty(key, text);
                }
            }
        }
        for (String key : new String[]{"thunder_charge", "item_tier"}) {
            JsonElement value = get(ea, key);
            if (value != null && !ValueJson.isBool(value)) {
                number(extras, key, value);
            }
        }
        if (present(get(ea, "dungeon_item"))) {
            extras.addProperty("dungeon_item", true);
        }
        if (color != null) {
            extras.addProperty("color", color);
        }
        if ("POTION".equals(id) && present(get(ea, "potion"))) {
            extras.addProperty("potion", ValueJson.plainText(get(ea, "potion")).toLowerCase(Locale.ROOT));
            number(extras, "potion_level", get(ea, "potion_level"));
            for (String[] pair : new String[][]{{"enhanced", "potion_enhanced"}, {"extended", "potion_extended"}}) {
                Long n = strictInt(get(ea, pair[0]));
                if (n != null && n != 0) {
                    extras.addProperty(pair[1], n);
                }
            }
            String type = present(get(ea, "potion_type")) ? ValueJson.plainText(get(ea, "potion_type")) : "";
            if (present(get(ea, "splash")) || type.toUpperCase(Locale.ROOT).equals("SPLASH_POTION")) {
                extras.addProperty("potion_splash", true);
            }
        }
        for (String[] pair : new String[][]{
                {"farmed_cultivating", "farmed_cultivating"}, {"champion_combat_xp", "champion_combat_xp"},
                {"expertise_kills", "expertise_kills"}, {"compact_blocks", "compact_blocks"},
                {"hecatomb_s_runs", "hecatomb_runs"}, {"mana_disintegrator_count", "mana_disintegrator"},
                {"bookworm_books", "bookworm_books"}, {"eman_kills", "eman_kills"}, {"spider_kills", "spider_kills"},
                {"zombie_kills", "zombie_kills"}, {"raider_kills", "raider_kills"}, {"runic_kills", "runic_kills"},
                {"blood_god_kills", "blood_god_kills"}, {"winning_bid", "winning_bid"},
                {"additional_coins", "additional_coins"}, {"collected_coins", "collected_coins"},
                {"handles_found", "handles_found"}, {"chimera_found", "chimera_found"},
                {"seconds_held", "seconds_held"}, {"bottle_of_jyrre_seconds", "bottle_of_jyrre_seconds"},
                {"toxophilite_combat_xp", "toxophilite_combat_xp"}, {"logs_cut", "logs_cut"},
                {"wet_book_count", "wet_book_count"}, {"jalapeno_count", "jalapeno_count"},
                {"pelts_earned", "pelts_earned"}}) {
            number(extras, pair[1], get(ea, pair[0]));
        }
        JsonElement souls = get(ea, "necromancer_souls");
        if (souls != null && souls.isJsonArray() && !souls.getAsJsonArray().isEmpty()) {
            extras.addProperty("necromancer_souls", (long) souls.getAsJsonArray().size());
            if (hasMasterSoul(souls.getAsJsonArray())) {
                extras.addProperty("necromancer_master_souls", true);
            }
        }
        for (String[] pair : new String[][]{{"hook", "rod_hook"}, {"line", "rod_line"}, {"sinker", "rod_sinker"}}) {
            JsonElement part = get(ea, pair[0]);
            if (part != null && part.isJsonObject()) {
                String value = stripped(part.getAsJsonObject().get("part"));
                if (value != null) {
                    extras.addProperty(pair[1], part.getAsJsonObject().get("part").getAsString());
                } else if (!isNull(part.getAsJsonObject().get("part"))) {
                    extras.add(pair[1], part.getAsJsonObject().get("part"));
                }
            }
        }
        JsonElement tiers = get(ea, "booster_tiers");
        JsonElement boosters = get(ea, "boosters");
        if (tiers != null && tiers.isJsonObject()) {
            extras.add("booster_tiers", tiers);
        } else if (boosters != null && boosters.isJsonArray()) {
            JsonObject clean = new JsonObject();
            for (JsonElement item : boosters.getAsJsonArray()) {
                String booster = stripped(item);
                if (booster != null) {
                    clean.addProperty(booster, 1L);
                }
            }
            if (!clean.isEmpty()) {
                extras.add("booster_tiers", clean);
            }
        }
        if (boosters != null) {
            extras.add("boosters", boosters);
        }

        for (String key : new String[]{"handles_found", "chimera_found", "logs_cut", "wet_book_count",
                "jalapeno_count", "pelts_earned", "seconds_held", "bottle_of_jyrre_seconds", "spider_kills"}) {
            if (get(ea, key) != null) {
                extras.add(key, get(ea, key));
            }
        }
        if (ValueJson.isNumber(polarvoid)) {
            extras.add("polarvoid", polarvoid);
        }
        JsonElement splash = get(ea, "splash");
        if (splash != null && splash.isJsonPrimitive()) {
            String text = splash.getAsJsonPrimitive().isBoolean() ? String.valueOf(splash.getAsBoolean())
                    : splash.getAsString();
            if (text.equals("1") || text.equals("true")) {
                extras.addProperty("potion_splash", true);
            }
        }
        if ("CROWN_OF_AVARICE".equals(id) && !extras.has("collected_coins")) {
            extras.addProperty("collected_coins", 0L);
        }
        if ("NECRONS_LADDER".equals(id) && !extras.has("handles_found")) {
            extras.addProperty("handles_found", 0L);
        }
        if ("DIANAS_BOOKSHELF".equals(id) && !extras.has("chimera_found")) {
            extras.addProperty("chimera_found", 0L);
        }
        return extras;
    }

    private static boolean hasMasterSoul(JsonArray souls) {
        for (JsonElement entry : souls) {
            if (!entry.isJsonObject()) {
                continue;
            }
            for (Map.Entry<String, JsonElement> field : entry.getAsJsonObject().entrySet()) {
                String value = ValueJson.isString(field.getValue()) ? field.getValue().getAsString() : "";
                if (value.contains("MASTER_") || value.contains("SUPER_TANK") || value.startsWith("master_")
                        || field.getKey().startsWith("master_")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String enrichment(JsonObject ea) {
        if (ValueJson.isString(ea.get("talisman_enrichment"))) {
            return ea.get("talisman_enrichment").getAsString();
        }
        for (Map.Entry<String, JsonElement> e : ea.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).contains("enrichment") && ValueJson.isString(e.getValue())) {
                return e.getValue().getAsString();
            }
        }
        return null;
    }

    static JsonObject normalizeGems(JsonElement value) {
        if (value == null || !value.isJsonObject() || value.getAsJsonObject().isEmpty()) {
            return null;
        }
        JsonObject gems = value.getAsJsonObject();
        Map<String, String> types = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : gems.entrySet()) {
            if (e.getKey().endsWith("_gem") && ValueJson.isString(e.getValue())) {
                types.put(e.getKey().substring(0, e.getKey().length() - 4), e.getValue().getAsString());
            }
        }
        JsonObject slots = new JsonObject();
        for (Map.Entry<String, JsonElement> e : gems.entrySet()) {
            String key = e.getKey();
            if (key.equals("unlocked_slots") || key.endsWith("_gem")) {
                continue;
            }
            JsonElement quality;
            if (e.getValue().isJsonObject()) {
                quality = e.getValue().getAsJsonObject().get("quality");
            } else if (ValueJson.isString(e.getValue())) {
                quality = e.getValue();
            } else {
                continue;
            }
            String gem = types.get(key);
            if (gem == null || gem.isEmpty()) {
                gem = key.split("_", -1)[0];
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("gem", gem);
            entry.add("quality", quality == null ? com.google.gson.JsonNull.INSTANCE : quality);
            slots.add(key, entry);
        }
        JsonElement unlocked = gems.get("unlocked_slots");
        boolean hasUnlocked = unlocked != null && unlocked.isJsonArray() && !unlocked.getAsJsonArray().isEmpty();
        if (slots.isEmpty() && !hasUnlocked) {
            return null;
        }
        JsonObject out = new JsonObject();
        out.add("slots", slots);
        if (hasUnlocked) {
            out.add("unlocked_slots", unlocked);
        }
        return out;
    }

    private static boolean hasFragmentSymbol(String text) {
        for (String symbol : FRAGMENT_SYMBOLS) {
            if (text.contains(symbol)) {
                return true;
            }
        }
        return false;
    }

    private static Long lastNumber(String text) {
        Matcher m = Pattern.compile("[0-9]+").matcher(text);
        Long last = null;
        while (m.find()) {
            last = ValueJson.parseIntText(m.group());
        }
        return last;
    }

    private static Long firstNumber(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? ValueJson.parseIntText(m.group(1)) : null;
    }

    private static void number(JsonObject extras, String key, JsonElement value) {
        Long n = strictInt(value);
        if (n != null) {
            extras.addProperty(key, n);
        }
    }

    private static void text(JsonObject extras, String key, JsonElement value) {
        String text = stripped(value);
        if (text != null) {
            extras.addProperty(key, text);
        }
    }

    private static String textOf(JsonElement e) {
        return ValueJson.isString(e) ? e.getAsString() : ValueJson.isNumber(e) ? ValueJson.plainText(e) : null;
    }

    private static String fieldText(JsonElement e) {
        return e != null && e.isJsonPrimitive() ? (ValueJson.isBool(e) ? String.valueOf(e.getAsBoolean())
                : ValueJson.isString(e) ? e.getAsString() : ValueJson.plainText(e)) : null;
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }

    private static void put(JsonObject row, String key, String value) {
        if (value != null) {
            row.add(key, new JsonPrimitive(value));
        }
    }

    private static void put(JsonObject row, String key, Long value) {
        if (value != null) {
            row.add(key, new JsonPrimitive(value));
        }
    }
}
