package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

final class AhHistoryModel {
    enum Range {
        DAY("24h", 86_400L, "hour"),
        WEEK("7d", 7L * 86_400L, "hour"),
        MONTH("30d", 30L * 86_400L, "day"),
        ALL("All", 0L, "day");

        final String label;
        final long spanSec;
        final String res;

        Range(String label, long spanSec, String res) {
            this.label = label;
            this.spanSec = spanSec;
            this.res = res;
        }
    }

    enum Metric {
        MEDIAN("Median"),
        CLEAN("Clean"),
        MEAN("Mean"),
        SALES("Sales");

        final String label;

        Metric(String label) {
            this.label = label;
        }

        boolean isPrice() {
            return this != SALES;
        }
    }

    record Row(long epochSec, int sales, long p10, long p50, long p90, long mean, long cleanP50, long sellTimeS) {
        double value(Metric m) {
            return switch (m) {
                case MEDIAN -> p50;
                case CLEAN -> cleanP50 > 0L ? cleanP50 : Double.NaN;
                case MEAN -> mean;
                case SALES -> sales;
            };
        }

        double floorValue() {
            return p10 > 0L ? p10 : Double.NaN;
        }
    }

    record History(String item, String res, List<Row> rows) {
    }

    record Plot(long fromSec, long toSec, double minVal, double maxVal, double maxGap,
                List<BazaarHistoryModel.Point> primary, List<BazaarHistoryModel.Point> floor,
                List<Row> rows, List<BazaarHistoryModel.YLabel> yLabels, List<String> xLabels) {
        Row nearest(double xFrac) {
            if (rows.isEmpty()) {
                return null;
            }
            long target = fromSec + Math.round(Math.max(0.0, Math.min(1.0, xFrac)) * Math.max(1L, toSec - fromSec));
            Row best = rows.get(0);
            long bestDist = Math.abs(best.epochSec() - target);
            for (int i = 1; i < rows.size(); i++) {
                Row r = rows.get(i);
                long d = Math.abs(r.epochSec() - target);
                if (d < bestDist) {
                    bestDist = d;
                    best = r;
                }
            }
            return best;
        }
    }

    record Sparkline(List<BazaarHistoryModel.Point> points, double minVal, double maxVal,
                     double medianVal, double firstVal, double lastVal, double pctChange,
                     double salesPerDay, boolean cleanSeries, Double buyY, double medianY,
                     double maxGap) {
    }

    static Sparkline buildSparkline(History history, long spanSec) {
        return buildSparkline(history, spanSec, 0L, 0L);
    }

    static Sparkline buildSparkline(History history, long spanSec, long buyPrice, long targetSellPrice) {
        if (history == null || history.rows().isEmpty()) {
            return null;
        }
        List<Row> all = history.rows();
        long end = all.get(all.size() - 1).epochSec();
        long start = spanSec > 0L ? end - spanSec : all.get(0).epochSec();
        List<Row> sliced = new ArrayList<>();
        for (Row r : all) {
            if (r.epochSec() >= start && r.epochSec() <= end && r.p50() > 0L) {
                sliced.add(r);
            }
        }
        if (sliced.size() < 2) {
            sliced.clear();
            for (Row r : all) {
                if (r.p50() > 0L) {
                    sliced.add(r);
                }
            }
        }
        if (sliced.size() < 2) {
            return null;
        }

        long totalSales = 0L;
        int cleanCount = 0;
        for (Row r : sliced) {
            totalSales += Math.max(0, r.sales());
            if (r.cleanP50() > 0L) {
                cleanCount++;
            }
        }
        double days = spanSec > 0L
                ? Math.max(1.0, spanSec / 86_400.0)
                : Math.max(1.0, (end - sliced.get(0).epochSec()) / 86_400.0);
        double salesPerDay = totalSales / days;

        boolean useClean = false;
        if (cleanCount >= 24) {
            double[] cleanVals = new double[cleanCount];
            int ci = 0;
            for (Row r : sliced) {
                if (r.cleanP50() > 0L) {
                    cleanVals[ci++] = r.cleanP50();
                }
            }
            Arrays.sort(cleanVals);
            double cleanMed = ChartMath.medianSorted(cleanVals);
            if (cleanMed > 0.0 && (targetSellPrice <= 0L || targetSellPrice <= cleanMed * 1.35)) {
                useClean = true;
            }
        }

        int srcCap = sliced.size();
        long[] srcT = new long[srcCap];
        double[] srcV = new double[srcCap];
        int[] srcW = new int[srcCap];
        int srcN = 0;
        for (Row r : sliced) {
            long v = useClean ? r.cleanP50() : r.p50();
            if (v > 0L) {
                srcT[srcN] = r.epochSec();
                srcV[srcN] = v;
                srcW[srcN] = Math.max(1, Math.min(15, r.sales()));
                srcN++;
            }
        }
        if (srcN < 2) {
            return null;
        }

        long from = srcT[0];
        long to = Math.max(from + 1L, srcT[srcN - 1]);
        boolean bucketHourly = "hour".equals(history.res()) && srcN >= 12 && (to - from) >= 2L * 86_400L;

        double[] bX;
        double[] bV;
        int bN;
        if (bucketHourly) {
            long winStart = from;
            long winSpan = Math.max(1L, to - winStart);
            long bucketSec = Math.max(3_600L, winSpan / 21L);
            TreeMap<Integer, List<Integer>> byBucket = new TreeMap<>();
            for (int i = 0; i < srcN; i++) {
                int idx = (int) Math.max(0L, Math.min(20L, (srcT[i] - winStart) / bucketSec));
                byBucket.computeIfAbsent(idx, k -> new ArrayList<>()).add(i);
            }
            double[] rawX = new double[byBucket.size()];
            double[] rawV = new double[byBucket.size()];
            int[] rawW = new int[byBucket.size()];
            int k = 0;
            double totalWin = Math.max(1.0, (double) winSpan);
            for (var e : byBucket.entrySet()) {
                List<Integer> idxs = e.getValue();
                double[] vv = new double[idxs.size()];
                int[] ww = new int[idxs.size()];
                int wSum = 0;
                for (int j = 0; j < idxs.size(); j++) {
                    int si = idxs.get(j);
                    vv[j] = srcV[si];
                    ww[j] = srcW[si];
                    wSum += srcW[si];
                }
                double center = Math.min(1.0, (e.getKey() * bucketSec + bucketSec * 0.5) / totalWin);
                rawX[k] = center;
                rawV[k] = ChartMath.weightedMedian(vv, ww, idxs.size());
                rawW[k] = Math.max(1, Math.min(15, wSum));
                k++;
            }

            double[] cleanX = new double[k];
            double[] cleanV = new double[k];
            int ck = 0;
            for (int i = 0; i < k; i++) {
                boolean isolatedSpike = false;
                if (i > 0 && i < k - 1) {
                    double prev = rawV[i - 1];
                    double next = rawV[i + 1];
                    double hiNbr = Math.max(prev, next);
                    double loNbr = Math.min(prev, next);
                    if (rawV[i] > hiNbr * 2.2 || rawV[i] < loNbr / 2.2) {
                        isolatedSpike = true;
                    }
                }
                if (!isolatedSpike) {
                    cleanX[ck] = rawX[i];
                    cleanV[ck] = rawV[i];
                    ck++;
                }
            }
            if (ck >= 2) {
                bX = cleanX;
                bV = cleanV;
                bN = ck;
            } else {
                bX = rawX;
                bV = rawV;
                bN = k;
            }
        } else {
            bX = new double[srcN];
            bV = new double[srcN];
            bN = srcN;
            for (int i = 0; i < srcN; i++) {
                bX[i] = (double) (srcT[i] - from) / (to - from);
                bV[i] = srcV[i];
            }
        }

        double[] sortedPts = Arrays.copyOf(bV, bN);
        Arrays.sort(sortedPts);
        double minVal = sortedPts[0];
        double maxVal = sortedPts[bN - 1];

        double medVal = ChartMath.weightedMedian(srcV, srcW, srcN);
        if (!Double.isFinite(medVal) || medVal <= 0.0) {
            medVal = ChartMath.medianSorted(sortedPts);
        }
        if (!Double.isFinite(minVal) || !Double.isFinite(maxVal) || medVal <= 0.0) {
            return null;
        }

        double firstVal = bV[0];
        double lastVal = bV[bN - 1];
        double pct;
        if (bN >= 6) {
            int edge = Math.min(3, bN / 4 + 1);
            double[] head = Arrays.copyOfRange(bV, 0, edge);
            double[] tail = Arrays.copyOfRange(bV, bN - edge, bN);
            Arrays.sort(head);
            Arrays.sort(tail);
            double startMed = ChartMath.medianSorted(head);
            double endMed = ChartMath.medianSorted(tail);
            pct = startMed > 0.0 ? (endMed - startMed) * 100.0 / startMed : 0.0;
        } else {
            pct = firstVal > 0.0 ? (lastVal - firstVal) * 100.0 / firstVal : 0.0;
        }

        double lo = Math.min(minVal, medVal * 0.94);
        double hi = Math.max(maxVal, medVal * 1.06);

        boolean showBuyRef = buyPrice > 0L && buyPrice >= medVal * 0.55 && buyPrice <= medVal * 1.35;
        if (showBuyRef) {
            lo = Math.min(lo, (double) buyPrice);
            hi = Math.max(hi, (double) buyPrice);
        }
        double pad = Math.max((hi - lo) * 0.12, medVal * 0.015);
        lo = Math.max(0.0, lo - pad);
        hi = hi + pad;
        double ySpan = Math.max(1e-6, hi - lo);

        List<BazaarHistoryModel.Point> pts = new ArrayList<>(bN);
        for (int i = 0; i < bN; i++) {
            double x = Math.max(0.0, Math.min(1.0, bX[i]));
            double y = Math.max(0.0, Math.min(1.0, 1.0 - (bV[i] - lo) / ySpan));
            pts.add(new BazaarHistoryModel.Point(x, y));
        }
        Double buyY = showBuyRef ? Math.max(0.0, Math.min(1.0, 1.0 - (buyPrice - lo) / ySpan)) : null;
        double medY = Math.max(0.0, Math.min(1.0, 1.0 - (medVal - lo) / ySpan));
        double maxGap = bucketHourly ? 0.35 : Math.max(0.08, ("hour".equals(history.res()) ? 3_600L : 86_400L) * 6.0 / Math.max(1L, to - from));
        return new Sparkline(pts, minVal, maxVal, medVal, firstVal, lastVal, pct, salesPerDay, useClean, buyY, medY, maxGap);
    }

    private AhHistoryModel() {
    }

    static History parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return null;
        }
        JsonObject o = root.getAsJsonObject();
        if (o.has("error") || !o.has("rows") || !o.get("rows").isJsonArray()) {
            return null;
        }
        String item = optStr(o, "item");
        String res = optStr(o, "res");
        JsonArray arr = o.getAsJsonArray("rows");
        List<Row> rows = new ArrayList<>(arr.size());
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject r = el.getAsJsonObject();
            long t = optLong(r, "time", 0L);
            if (t <= 0L) {
                continue;
            }
            int sales = (int) optLong(r, "sales", 0L);
            long p10 = optLong(r, "p10", 0L);
            long p50 = optLong(r, "p50", 0L);
            long p90 = optLong(r, "p90", 0L);
            long mean = optLong(r, "mean", 0L);
            long clean = optLong(r, "clean_p50", 0L);
            long sellTime = optLong(r, "sell_time", 0L);
            if (p50 <= 0L && mean <= 0L && sales <= 0) {
                continue;
            }
            rows.add(new Row(t, sales, p10, p50, p90, mean, clean, sellTime));
        }
        rows.sort(Comparator.comparingLong(Row::epochSec));
        return new History(item == null ? "" : item, res == null ? "day" : res, rows);
    }

    static Plot buildPlot(History history, Range range, Metric metric, int zoom, boolean showFloor,
                          int xTickCount, ZoneId zone) {
        if (history == null || history.rows().isEmpty()) {
            return null;
        }
        List<Row> all = history.rows();
        long end = all.get(all.size() - 1).epochSec();
        long baseSpan = range.spanSec > 0L ? range.spanSec : Math.max(86_400L, end - all.get(0).epochSec());
        int z = Math.max(1, Math.min(8, zoom));
        long span = Math.max(3_600L, baseSpan / z);
        long start = range == Range.ALL && z == 1 ? all.get(0).epochSec() : end - span;

        List<Row> sliced = new ArrayList<>();
        for (Row r : all) {
            if (r.epochSec() >= start && r.epochSec() <= end) {
                sliced.add(r);
            }
        }
        if (sliced.isEmpty()) {
            sliced = all;
            start = sliced.get(0).epochSec();
            end = sliced.get(sliced.size() - 1).epochSec();
        }
        long from = sliced.get(0).epochSec();
        long to = Math.max(from + 1L, end);

        double[] primVals = new double[sliced.size()];
        double[] floorVals = showFloor && metric.isPrice() ? new double[sliced.size()] : new double[0];
        for (int i = 0; i < sliced.size(); i++) {
            Row r = sliced.get(i);
            double v = r.value(metric);
            primVals[i] = (Double.isFinite(v) && (v > 0.0 || !metric.isPrice())) ? v : Double.NaN;
            if (floorVals.length > 0) {
                double fl = r.floorValue();
                floorVals[i] = (Double.isFinite(fl) && fl > 0.0) ? fl : Double.NaN;
            }
        }
        List<double[]> seriesList = new ArrayList<>(2);
        seriesList.add(primVals);
        if (floorVals.length > 0) {
            seriesList.add(floorVals);
        }
        double[] bounds = metric.isPrice()
                ? ChartMath.robustRange(seriesList, 3.0, 6)
                : rawMinMax(primVals);
        if (bounds == null) {
            return null;
        }
        ChartMath.NiceScale scale = ChartMath.niceScale(bounds[0], bounds[1], 4);
        double lo = scale.lo();
        double hi = scale.hi();
        double ySpan = Math.max(1e-6, hi - lo);

        List<BazaarHistoryModel.Point> primary = new ArrayList<>(sliced.size());
        List<BazaarHistoryModel.Point> floorPts = new ArrayList<>(showFloor && metric.isPrice() ? sliced.size() : 0);
        for (Row r : sliced) {
            double x = (double) (r.epochSec() - from) / (to - from);
            double v = r.value(metric);
            if (Double.isFinite(v) && (v > 0.0 || !metric.isPrice())) {
                double y = 1.0 - (v - lo) / ySpan;
                primary.add(new BazaarHistoryModel.Point(x, Math.max(0.0, Math.min(1.0, y))));
            }
            if (showFloor && metric.isPrice()) {
                double fl = r.floorValue();
                if (Double.isFinite(fl) && fl > 0.0) {
                    double y = 1.0 - (fl - lo) / ySpan;
                    floorPts.add(new BazaarHistoryModel.Point(x, Math.max(0.0, Math.min(1.0, y))));
                }
            }
        }
        if (primary.isEmpty()) {
            return null;
        }

        List<BazaarHistoryModel.YLabel> yLabels = ChartMath.yLabels(scale);

        int ticks = Math.max(2, Math.min(7, xTickCount));
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(to - from <= 2L * 86_400L ? "HH:mm" : "MMM d")
                .withZone(zone);
        List<String> xLabels = new ArrayList<>(ticks);
        for (int i = 0; i < ticks; i++) {
            long t = from + Math.round((double) i / (ticks - 1) * (to - from));
            xLabels.add(fmt.format(Instant.ofEpochSecond(t)));
        }

        long stepSec = "hour".equals(history.res()) ? 3_600L : 86_400L;
        double maxGap = Math.max(0.06, (stepSec * 4.5) / Math.max(1L, to - from));
        return new Plot(from, to, lo, hi, maxGap, primary, floorPts, sliced, yLabels, xLabels);
    }

    record SampleDot(double x, double y, ItemDetailClient.Sample sample) {
    }

    record DetailPlot(long fromSec, long toSec, double lo, double hi, double maxGap,
                      List<BazaarHistoryModel.Point> line, List<ItemDetailClient.Bucket> buckets,
                      List<SampleDot> dots, Double q1Y, Double q3Y, Double refY,
                      List<BazaarHistoryModel.YLabel> yLabels, List<String> xLabels) {
        SampleDot nearestDot(int mouseX, int mouseY, int left, int top, int w, int h, double maxDistPx) {
            SampleDot best = null;
            double bestD2 = maxDistPx * maxDistPx;
            for (SampleDot d : dots) {
                double px = left + d.x() * w;
                double py = top + d.y() * h;
                double dx = px - mouseX;
                double dy = py - mouseY;
                double d2 = dx * dx + dy * dy;
                if (d2 <= bestD2) {
                    bestD2 = d2;
                    best = d;
                }
            }
            return best;
        }

        ItemDetailClient.Bucket nearestBucket(double xFrac) {
            if (buckets.isEmpty()) {
                return null;
            }
            long target = fromSec + Math.round(Math.max(0.0, Math.min(1.0, xFrac)) * Math.max(1L, toSec - fromSec));
            ItemDetailClient.Bucket best = buckets.get(0);
            long bestDist = Math.abs(best.epochSec() - target);
            for (int i = 1; i < buckets.size(); i++) {
                ItemDetailClient.Bucket b = buckets.get(i);
                long d = Math.abs(b.epochSec() - target);
                if (d < bestDist) {
                    bestDist = d;
                    best = b;
                }
            }
            return best;
        }
    }

    static DetailPlot buildDetailPlot(ItemDetailClient.DetailResult res, int zoom,
                                      Long refPrice, int xTickCount, ZoneId zone) {
        if (res == null || !res.ok()) {
            return null;
        }
        List<ItemDetailClient.Bucket> allB = res.buckets();
        List<ItemDetailClient.Sample> allS = res.samples();
        if (allB.isEmpty() && allS.isEmpty()) {
            return null;
        }
        long minT = Long.MAX_VALUE;
        long maxT = Long.MIN_VALUE;

        boolean sparseSingleBucket = allB.size() <= 1 && !allS.isEmpty();
        if (!sparseSingleBucket) {
            for (ItemDetailClient.Bucket b : allB) {
                minT = Math.min(minT, b.epochSec());
                maxT = Math.max(maxT, b.epochSec());
            }
        }
        for (ItemDetailClient.Sample s : allS) {
            minT = Math.min(minT, s.epochSec());
            maxT = Math.max(maxT, s.epochSec());
        }
        if (minT == Long.MAX_VALUE) {
            return null;
        }
        int z = Math.max(1, Math.min(8, zoom));
        long from;
        long to;
        if (maxT - minT < 3_600L) {
            long mid = (minT + maxT) / 2L;
            long halfPad = Math.max(1_800L, (maxT - minT) / 2L + 900L);
            from = mid - halfPad;
            to = mid + halfPad;
        } else {
            long baseSpan = maxT - minT;
            long span = Math.max(3_600L, baseSpan / z);
            from = z == 1 ? minT : maxT - span;
            to = Math.max(from + 60L, maxT);
        }

        List<ItemDetailClient.Bucket> buckets = new ArrayList<>();
        for (ItemDetailClient.Bucket b : allB) {
            if (b.epochSec() >= from && b.epochSec() <= to && b.typical() > 0L) {
                buckets.add(b);
            }
        }
        List<ItemDetailClient.Sample> samples = new ArrayList<>();
        for (ItemDetailClient.Sample s : allS) {
            if (s.epochSec() >= from && s.epochSec() <= to && s.price() > 0L) {
                samples.add(s);
            }
        }
        if (buckets.isEmpty() && samples.isEmpty()) {
            buckets = new ArrayList<>(allB);
            samples = new ArrayList<>(allS);
            from = minT;
            to = Math.max(from + 60L, maxT);
        }

        double[][] trend = buildSmoothTrend(buckets, from, to);

        List<double[]> series = new ArrayList<>(2);
        if (trend[1].length > 0) {
            series.add(trend[1]);
        } else if (!buckets.isEmpty()) {
            double[] bv = new double[buckets.size()];
            for (int i = 0; i < buckets.size(); i++) {
                bv[i] = buckets.get(i).typical();
            }
            series.add(bv);
        }
        if (!samples.isEmpty()) {
            double[] sv = new double[samples.size()];
            for (int i = 0; i < samples.size(); i++) {
                sv[i] = samples.get(i).price();
            }
            series.add(sv);
        }
        double[] bounds = ChartMath.robustRange(series, 2.3, 6);
        if (bounds == null) {
            return null;
        }
        double loRaw = bounds[0];
        double hiRaw = bounds[1];
        if (hiRaw - loRaw < Math.max(1.0, loRaw * 0.04)) {
            double padY = Math.max(10.0, loRaw * 0.12);
            loRaw = Math.max(0.0, loRaw - padY);
            hiRaw = hiRaw + padY;
        }
        if (refPrice != null && refPrice > 0L && refPrice >= loRaw * 0.50 && refPrice <= hiRaw * 1.65) {
            loRaw = Math.min(loRaw, refPrice);
            hiRaw = Math.max(hiRaw, refPrice);
        }
        ChartMath.NiceScale scale = ChartMath.niceScale(loRaw, hiRaw, 4);
        double lo = scale.lo();
        double hi = scale.hi();
        double ySpan = Math.max(1e-6, hi - lo);

        List<BazaarHistoryModel.Point> line = new ArrayList<>(trend[0].length);
        for (int i = 0; i < trend[0].length; i++) {
            double y = 1.0 - (trend[1][i] - lo) / ySpan;
            line.add(new BazaarHistoryModel.Point(clamp01(trend[0][i]), clamp01(y)));
        }
        List<SampleDot> dots = new ArrayList<>(samples.size());
        for (ItemDetailClient.Sample s : samples) {
            double x = (double) (s.epochSec() - from) / (to - from);
            double y = 1.0 - (s.price() - lo) / ySpan;
            if (y >= -0.05 && y <= 1.05) {
                dots.add(new SampleDot(clamp01(x), clamp01(y), s));
            }
        }

        Double q1Y = null;
        Double q3Y = null;
        if (res.estimate() != null && res.estimate().q1() > 0L && res.estimate().q3() > res.estimate().q1()) {
            q1Y = clamp01(1.0 - (res.estimate().q1() - lo) / ySpan);
            q3Y = clamp01(1.0 - (res.estimate().q3() - lo) / ySpan);
        }
        Double refY = null;
        if (refPrice != null && refPrice > 0L) {
            double ry = 1.0 - (refPrice - lo) / ySpan;
            if (ry >= 0.0 && ry <= 1.0) {
                refY = ry;
            }
        }

        List<BazaarHistoryModel.YLabel> yLabels = ChartMath.yLabels(scale);
        long xSpanSec = Math.max(1L, to - from);
        int ticks = Math.max(2, Math.min(6, xTickCount));
        String xPattern = xSpanSec <= 36L * 3_600L ? "HH:mm"
                : (xSpanSec <= 4L * 86_400L + 43_200L ? "MMM d HH'h'" : "MMM d");
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(xPattern).withZone(zone);
        List<String> xLabels = new ArrayList<>(ticks);
        for (int i = 0; i < ticks; i++) {
            long t = from + Math.round((double) i / (ticks - 1) * xSpanSec);
            xLabels.add(fmt.format(Instant.ofEpochSecond(t)));
        }

        double maxGap = 1.05;
        return new DetailPlot(from, to, lo, hi, maxGap, line, buckets, dots, q1Y, q3Y, refY, yLabels, xLabels);
    }

    private static double[][] buildSmoothTrend(List<ItemDetailClient.Bucket> buckets, long from, long to) {
        int n = buckets.size();
        if (n == 0) {
            return new double[][] {new double[0], new double[0]};
        }
        long span = Math.max(1L, to - from);
        if (n < 6) {
            double[] xs = new double[n];
            double[] vs = new double[n];
            for (int i = 0; i < n; i++) {
                ItemDetailClient.Bucket b = buckets.get(i);
                xs[i] = (double) (b.epochSec() - from) / span;
                vs[i] = b.typical();
            }
            return new double[][] {xs, vs};
        }

        boolean[] drop = new boolean[n];
        for (int i = 1; i < n - 1; i++) {
            ItemDetailClient.Bucket cur = buckets.get(i);
            if (cur.count() <= 2) {
                double v = cur.typical();
                double prev = buckets.get(i - 1).typical();
                double next = buckets.get(i + 1).typical();
                if (v > 0.0 && prev > 0.0 && next > 0.0) {
                    double rPrev = Math.max(v / prev, prev / v);
                    double rNext = Math.max(v / next, next / v);
                    if (rPrev > 2.2 && rNext > 2.2) {
                        drop[i] = true;
                    }
                }
            }
        }

        int bins = Math.min(18, Math.max(6, n / 2));
        TreeMap<Integer, List<ItemDetailClient.Bucket>> grouped = new TreeMap<>();
        for (int i = 0; i < n; i++) {
            if (drop[i]) {
                continue;
            }
            ItemDetailClient.Bucket b = buckets.get(i);
            double xf = Math.max(0.0, Math.min(0.999999, (double) (b.epochSec() - from) / span));
            int slot = (int) (xf * bins);
            grouped.computeIfAbsent(slot, k -> new ArrayList<>()).add(b);
        }
        double[] xs = new double[grouped.size()];
        double[] vs = new double[grouped.size()];
        int k = 0;
        for (var e : grouped.entrySet()) {
            List<ItemDetailClient.Bucket> list = e.getValue();
            double[] vals = new double[list.size()];
            int[] wts = new int[list.size()];
            double tSum = 0.0;
            int wSum = 0;
            int kept = 0;
            for (ItemDetailClient.Bucket b : list) {
                int w = Math.max(1, Math.min(15, b.count()));
                vals[kept] = b.typical();
                wts[kept] = w;
                tSum += ((double) (b.epochSec() - from) / span) * w;
                wSum += w;
                kept++;
            }
            if (kept == 0) {
                continue;
            }
            xs[k] = tSum / Math.max(1, wSum);
            vs[k] = ChartMath.weightedMedian(vals, wts, kept);
            k++;
        }
        if (k < 2) {
            double[] rx = new double[n];
            double[] rv = new double[n];
            for (int i = 0; i < n; i++) {
                rx[i] = (double) (buckets.get(i).epochSec() - from) / span;
                rv[i] = buckets.get(i).typical();
            }
            return new double[][] {rx, rv};
        }
        xs = Arrays.copyOf(xs, k);
        vs = Arrays.copyOf(vs, k);
        if (k >= 3) {
            double[] sm = Arrays.copyOf(vs, k);
            for (int i = 1; i < k - 1; i++) {
                sm[i] = 0.22 * vs[i - 1] + 0.56 * vs[i] + 0.22 * vs[i + 1];
            }
            vs = sm;
        }
        return new double[][] {xs, vs};
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double[] rawMinMax(double[] vals) {
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        for (double v : vals) {
            if (Double.isFinite(v)) {
                if (v < lo) {
                    lo = v;
                }
                if (v > hi) {
                    hi = v;
                }
            }
        }
        return Double.isFinite(lo) && Double.isFinite(hi) ? new double[] {lo, hi} : null;
    }

    static String formatSellTime(long seconds) {
        if (seconds <= 0L) {
            return "-";
        }
        if (seconds < 60L) {
            return seconds + "s";
        }
        long mins = seconds / 60L;
        if (mins < 60L) {
            return mins + "m";
        }
        long hrs = mins / 60L;
        long rem = mins % 60L;
        return (rem == 0L || hrs >= 10L) ? hrs + "h" : hrs + "h " + rem + "m";
    }

    private static String optStr(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        try {
            return o.get(key).getAsString();
        } catch (Exception e) {
            return null;
        }
    }

    private static long optLong(JsonObject o, String key, long def) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        try {
            return Math.round(o.get(key).getAsDouble());
        } catch (Exception e) {
            return def;
        }
    }
}
