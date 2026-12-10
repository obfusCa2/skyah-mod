package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class BazaarHistoryModel {
    enum Range {
        DAY("24h", 86_400L),
        WEEK("7d", 7L * 86_400L),
        MONTH("30d", 30L * 86_400L),
        ALL("All", 0L);

        final String label;
        final long seconds;

        Range(String label, long seconds) {
            this.label = label;
            this.seconds = seconds;
        }
    }

    enum Metric {
        BUY_PRICE("Buy price", true, false),
        SELL_PRICE("Sell price", false, false),
        BUY_VOL("Buy vol", true, true),
        SELL_VOL("Sell vol", false, true);

        final String label;
        final boolean buy;
        final boolean volume;

        Metric(String label, boolean buy, boolean volume) {
            this.label = label;
            this.buy = buy;
            this.volume = volume;
        }

        Metric counterpart() {
            return switch (this) {
                case BUY_PRICE -> SELL_PRICE;
                case SELL_PRICE -> BUY_PRICE;
                case BUY_VOL -> SELL_VOL;
                case SELL_VOL -> BUY_VOL;
            };
        }
    }

    record Series(long t0, long step, double[] buy, double[] sell, double[] volBuy, double[] volSell) {
        int size() {
            return buy.length;
        }

        long timeAt(int i) {
            return t0 + i * step;
        }
    }

    record BookLevel(double price, long amount, int orders) {
    }

    record Book(List<BookLevel> offers, List<BookLevel> orders,
                int offerCount, long offerItems, int orderCount, long orderItems) {
        boolean isEmpty() {
            return (offers == null || offers.isEmpty()) && (orders == null || orders.isEmpty());
        }
    }

    record Product(String id, String name, long liveMs, Double buy, Double sell,
                   long buyWeek, long sellWeek, Double npc, Book book,
                   Series min10, Series hourly, Series daily, long fromSec, long toSec) {
        Series seriesFor(Range range) {
            return switch (range) {
                case DAY -> min10 != null && min10.size() > 0 ? min10 : hourly;
                case WEEK, MONTH -> hourly != null && hourly.size() > 0 ? hourly : daily;
                case ALL -> daily != null && daily.size() > 0 ? daily : hourly;
            };
        }
    }

    record Sample(long epochSec, double buy, double sell, double volBuy, double volSell) {
        double value(Metric m) {
            return switch (m) {
                case BUY_PRICE -> buy;
                case SELL_PRICE -> sell;
                case BUY_VOL -> volBuy;
                case SELL_VOL -> volSell;
            };
        }
    }

    record Point(double x, double y) {
    }

    record YLabel(double y, String text) {
    }

    record Plot(List<Sample> samples, List<Point> primary, List<Point> secondary,
                List<YLabel> yLabels, List<String> xLabels, long fromSec, long toSec,
                double maxGap, double clippedPeak) {
        Plot(List<Sample> samples, List<Point> primary, List<Point> secondary,
             List<YLabel> yLabels, List<String> xLabels, long fromSec, long toSec, double maxGap) {
            this(samples, primary, secondary, yLabels, xLabels, fromSec, toSec, maxGap, 0.0);
        }
        Sample nearest(double fraction) {
            if (samples.isEmpty()) {
                return null;
            }
            long target = fromSec + Math.round(Math.max(0.0, Math.min(1.0, fraction)) * (toSec - fromSec));
            int lo = 0;
            int hi = samples.size() - 1;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (samples.get(mid).epochSec() < target) {
                    lo = mid + 1;
                } else {
                    hi = mid;
                }
            }
            if (lo > 0 && target - samples.get(lo - 1).epochSec() < samples.get(lo).epochSec() - target) {
                lo--;
            }
            return samples.get(lo);
        }
    }

    private BazaarHistoryModel() {
    }

    static Product parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return null;
        }
        JsonObject o = root.getAsJsonObject();
        String id = str(o, "id");
        if (id == null) {
            return null;
        }
        String name = str(o, "name");
        if (name == null) {
            name = id;
        }
        long liveMs = lng(o, "t", 0L);
        Double buy = dblObj(o, "buy");
        Double sell = dblObj(o, "sell");
        long buyWeek = lng(o, "buyWeek", 0L);
        long sellWeek = lng(o, "sellWeek", 0L);
        Double npc = dblObj(o, "npc");
        Book book = parseBook(o.get("book"));

        Series min10 = null;
        Series hourly = null;
        Series daily = null;
        long fromSec = 0L;
        long toSec = 0L;
        if (o.has("hist") && o.get("hist").isJsonObject()) {
            JsonObject hist = o.getAsJsonObject("hist");
            fromSec = lng(hist, "from", 0L);
            toSec = lng(hist, "to", 0L);
            min10 = parseSeries(hist.get("m"));
            hourly = parseSeries(hist.get("h"));
            daily = parseSeries(hist.get("d"));
        }
        return new Product(id, name, liveMs, buy, sell, buyWeek, sellWeek, npc, book,
                min10, hourly, daily, fromSec, toSec);
    }

    private static Book parseBook(JsonElement el) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject b = el.getAsJsonObject();
        List<BookLevel> offers = parseBookLevels(b.get("offers"));
        List<BookLevel> orders = parseBookLevels(b.get("orders"));
        if (offers.isEmpty() && orders.isEmpty()) {
            return null;
        }
        return new Book(offers, orders,
                (int) lng(b, "offerCount", 0L), lng(b, "offerItems", 0L),
                (int) lng(b, "orderCount", 0L), lng(b, "orderItems", 0L));
    }

    private static List<BookLevel> parseBookLevels(JsonElement el) {
        List<BookLevel> out = new ArrayList<>();
        if (el == null || !el.isJsonArray()) {
            return out;
        }
        for (JsonElement rowEl : el.getAsJsonArray()) {
            if (!rowEl.isJsonArray()) {
                continue;
            }
            JsonArray row = rowEl.getAsJsonArray();
            if (row.size() < 2) {
                continue;
            }
            try {
                double price = row.get(0).getAsDouble();
                long amount = Math.round(row.get(1).getAsDouble());
                int orders = row.size() >= 3 ? (int) Math.round(row.get(2).getAsDouble()) : 1;
                if (Double.isFinite(price) && price > 0.0 && amount > 0L) {
                    out.add(new BookLevel(price, amount, orders));
                }
            } catch (Exception ignored) {
            }
            if (out.size() >= 5) {
                break;
            }
        }
        return out;
    }

    private static Series parseSeries(JsonElement el) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        long t0 = lng(o, "t0", 0L);
        long step = lng(o, "step", 0L);
        if (step <= 0L || !o.has("b") || !o.get("b").isJsonArray()) {
            return null;
        }
        double[] b = parseArray(o.getAsJsonArray("b"));
        int n = b.length;
        double[] s = parseArraySized(o.get("s"), n);
        double[] vb = parseArraySized(o.get("vb"), n);
        double[] vs = parseArraySized(o.get("vs"), n);
        return new Series(t0, step, b, s, vb, vs);
    }

    private static double[] parseArray(JsonArray arr) {
        double[] out = new double[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            JsonElement e = arr.get(i);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                double v = e.getAsDouble();
                out[i] = Double.isFinite(v) && v >= 0.0 ? v : Double.NaN;
            } else {
                out[i] = Double.NaN;
            }
        }
        return out;
    }

    private static double[] parseArraySized(JsonElement el, int n) {
        double[] out = new double[n];
        java.util.Arrays.fill(out, Double.NaN);
        if (el == null || !el.isJsonArray()) {
            return out;
        }
        JsonArray arr = el.getAsJsonArray();
        int lim = Math.min(n, arr.size());
        for (int i = 0; i < lim; i++) {
            JsonElement e = arr.get(i);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                double v = e.getAsDouble();
                out[i] = Double.isFinite(v) && v >= 0.0 ? v : Double.NaN;
            }
        }
        return out;
    }

    static Plot buildPlot(Product product, Range range, Metric metric, int zoom, boolean compare,
                          int xTicks, ZoneId zone) {
        if (product == null) {
            return null;
        }
        Series series = product.seriesFor(range);
        if (series == null || series.size() == 0) {
            return null;
        }
        long end = product.toSec() > 0L ? product.toSec() : series.timeAt(series.size() - 1);
        long span;
        if (range == Range.ALL) {
            span = Math.max(series.step(), end - series.timeAt(0));
        } else {
            span = range.seconds;
        }
        int z = Math.max(1, Math.min(8, zoom));
        long visibleSpan = Math.max(series.step(), span / z);
        long from = end - visibleSpan;

        List<Sample> samples = new ArrayList<>();
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < series.size(); i++) {
            long t = series.timeAt(i);
            if (t < from || t > end) {
                continue;
            }
            Sample s = new Sample(t, series.buy()[i], series.sell()[i], series.volBuy()[i], series.volSell()[i]);
            double v1 = s.value(metric);
            double v2 = compare ? s.value(metric.counterpart()) : Double.NaN;
            boolean ok1 = Double.isFinite(v1);
            boolean ok2 = Double.isFinite(v2);
            if (!ok1 && !ok2) {
                continue;
            }
            samples.add(s);
            if (ok1) {
                min = Math.min(min, v1);
                max = Math.max(max, v1);
            }
            if (ok2) {
                min = Math.min(min, v2);
                max = Math.max(max, v2);
            }
        }
        if (samples.isEmpty() || !Double.isFinite(min) || !Double.isFinite(max)) {
            return null;
        }
        long actualFrom = range == Range.ALL && z == 1 ? samples.get(0).epochSec() : from;
        long actualTo = Math.max(actualFrom + 1L, end);

        double[] v1Arr = new double[samples.size()];
        double[] v2Arr = compare ? new double[samples.size()] : new double[0];
        for (int i = 0; i < samples.size(); i++) {
            v1Arr[i] = samples.get(i).value(metric);
            if (compare) {
                v2Arr[i] = samples.get(i).value(metric.counterpart());
            }
        }
        List<double[]> seriesList = new ArrayList<>(2);
        seriesList.add(v1Arr);
        if (compare) {
            seriesList.add(v2Arr);
        }
        double loRaw;
        double hiRaw;
        double clippedPeak = 0.0;
        if (metric.volume) {
            double[] vr = ChartMath.volumeRange(seriesList);
            loRaw = vr[0];
            hiRaw = vr[1];
            clippedPeak = vr[2];
        } else {
            double[] robust = ChartMath.robustRange(seriesList, 3.0, 6);
            loRaw = robust != null ? robust[0] : min;
            hiRaw = robust != null ? robust[1] : max;
        }
        ChartMath.NiceScale scale = ChartMath.niceScale(loRaw, hiRaw, 4);
        double low = metric.volume ? 0.0 : scale.lo();
        double high = scale.hi();
        if (clippedPeak > 0.0 && clippedPeak <= high) {
            clippedPeak = 0.0;
        }

        List<Point> p1 = new ArrayList<>();
        List<Point> p2 = new ArrayList<>();
        for (Sample s : samples) {
            double x = (double) (s.epochSec() - actualFrom) / (actualTo - actualFrom);
            double v1 = s.value(metric);
            if (Double.isFinite(v1)) {
                double y = Math.max(0.0, Math.min(1.0, (high - v1) / (high - low)));
                p1.add(new Point(x, y));
            }
            if (compare) {
                double v2 = s.value(metric.counterpart());
                if (Double.isFinite(v2)) {
                    double y = Math.max(0.0, Math.min(1.0, (high - v2) / (high - low)));
                    p2.add(new Point(x, y));
                }
            }
        }

        List<YLabel> yLabels = ChartMath.yLabels(scale);

        int ticks = Math.max(2, Math.min(7, xTicks));
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(
                actualTo - actualFrom <= 2L * 86_400L ? "HH:mm" : "MM/dd").withZone(zone);
        List<String> xLabels = new ArrayList<>(ticks);
        for (int i = 0; i < ticks; i++) {
            long ts = actualFrom + (actualTo - actualFrom) * i / (ticks - 1);
            xLabels.add(fmt.format(Instant.ofEpochSecond(ts)));
        }
        double maxGap = Math.min(1.0, (series.step() * 3.5) / (actualTo - actualFrom));
        return new Plot(samples, p1, p2, yLabels, xLabels, actualFrom, actualTo, maxGap, clippedPeak);
    }

    static String shortNum(double v) {
        if (!Double.isFinite(v)) {
            return "-";
        }
        if (v >= 1_000_000_000.0) {
            return trim2(v / 1_000_000_000.0) + "B";
        }
        if (v >= 1_000_000.0) {
            return trim2(v / 1_000_000.0) + "M";
        }
        if (v >= 1_000.0) {
            return trim2(v / 1_000.0) + "k";
        }
        return trim2(v);
    }

    private static String trim2(double v) {
        String s = String.format(Locale.ROOT, v >= 100.0 ? "%.0f" : v >= 10.0 ? "%.1f" : "%.2f", v);
        if (s.contains(".")) {
            s = s.replaceFirst("0+$", "").replaceFirst("\\.$", "");
        }
        return s;
    }

    private static String str(JsonObject o, String k) {
        if (!o.has(k) || o.get(k).isJsonNull()) {
            return null;
        }
        try {
            String s = o.get(k).getAsString().trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static long lng(JsonObject o, String k, long def) {
        if (!o.has(k) || o.get(k).isJsonNull()) {
            return def;
        }
        try {
            return Math.round(o.get(k).getAsDouble());
        } catch (Exception e) {
            return def;
        }
    }

    private static Double dblObj(JsonObject o, String k) {
        if (!o.has(k) || o.get(k).isJsonNull()) {
            return null;
        }
        try {
            double v = o.get(k).getAsDouble();
            return Double.isFinite(v) ? v : null;
        } catch (Exception e) {
            return null;
        }
    }
}
