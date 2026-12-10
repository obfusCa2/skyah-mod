package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

final class ValueCases {
    private ValueCases() {
    }

    static ValueRow.Input input(JsonObject c) {
        JsonObject ea = c.getAsJsonObject("ea");
        Long count = ValueJson.asInt(c.get("count"));
        List<String> lore = new ArrayList<>();
        if (c.has("lore") && c.get("lore").isJsonArray()) {
            for (JsonElement line : c.getAsJsonArray("lore")) {
                lore.add(ValueJson.isString(line) ? line.getAsString() : "");
            }
        }
        return new ValueRow.Input(ea, count == null ? 1 : count.intValue(), ValueJson.asInt(c.get("color")),
                ValueJson.asText(c.get("tier")), ValueJson.asText(c.get("name")), lore);
    }

    static List<String> differences(LocalValueCalc.Result got, JsonObject want) {
        return differences(got, want, true);
    }

    static List<String> differences(LocalValueCalc.Result got, JsonObject want, boolean sameTable) {
        List<String> out = new ArrayList<>();
        if (!got.item().equals(text(want.get("item")))) {
            out.add("item " + got.item() + " != " + text(want.get("item")));
        }
        if (got.pet() != (want.has("pet") && ValueJson.truthy(want.get("pet")))) {
            out.add("pet " + got.pet());
        }
        if (got.count() != number(want.get("count"))) {
            out.add("count " + got.count() + " != " + want.get("count"));
        }
        if (got.upgradesCost() != number(want.get("upgrades_cost"))) {
            out.add("upgrades_cost " + got.upgradesCost() + " != " + want.get("upgrades_cost"));
        }
        JsonArray parts = want.getAsJsonArray("parts");
        if (parts.size() != got.parts().size()) {
            out.add("parts " + describe(got.parts()) + " != " + parts);
        } else {
            for (int i = 0; i < parts.size(); i++) {
                JsonObject w = parts.get(i).getAsJsonObject();
                LocalValueCalc.Part g = got.parts().get(i);
                String id = g.kind() + "|" + g.key() + "|" + g.level();
                String wantId = text(w.get("kind")) + "|" + text(w.get("key")) + "|"
                        + (ValueJson.isNull(w.get("level")) ? "" : text(w.get("level")));
                if (!id.equals(wantId)) {
                    out.add("part " + i + " " + id + " != " + wantId);
                    continue;
                }
                if (g.cost() != number(w.get("cost"))) {
                    out.add(id + " cost " + g.cost() + " != " + w.get("cost"));
                }
                if (Math.abs(Math.round(g.share() * 100.0) / 100.0 - w.get("share").getAsDouble()) > 1e-9) {
                    out.add(id + " share " + g.share() + " != " + w.get("share"));
                }
                if (!g.measured().equals(text(w.get("measured")))) {
                    out.add(id + " measured " + g.measured() + " != " + w.get("measured"));
                }
                if (sameTable && !near(g.value(), number(w.get("value")), got.factor(), 1)) {
                    out.add(id + " value " + g.value() + " != " + w.get("value"));
                }
            }
        }
        JsonArray counters = want.getAsJsonArray("counters");
        if (counters.size() != got.counters().size()) {
            out.add("counters " + got.counters() + " != " + counters);
        } else {
            for (int i = 0; i < counters.size(); i++) {
                JsonObject w = counters.get(i).getAsJsonObject();
                LocalValueCalc.Counter g = got.counters().get(i);
                Long wantValue = ValueJson.isNull(w.get("value")) ? null : number(w.get("value"));
                if (!g.key().equals(text(w.get("key"))) || !g.level().equals(text(w.get("level")))
                        || !java.util.Objects.equals(g.value(), wantValue)) {
                    out.add("counter " + g + " != " + w);
                }
            }
        }
        List<String> unpriced = new ArrayList<>();
        for (JsonElement e : want.getAsJsonArray("unpriced")) {
            unpriced.add(e.getAsString());
        }
        if (!unpriced.equals(got.unpriced())) {
            out.add("unpriced " + got.unpriced() + " != " + unpriced);
        }
        for (String field : new String[]{"base", "estimate"}) {
            Long g = field.equals("base") ? got.base() : got.estimate();
            JsonElement w = want.get(field);
            if (g == null || ValueJson.isNull(w)) {
                if (g != null || !ValueJson.isNull(w)) {
                    out.add(field + " " + g + " != " + w);
                }
            } else if (sameTable && !near(g, number(w), got.factor(), got.count())) {
                out.add(field + " " + g + " != " + w);
            }
        }
        if (sameTable && Math.abs(got.factor() - want.get("recent_sales_factor").getAsDouble()) > 0.0056) {
            out.add("factor " + got.factor() + " != " + want.get("recent_sales_factor"));
        }
        return out;
    }

    private static boolean near(long got, long want, double factor, long units) {
        double slack = Math.abs(want) * 0.0011 / Math.max(0.5, factor) + units;
        return Math.abs(got - want) <= slack;
    }

    static boolean sameTable(JsonObject c) {
        return !c.has("same_table") || c.get("same_table").getAsBoolean();
    }

    static boolean tierBoosted(JsonObject c) {
        JsonObject info = ValueRow.petInfo(c.getAsJsonObject("ea").get("petInfo"));
        String held = info == null ? null : ValueJson.asText(info.get("heldItem"));
        return held != null && held.endsWith("TIER_BOOST");
    }

    static String loweredKey(JsonObject c) {
        JsonObject info = ValueRow.petInfo(c.getAsJsonObject("ea").get("petInfo"));
        return info.get("type").getAsString() + "|" + ValueTables.dropOneRarity(info.get("tier").getAsString());
    }

    static boolean exact(LocalValueCalc.Result got, JsonObject want) {
        return java.util.Objects.equals(got.base(), ValueJson.isNull(want.get("base")) ? null : number(want.get("base")))
                && java.util.Objects.equals(got.estimate(),
                ValueJson.isNull(want.get("estimate")) ? null : number(want.get("estimate")));
    }

    private static String describe(List<LocalValueCalc.Part> parts) {
        StringBuilder out = new StringBuilder("[");
        for (LocalValueCalc.Part p : parts) {
            out.append(p.kind()).append('|').append(p.key()).append('|').append(p.level()).append('=').append(p.cost())
                    .append(' ');
        }
        return out.append(']').toString();
    }

    private static String text(JsonElement e) {
        return ValueJson.isNull(e) ? "" : e.getAsString();
    }

    private static long number(JsonElement e) {
        Long n = ValueJson.asInt(e);
        return n == null ? 0 : n;
    }
}
