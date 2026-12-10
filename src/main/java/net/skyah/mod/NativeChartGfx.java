package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class NativeChartGfx {
    private NativeChartGfx() {
    }

    static void runNative(GuiGraphicsExtractor g, int guiScale, Runnable fn) {
        int s = Math.max(1, guiScale);
        if (s == 1) {
            fn.run();
            return;
        }
        McCompat.pushScale(g, 1.0f / s);
        try {
            fn.run();
        } finally {
            McCompat.popScale(g);
        }
    }

    static void drawTextScaled(GuiGraphicsExtractor g, Font font, Component text, float x, float y, float scale, int color) {
        if (Math.abs(scale - 1.0f) < 1e-4f) {
            g.text(font, text, Math.round(x), Math.round(y), color);
            return;
        }
        McCompat.pushScale(g, scale);
        try {
            g.text(font, text, Math.round(x / scale), Math.round(y / scale), color);
        } finally {
            McCompat.popScale(g);
        }
    }

    static void frame(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        if (x2 <= x1 || y2 <= y1) {
            return;
        }
        g.fill(x1, y1, x2, y1 + 1, color);
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1, x1 + 1, y2, color);
        g.fill(x2 - 1, y1, x2, y2, color);
    }

    static void dashedHLine(GuiGraphicsExtractor g, int x1, int x2, int y, int dashPx, int gapPx, int color) {
        int step = Math.max(2, dashPx + gapPx);
        for (int x = x1; x < x2; x += step) {
            g.fill(x, y, Math.min(x2, x + dashPx), y + 1, color);
        }
    }

    static void drawSmoothSeries(GuiGraphicsExtractor g, int left, int top, int w, int h, int yBot,
                                 List<BazaarHistoryModel.Point> pts, double maxGap,
                                 int rgb, float topAlpha, float thickness, int fillStepPx) {
        if (pts == null || pts.size() < 2 || w < 4 || h < 4) {
            return;
        }
        List<double[]> segX = new ArrayList<>();
        List<double[]> segY = new ArrayList<>();
        List<Double> curX = new ArrayList<>();
        List<Double> curY = new ArrayList<>();
        double prevRawX = -1.0;
        for (BazaarHistoryModel.Point p : pts) {
            if (!curX.isEmpty() && p.x() - prevRawX > maxGap) {
                flushSegment(segX, segY, curX, curY);
            }
            double px = left + p.x() * w;
            double py = top + p.y() * h;
            if (!curX.isEmpty() && px <= curX.get(curX.size() - 1) + 0.25) {
                curY.set(curY.size() - 1, py);
            } else {
                curX.add(px);
                curY.add(py);
            }
            prevRawX = p.x();
        }
        flushSegment(segX, segY, curX, curY);

        for (int i = 0; i < segX.size(); i++) {
            double[] xs = segX.get(i);
            double[] ys = segY.get(i);
            if (xs.length >= 2) {
                drawSmoothSegment(g, xs, ys, yBot, rgb, topAlpha, thickness, fillStepPx);
            } else if (xs.length == 1) {
                drawSquare(g, (int) Math.round(xs[0]), (int) Math.round(ys[0]), Math.max(2, Math.round(thickness)), rgb, 1.0f, 0);
            }
        }
    }

    private static void flushSegment(List<double[]> segX, List<double[]> segY, List<Double> curX, List<Double> curY) {
        if (curX.isEmpty()) {
            return;
        }
        double[] xs = new double[curX.size()];
        double[] ys = new double[curY.size()];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = curX.get(i);
            ys[i] = curY.get(i);
        }
        segX.add(xs);
        segY.add(ys);
        curX.clear();
        curY.clear();
    }

    private static void drawSmoothSegment(GuiGraphicsExtractor g, double[] xs, double[] ys, int yBot,
                                          int rgb, float topAlpha, float thickness, int fillStepPx) {
        ChartMath.MonotoneSpline spline = ChartMath.spline(xs, ys);
        int x0 = (int) Math.round(xs[0]);
        int x1 = (int) Math.round(xs[xs.length - 1]);
        if (x1 <= x0) {
            return;
        }
        int step = Math.max(1, fillStepPx);
        int baseRgb = rgb & 0xFFFFFF;
        if (topAlpha > 0.01f) {
            int gradTop = (clampAlpha(topAlpha) << 24) | baseRgb;
            int gradBot = baseRgb;
            for (int x = x0; x <= x1; x += step) {
                int xEnd = Math.min(x1 + 1, x + step);
                int yi = (int) Math.floor(spline.eval(x + (xEnd - x) * 0.5));
                if (yi + 1 < yBot) {
                    g.fillGradient(x, yi + 1, xEnd, yBot, gradTop, gradBot);
                }
            }
        }

        int solidCol = 0xFF000000 | baseRgb;
        int softCol = (0x70 << 24) | baseRgb;
        int shadowCol = 0x66000000;
        boolean withShadow = topAlpha <= 0.01f;
        double half = Math.max(0.7, thickness * 0.5);
        double prevY = spline.eval(x0);
        for (int x = x0; x <= x1; x++) {
            double yf = spline.eval(x);
            double lo = Math.min(prevY, yf) - half;
            double hi = Math.max(prevY, yf) + half;
            int iyLo = (int) Math.ceil(lo);
            int iyHi = (int) Math.floor(hi);
            if (iyHi < iyLo) {
                int mid = (int) Math.round(0.5 * (lo + hi));
                iyLo = mid;
                iyHi = mid;
            }
            if (withShadow) {
                g.fill(x, iyHi + 1, x + 1, iyHi + 3, shadowCol);
            }
            g.fill(x, iyLo, x + 1, iyHi + 1, solidCol);
            if (iyLo - lo > 0.25) {
                g.fill(x, iyLo - 1, x + 1, iyLo, softCol);
            }
            if (hi - iyHi > 0.25) {
                g.fill(x, iyHi + 1, x + 1, iyHi + 2, softCol);
            }
            prevY = yf;
        }
    }

    static void drawSquare(GuiGraphicsExtractor g, int cx, int cy, int halfSize,
                           int fillRgb, float fillAlpha, int borderArgb) {
        int r = Math.max(1, halfSize);
        int x1 = cx - r;
        int y1 = cy - r;
        int x2 = cx + r + 1;
        int y2 = cy + r + 1;
        int borderAlpha = (borderArgb >>> 24) & 0xFF;
        if (borderAlpha > 0) {
            g.fill(x1 - 1, y1 - 1, x2 + 1, y2 + 1, borderArgb);
        }
        int fillCol = (clampAlpha(fillAlpha) << 24) | (fillRgb & 0xFFFFFF);
        g.fill(x1, y1, x2, y2, fillCol);
    }

    static void drawSparklineBox(GuiGraphicsExtractor g, int guiScale,
                                 float boxXGui, float boxYGui, float boxWGui, float boxHGui,
                                 AhHistoryModel.Sparkline sp, boolean hovered) {
        drawSparklineBox(g, guiScale, boxXGui, boxYGui, boxWGui, boxHGui, sp, hovered, true);
    }

    static void drawSparklineBox(GuiGraphicsExtractor g, int guiScale,
                                 float boxXGui, float boxYGui, float boxWGui, float boxHGui,
                                 AhHistoryModel.Sparkline sp, boolean hovered, boolean dark) {
        int s = Math.max(1, guiScale);
        int L = Math.round(boxXGui * s);
        int T = Math.round(boxYGui * s);
        int R = Math.round((boxXGui + boxWGui) * s);
        int B = Math.round((boxYGui + boxHGui) * s);
        if (R - L < 10 || B - T < 8) {
            return;
        }
        runNative(g, s, () -> {
            int bg = dark ? (hovered ? 0x88141720 : 0x6E08090C) : (hovered ? 0xFFE3DFD3 : 0xFFD9D5C9);
            int brd = dark ? (hovered ? 0xAA55FFFF : 0x30FFFFFF) : (hovered ? 0xCC0E7490 : 0x55555555);
            g.fill(L, T, R, B, bg);
            frame(g, L, T, R, B, brd);
            if (sp == null || sp.points().size() < 2) {
                return;
            }
            int padX = Math.max(3, Math.round(2.5f * s));
            int padY = Math.max(3, Math.round(2.5f * s));
            int pL = L + padX;
            int pR = R - padX;
            int pT = T + padY;
            int pB = B - padY;
            int pW = Math.max(4, pR - pL);
            int pH = Math.max(4, pB - pT);

            int my = pT + (int) Math.round(sp.medianY() * pH);
            g.fill(pL, my, pR, my + 1, dark ? 0x16FFFFFF : 0x263D3930);

            if (sp.buyY() != null) {
                int by = pT + (int) Math.round(sp.buyY() * pH);
                int dash = Math.max(3, Math.round(2.2f * s));
                int gap = Math.max(2, Math.round(1.8f * s));
                int refCol = dark ? 0xAA55FFFF : 0xCC0E7490;
                dashedHLine(g, pL, pR, by, dash, gap, refCol);
                g.fill(L + 1, by - 1, Math.min(R - 1, L + 3), by + 2, dark ? 0xFF55FFFF : 0xFF0E7490);
            }

            double chg = sp.pctChange();
            int lineRgb = dark
                    ? (chg > 2.5 ? 0x55FF55 : (chg < -2.5 ? 0xFF5555 : 0xFFAA00))
                    : (chg > 2.5 ? 0x15803D : (chg < -2.5 ? 0xB91C1C : 0xB86700));
            drawSmoothSeries(g, pL, pT, pW, pH, B - 1, sp.points(), sp.maxGap(),
                    lineRgb, dark ? 0.24f : 0.14f, Math.max(1.3f, s * 0.55f), Math.max(2, s));

            BazaarHistoryModel.Point last = sp.points().get(sp.points().size() - 1);
            int ex = pL + (int) Math.round(last.x() * pW);
            int ey = pT + (int) Math.round(last.y() * pH);
            drawSquare(g, ex, ey, Math.max(2, Math.round(s * 0.65f)), lineRgb, 1.0f,
                    dark ? 0xCC101010 : 0xBBFFFFFF);
        });
    }

    static String formatVolume(double salesPerDay) {
        if (salesPerDay >= 10.0) {
            return Math.round(salesPerDay) + "/d";
        }
        if (salesPerDay >= 0.1) {
            return String.format(Locale.ROOT, "%.1f/d", salesPerDay);
        }
        return "";
    }

    static String formatSignedPct(double pct) {
        long r = Math.round(pct);
        return (r > 0L ? "+" : "") + r + "%";
    }

    static List<FormattedCharSequence> buildSparklineTooltip(AhHistoryModel.Sparkline sp, long buyPrice) {
        if (sp == null) {
            return List.of();
        }
        double chg = sp.pctChange();
        ChatFormatting tc = chg > 2.5 ? ChatFormatting.GREEN : (chg < -2.5 ? ChatFormatting.RED : ChatFormatting.GOLD);
        String sign = chg > 0.05 ? "+" : "";
        String title = sp.cleanSeries() ? "7d Clean Base " : "7d Base (All Sales) ";
        List<FormattedCharSequence> tip = new ArrayList<>(4);
        tip.add(Component.literal(title).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(String.format(Locale.ROOT, "%s%.1f%%", sign, chg)).withStyle(tc))
                .getVisualOrderText());
        tip.add(Component.literal("Median: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(FlipChat.fmt(Math.round(sp.medianVal()))).withStyle(ChatFormatting.WHITE))
                .append(Component.literal("  (" + FlipChat.fmt(Math.round(sp.minVal()))
                        + " - " + FlipChat.fmt(Math.round(sp.maxVal())) + ")").withStyle(ChatFormatting.DARK_GRAY))
                .getVisualOrderText());
        String vol = formatVolume(sp.salesPerDay());
        var line3 = Component.empty();
        if (!vol.isEmpty()) {
            line3.append(Component.literal("Volume: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(vol).withStyle(ChatFormatting.WHITE));
        }
        if (buyPrice > 0L && sp.medianVal() > 0.0) {
            double vsMed = (buyPrice - sp.medianVal()) * 100.0 / sp.medianVal();
            ChatFormatting bc = vsMed <= -3.0 ? ChatFormatting.GREEN
                    : (vsMed >= 5.0 ? ChatFormatting.RED : ChatFormatting.GRAY);
            if (!vol.isEmpty()) {
                line3.append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY));
            }
            line3.append(Component.literal("Buy: ").withStyle(ChatFormatting.AQUA))
                    .append(Component.literal(FlipChat.fmt(buyPrice)).withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" (" + formatSignedPct(vsMed) + ")").withStyle(bc));
        }
        if (!line3.getSiblings().isEmpty()) {
            tip.add(line3.getVisualOrderText());
        }
        tip.add(Component.literal("Click for exact Comps chart").withStyle(ChatFormatting.AQUA).getVisualOrderText());
        return List.copyOf(tip);
    }

    private static int clampAlpha(float a) {
        return Math.max(0, Math.min(255, Math.round(a * 255.0f)));
    }
}
