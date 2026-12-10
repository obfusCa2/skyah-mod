package net.skyah.mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ChartMath {
    record NiceScale(double lo, double hi, double step, List<Double> ticks) {
    }

    private ChartMath() {
    }

    static double[] filterSpikes(double[] values, double factor, int reach) {
        if (values == null || values.length == 0) {
            return new double[0];
        }
        double[] pos = new double[values.length];
        int n = 0;
        for (double v : values) {
            if (Double.isFinite(v) && v > 0.0) {
                pos[n++] = v;
            }
        }
        if (n < 5) {
            return Arrays.copyOf(pos, n);
        }
        double[] kept = new double[n];
        int k = 0;
        double[] near = new double[reach * 2 + 1];
        for (int i = 0; i < n; i++) {
            int lo = Math.max(0, i - reach);
            int hi = Math.min(n - 1, i + reach);
            int len = hi - lo + 1;
            System.arraycopy(pos, lo, near, 0, len);
            Arrays.sort(near, 0, len);
            double med = near[len / 2];
            double v = pos[i];
            if (v <= med * factor && v >= med / factor) {
                kept[k++] = v;
            }
        }
        return k > 0 ? Arrays.copyOf(kept, k) : Arrays.copyOf(pos, n);
    }

    static double[] robustRange(List<double[]> series, double factor, int reach) {
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        for (double[] s : series) {
            double[] clean = filterSpikes(s, factor, reach);
            for (double v : clean) {
                if (v < lo) {
                    lo = v;
                }
                if (v > hi) {
                    hi = v;
                }
            }
        }
        if (!Double.isFinite(lo) || !Double.isFinite(hi)) {
            return null;
        }

        List<Double> allPos = new ArrayList<>();
        for (double[] s : series) {
            for (double v : s) {
                if (Double.isFinite(v) && v > 0.0) {
                    allPos.add(v);
                }
            }
        }
        if (allPos.size() >= 20) {
            double[] sorted = new double[allPos.size()];
            for (int i = 0; i < sorted.length; i++) {
                sorted[i] = allPos.get(i);
            }
            Arrays.sort(sorted);
            double p98 = percentileSorted(sorted, 0.98);
            double p02 = percentileSorted(sorted, 0.02);
            if (p98 > 0.0 && hi > p98 * 2.5) {
                hi = p98 * 1.25;
            }
            if (p02 > 0.0 && lo < p02 * 0.35) {
                lo = p02 * 0.85;
            }
            if (hi <= lo) {
                lo = Math.min(lo, p02);
                hi = Math.max(hi, p98);
            }
        }
        return new double[] {lo, hi};
    }

    static double[] volumeRange(List<double[]> series) {
        List<Double> pos = new ArrayList<>();
        double rawMax = 0.0;
        for (double[] s : series) {
            if (s == null) {
                continue;
            }
            for (double v : s) {
                if (Double.isFinite(v) && v >= 0.0) {
                    if (v > rawMax) {
                        rawMax = v;
                    }
                    if (v > 0.0) {
                        pos.add(v);
                    }
                }
            }
        }
        if (rawMax <= 0.0) {
            return new double[] {0.0, 1.0, 0.0};
        }
        if (pos.size() < 12) {
            return new double[] {0.0, rawMax, 0.0};
        }
        double[] sorted = new double[pos.size()];
        for (int i = 0; i < sorted.length; i++) {
            sorted[i] = pos.get(i);
        }
        Arrays.sort(sorted);
        double p90 = percentileSorted(sorted, 0.90);
        double p96 = percentileSorted(sorted, 0.96);
        double spikeGate = Math.max(p96 * 2.2, p90 * 3.2);
        if (spikeGate > 0.0 && rawMax > spikeGate) {
            double cappedHi = Math.max(p96 * 1.35, p90 * 2.0);
            if (cappedHi > 0.0 && cappedHi < rawMax * 0.85) {
                return new double[] {0.0, cappedHi, rawMax};
            }
        }
        return new double[] {0.0, rawMax, 0.0};
    }

    static double percentileSorted(double[] sorted, double p) {
        if (sorted == null || sorted.length == 0) {
            return 0.0;
        }
        double clamped = Math.max(0.0, Math.min(1.0, p));
        double idx = clamped * (sorted.length - 1);
        int lo = (int) Math.floor(idx);
        int hi = (int) Math.ceil(idx);
        if (lo == hi) {
            return sorted[lo];
        }
        double frac = idx - lo;
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac;
    }

    static NiceScale niceScale(double lo, double hi, int targetSteps) {
        int steps = Math.max(2, targetSteps);
        double span = Math.max(hi - lo, Math.max(Math.abs(hi) * 0.04, 1.0));
        double raw = span / steps;
        double mag = Math.pow(10.0, Math.floor(Math.log10(raw)));
        double f = raw / mag;
        double stepMult;
        if (f <= 1.0) {
            stepMult = 1.0;
        } else if (f <= 2.0) {
            stepMult = 2.0;
        } else if (f <= 2.5) {
            stepMult = 2.5;
        } else if (f <= 5.0) {
            stepMult = 5.0;
        } else {
            stepMult = 10.0;
        }
        double step = stepMult * mag;
        double a = Math.max(0.0, Math.floor(lo / step) * step);
        double b = Math.ceil(hi / step) * step;
        if (b <= a) {
            b = a + step;
        }
        List<Double> ticks = new ArrayList<>();
        for (double v = a; v <= b + step * 0.25 && ticks.size() < 12; v += step) {
            ticks.add(Math.abs(v) < 1e-9 ? 0.0 : v);
        }
        return new NiceScale(a, b, step, ticks);
    }

    static List<BazaarHistoryModel.YLabel> yLabels(NiceScale sc) {
        List<BazaarHistoryModel.YLabel> out = new ArrayList<>(sc.ticks().size());
        double span = Math.max(1e-9, sc.hi() - sc.lo());
        for (double v : sc.ticks()) {
            double y = (sc.hi() - v) / span;
            if (y >= -0.02 && y <= 1.02) {
                out.add(new BazaarHistoryModel.YLabel(Math.max(0.0, Math.min(1.0, y)), formatTick(v, sc)));
            }
        }
        return out;
    }

    static String formatTick(double v, NiceScale sc) {
        if (v <= 0.0) {
            return "0";
        }
        double unit;
        String suffix;
        if (sc.hi() >= 1_000_000_000.0) {
            unit = 1_000_000_000.0;
            suffix = "B";
        } else if (sc.hi() >= 1_000_000.0) {
            unit = 1_000_000.0;
            suffix = "M";
        } else if (sc.hi() >= 10_000.0) {
            unit = 1_000.0;
            suffix = "k";
        } else {
            unit = 1.0;
            suffix = "";
        }
        double rel = sc.step() / unit;
        int dec = rel >= 1.0 ? 0 : (rel >= 0.1 ? 1 : 2);
        String fmt = "%." + dec + "f";
        String s = String.format(java.util.Locale.ROOT, fmt, v / unit);
        if (dec > 0 && s.endsWith(".0")) {
            s = s.substring(0, s.length() - 2);
        } else if (dec > 1 && s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
            if (s.endsWith(".0")) {
                s = s.substring(0, s.length() - 2);
            }
        }
        return s + suffix;
    }

    static double medianSorted(double[] sorted) {
        int n = sorted.length;
        if (n == 0) {
            return 0.0;
        }
        return (n & 1) == 1 ? sorted[n >> 1] : 0.5 * (sorted[(n >> 1) - 1] + sorted[n >> 1]);
    }

    static double weightedMedian(double[] values, int[] weights, int len) {
        if (len <= 0) {
            return 0.0;
        }
        int total = 0;
        for (int i = 0; i < len; i++) {
            total += Math.max(1, Math.min(15, weights[i]));
        }
        double[] exp = new double[total];
        int k = 0;
        for (int i = 0; i < len; i++) {
            int w = Math.max(1, Math.min(15, weights[i]));
            double v = values[i];
            for (int j = 0; j < w; j++) {
                exp[k++] = v;
            }
        }
        Arrays.sort(exp);
        return medianSorted(exp);
    }

    static final class MonotoneSpline {
        private final double[] xs;
        private final double[] ys;
        private final double[] dx;
        private final double[] tang;
        private final int n;

        private MonotoneSpline(double[] xs, double[] ys) {
            this.n = Math.min(xs.length, ys.length);
            this.xs = xs;
            this.ys = ys;
            if (n < 2) {
                this.dx = new double[0];
                this.tang = new double[0];
                return;
            }
            this.dx = new double[n - 1];
            double[] m = new double[n - 1];
            for (int i = 0; i < n - 1; i++) {
                double d = Math.max(1e-6, xs[i + 1] - xs[i]);
                dx[i] = d;
                m[i] = (ys[i + 1] - ys[i]) / d;
            }
            this.tang = new double[n];
            tang[0] = m[0];
            tang[n - 1] = m[n - 2];
            for (int i = 1; i < n - 1; i++) {
                tang[i] = m[i - 1] * m[i] <= 0.0 ? 0.0 : 0.5 * (m[i - 1] + m[i]);
            }
            for (int i = 0; i < n - 1; i++) {
                if (Math.abs(m[i]) < 1e-9) {
                    tang[i] = 0.0;
                    tang[i + 1] = 0.0;
                    continue;
                }
                double a = tang[i] / m[i];
                double b = tang[i + 1] / m[i];
                double h = Math.hypot(a, b);
                if (h > 3.0) {
                    double t = 3.0 / h;
                    tang[i] = t * a * m[i];
                    tang[i + 1] = t * b * m[i];
                }
            }
        }

        double eval(double x) {
            if (n <= 0) {
                return 0.0;
            }
            if (n == 1 || x <= xs[0]) {
                return ys[0];
            }
            if (x >= xs[n - 1]) {
                return ys[n - 1];
            }
            int lo = 0;
            int hi = n - 2;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (xs[mid] <= x) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            double h = dx[lo];
            double t = (x - xs[lo]) / h;
            double t2 = t * t;
            double t3 = t2 * t;
            return (2.0 * t3 - 3.0 * t2 + 1.0) * ys[lo]
                    + (t3 - 2.0 * t2 + t) * h * tang[lo]
                    + (-2.0 * t3 + 3.0 * t2) * ys[lo + 1]
                    + (t3 - t2) * h * tang[lo + 1];
        }
    }

    static MonotoneSpline spline(double[] xs, double[] ys) {
        return new MonotoneSpline(xs, ys);
    }
}
