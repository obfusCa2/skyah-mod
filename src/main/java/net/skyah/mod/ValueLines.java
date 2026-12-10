package net.skyah.mod;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class ValueLines {
    static final int UNPRICED_SHOWN = 3;

    private ValueLines() {
    }

    enum Kind {
        VALUE,

        SPLIT,

        UNPRICED
    }

    record Line(Kind kind, String label, String text) {
    }

    static List<Line> of(LocalValueCalc.Result result) {
        List<Line> out = new ArrayList<>();
        if (result == null || result.estimate() == null || result.base() == null || result.estimate() <= 0) {
            return out;
        }
        String value = coins(result.estimate());
        out.add(new Line(Kind.VALUE, "SkyAH value", result.count() > 1 ? value + " for " + result.count() : value));
        long added = result.estimate() - result.base();
        if (added != 0) {
            out.add(new Line(Kind.SPLIT, "Base", coins(result.base()) + ", upgrades "
                    + (added < 0 ? "-" : "+") + coins(Math.abs(added))));
        }
        Set<String> names = new LinkedHashSet<>();
        for (String entry : result.unpriced()) {
            names.add(unpricedName(entry));
        }
        if (!names.isEmpty()) {
            List<String> shown = new ArrayList<>(names);
            String text = String.join(", ", shown.subList(0, Math.min(UNPRICED_SHOWN, shown.size())));
            if (shown.size() > UNPRICED_SHOWN) {
                text += " and " + (shown.size() - UNPRICED_SHOWN) + " more";
            }
            out.add(new Line(Kind.UNPRICED, "Not counted", text));
        }
        return out;
    }

    static String unpricedName(String entry) {
        String head = entry.contains(" ") ? entry.substring(0, entry.indexOf(' ')) : entry;
        return switch (head) {
            case "rare_color" -> "rare colour";
            case "pet_held" -> "pet item";
            case "pet_skin", "skin" -> "skin";
            case "drill_engine", "drill_fuel_tank", "drill_upgrade_module" -> "drill part";
            case "rod_hook", "rod_line", "rod_sinker" -> "rod part";
            case "power_scroll" -> "power scroll";
            case "winning_bid" -> "price paid";
            case "collected_coins" -> "collected coins";
            case "is_shiny" -> "shiny";
            default -> head.replace('_', ' ').toLowerCase(Locale.ROOT);
        };
    }

    static String coins(long coins) {
        if (coins < 0) {
            return "-" + coins(-coins);
        }
        if (coins >= 999_500_000L) {
            return digits3(coins / 1e9) + "B";
        }
        if (coins >= 999_500L) {
            return digits3(coins / 1e6) + "M";
        }
        if (coins >= 1_000L) {
            return digits3(coins / 1e3) + "k";
        }
        return Long.toString(coins);
    }

    private static String digits3(double v) {
        String s = v >= 99.95 ? String.format(Locale.ROOT, "%.0f", v)
                : v >= 9.995 ? String.format(Locale.ROOT, "%.1f", v)
                : String.format(Locale.ROOT, "%.2f", v);
        if (s.indexOf('.') >= 0) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith(".")) {
                s = s.substring(0, s.length() - 1);
            }
        }
        return s;
    }
}
