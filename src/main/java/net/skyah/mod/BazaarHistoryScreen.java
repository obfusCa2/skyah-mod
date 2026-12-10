package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BazaarHistoryScreen extends Screen {
    private static final int TAB_H = 19;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BACKDROP = 0x80060709;
    private static final int PLOT_CANVAS = McGuiChrome.MONITOR_BG;
    private static final int BUY_COL = 0xFF55FFFF;
    private static final int SELL_COL = 0xFFFFAA00;
    private static final int GREEN = 0xFF55FF55;
    private static final int RED = 0xFFFF5555;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final AbstractContainerScreen<?> parent;
    private final String productId;
    private final String fallbackName;
    private final ItemStack iconStack;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DateTimeFormatter tipTime = DateTimeFormatter.ofPattern("MMM d HH:mm").withZone(zone);

    private BazaarHistoryModel.Range range = BazaarHistoryModel.Range.WEEK;
    private BazaarHistoryModel.Metric metric = BazaarHistoryModel.Metric.BUY_PRICE;
    private int zoom = 1;
    private BazaarHistoryModel.Product product;
    private BazaarHistoryModel.Plot plot;
    private String status = "Loading Bazaar history...";
    private int revision = 0;
    private boolean started = false;

    private final List<Hit> hits = new ArrayList<>();
    private int cardX, cardY, cardW, cardH;
    private int plotLeft, plotTop, plotRight, plotBottom;

    public BazaarHistoryScreen(AbstractContainerScreen<?> parent, String productId, String fallbackName) {
        this(parent, productId, fallbackName, null);
    }

    public BazaarHistoryScreen(AbstractContainerScreen<?> parent, String productId, String fallbackName,
                               ItemStack iconStack) {
        super(Component.literal(fallbackName == null ? productId : fallbackName));
        this.parent = parent;
        this.productId = productId;
        this.fallbackName = fallbackName == null ? productId : fallbackName;
        this.iconStack = iconStack == null || iconStack.isEmpty() ? null : iconStack.copyWithCount(1);
    }

    static boolean handleKey(Minecraft mc, AbstractContainerScreen<?> screen, KeyEvent e) {
        if (SkyAhMod.GRAPH_KEY == null || SkyAhMod.GRAPH_KEY.isUnbound() || !SkyAhMod.GRAPH_KEY.matches(e)) {
            return false;
        }
        return tryOpen(mc, screen);
    }

    static boolean handleMouse(Minecraft mc, AbstractContainerScreen<?> screen, MouseButtonEvent e) {
        if (SkyAhMod.GRAPH_KEY == null || SkyAhMod.GRAPH_KEY.isUnbound()
                || e.button() == InputConstants.MOUSE_BUTTON_LEFT
                || e.button() == InputConstants.MOUSE_BUTTON_RIGHT
                || !SkyAhMod.GRAPH_KEY.matchesMouse(e)) {
            return false;
        }
        return tryOpen(mc, screen);
    }

    private static boolean tryOpen(Minecraft mc, AbstractContainerScreen<?> screen) {
        if (mc == null || mc.player == null || screen.getFocused() instanceof net.minecraft.client.gui.components.EditBox box && box.canConsumeInput()) {
            return false;
        }
        if (mc.player.containerMenu != screen.getMenu() || !screen.getMenu().getCarried().isEmpty()) {
            return false;
        }
        Slot hovered = McCompat.slotAt(screen, McCompat.mouseGuiX(mc), McCompat.mouseGuiY(mc));
        if (hovered == null || !hovered.hasItem()) {
            return false;
        }
        ItemStack stack = hovered.getItem();
        PriceCache.ensureBazaarCatalog();
        String rawId = McCompat.skyblockId(stack);
        String display = stack.getHoverName().getString();
        java.util.Map<String, Integer> ench = McCompat.enchantments(stack);
        String bzId = PriceCache.resolveBazaarId(rawId, display, ench);
        if (bzId != null) {
            PriceCache.BazaarItem meta = PriceCache.bazaar(bzId);
            String name = meta != null && meta.name() != null ? meta.name() : PriceCache.cleanDisplayName(display);
            mc.setScreenAndShow(new BazaarHistoryScreen(screen, bzId, name, stack));
            return true;
        }
        String ahId = PriceCache.normalizeItemKey(rawId, ench, McCompat.petInfo(stack));
        if (ahId == null || ahId.isEmpty()) {
            return false;
        }
        PriceCache.ensureAhPrices();
        PriceCache.AhStats ahMeta = PriceCache.ah(ahId);
        String cleanDisp = PriceCache.cleanDisplayName(display);
        String ahName;
        if (cleanDisp.contains("[Lvl ")) {
            ahName = cleanDisp;
        } else if (ahMeta != null && ahMeta.name() != null && !ahMeta.name().isBlank()) {
            ahName = ahMeta.name();
        } else {
            ahName = cleanDisp;
        }
        int stackCnt = Math.max(1, stack.getCount());
        if (stackCnt > 1 && !ahName.startsWith(stackCnt + "x ")) {
            ahName = stackCnt + "x " + ahName;
        }
        ItemDetailClient.ItemQuery query = ItemDetailClient.fromStack(stack, ahId, ahName);
        mc.setScreenAndShow(new AhHistoryScreen(screen, screen.getMenu(), query));
        return true;
    }

    @Override
    protected void init() {
        computeLayout();
        if (!started) {
            started = true;
            product = BazaarHistoryFetcher.cached(productId);
            if (product != null) {
                rebuildPlot();
            }
            fetch();
        } else {
            rebuildPlot();
        }
    }

    private void computeLayout() {
        cardW = Math.min(432, Math.max(308, this.width - 36));
        cardH = Math.min(238, Math.max(196, this.height - 46));
        cardX = (this.width - cardW) / 2;
        cardY = Math.max(TAB_H + 6, (this.height - cardH + TAB_H) / 2);
    }

    private static boolean darkMode() {
        return SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.darkChartGui;
    }

    private void fetch() {
        int req = ++revision;
        status = "Loading Bazaar history...";
        BazaarHistoryFetcher.load(productId).whenComplete((res, err) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return;
            }
            mc.execute(() -> {
                if (req != revision || McCompat.screen(mc) != this) {
                    return;
                }
                if (err != null || res == null) {
                    status = "Could not load history for " + productId;
                    return;
                }
                product = res;
                rebuildPlot();
                if (plot == null) {
                    status = "No recorded history for this range yet.";
                }
            });
        });
    }

    private void rebuildPlot() {
        if (product == null) {
            plot = null;
            return;
        }
        int ticks = Math.max(2, Math.min(5, (cardW - 160) / 84 + 1));
        plot = BazaarHistoryModel.buildPlot(product, range, metric, zoom, true, ticks, zone);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        computeLayout();
        hits.clear();

        int gs = McCompat.guiScale(Minecraft.getInstance());
        boolean dark = darkMode();
        g.fill(0, 0, this.width, this.height, BACKDROP);

        int tabY = cardY - TAB_H;
        int t1x = cardX + 6;
        int t1w = this.font.width("Price") + 14;
        int t2x = t1x + t1w + 2;
        int t2w = this.font.width("Volume") + 14;
        boolean priceAct = !metric.volume;
        boolean t1Hov = mouseX >= t1x && mouseX < t1x + t1w && mouseY >= tabY && mouseY < cardY;
        boolean t2Hov = mouseX >= t2x && mouseX < t2x + t2w && mouseY >= tabY && mouseY < cardY;
        if (!priceAct) {
            McGuiChrome.drawTopTab(g, this.font, t1x, tabY, t1w, TAB_H, "Price", false, t1Hov, false, dark);
        } else {
            McGuiChrome.drawTopTab(g, this.font, t2x, tabY, t2w, TAB_H, "Volume", false, t2Hov, false, dark);
        }
        McGuiChrome.drawPanel(g, cardX, cardY, cardW, cardH, dark);
        if (priceAct) {
            McGuiChrome.drawTopTab(g, this.font, t1x, tabY, t1w, TAB_H, "Price", true, false, false, dark);
        } else {
            McGuiChrome.drawTopTab(g, this.font, t2x, tabY, t2w, TAB_H, "Volume", true, false, false, dark);
        }
        hits.add(new Hit(t1x, tabY, t1w, TAB_H, () -> {
            if (metric.volume) {
                metric = BazaarHistoryModel.Metric.BUY_PRICE;
                rebuildPlot();
            }
        }));
        hits.add(new Hit(t2x, tabY, t2w, TAB_H, () -> {
            if (!metric.volume) {
                metric = BazaarHistoryModel.Metric.BUY_VOL;
                rebuildPlot();
            }
        }));

        int padX = 8;
        int topY = cardY + 7;
        int btnY = topY + 1;
        int btnH = 15;

        int rx = cardX + cardW - padX;
        int closeX = rx - 15;
        boolean closeHov = mouseX >= closeX && mouseX < closeX + 15 && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, closeX, btnY, 15, btnH, "x", false, closeHov, RED, dark);
        hits.add(new Hit(closeX, btnY, 15, btnH, this::onClose));
        rx = closeX - 2;

        int themeX = rx - 15;
        boolean themeHov = mouseX >= themeX && mouseX < themeX + 15 && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, themeX, btnY, 15, btnH, dark ? "L" : "D", false, themeHov, SELL_COL, dark);
        hits.add(new Hit(themeX, btnY, 15, btnH, () -> {
            if (SkyAhMod.CONFIG != null) {
                SkyAhMod.CONFIG.darkChartGui = !SkyAhMod.CONFIG.darkChartGui;
                SkyAhMod.CONFIG.save();
            }
        }));
        if (themeHov) {
            g.setTooltipForNextFrame(List.of(Component.literal(
                    dark ? "Switch to Vanilla Light GUI" : "Switch to Dark Stone GUI").getVisualOrderText()),
                    mouseX, mouseY);
        }
        rx = themeX - 4;

        BazaarHistoryModel.Range[] ranges = {
                BazaarHistoryModel.Range.DAY, BazaarHistoryModel.Range.WEEK,
                BazaarHistoryModel.Range.MONTH, BazaarHistoryModel.Range.ALL
        };
        int[] rWs = new int[ranges.length];
        int rTot = 0;
        for (int i = 0; i < ranges.length; i++) {
            rWs[i] = this.font.width(ranges[i].label) + 8;
            rTot += rWs[i] + (i > 0 ? 1 : 0);
        }
        int rX = rx - rTot;
        int curR = rX;
        for (int i = 0; i < ranges.length; i++) {
            BazaarHistoryModel.Range r = ranges[i];
            int rw = rWs[i];
            boolean act = r == range;
            boolean hov = mouseX >= curR && mouseX < curR + rw && mouseY >= btnY && mouseY < btnY + btnH;
            McGuiChrome.drawButton(g, this.font, curR, btnY, rw, btnH, r.label, act, hov, BUY_COL, dark);
            hits.add(new Hit(curR, btnY, rw, btnH, () -> {
                if (range != r) {
                    range = r;
                    zoom = 1;
                    rebuildPlot();
                }
            }));
            curR += rw + 1;
        }

        String titleStr = product != null ? product.name() : fallbackName;
        int slotX = cardX + padX;
        int titleX = slotX;
        if (iconStack != null && !iconStack.isEmpty()) {
            McGuiChrome.drawSlot(g, slotX, topY, 18, 18,
                    dark ? McGuiChrome.ITEM_SLOT_BG_DARK : McGuiChrome.ITEM_SLOT_BG, dark);
            McCompat.drawItem(g, iconStack, slotX + 1, topY + 1);
            titleX += 22;
        }
        int maxTitleW = Math.max(40, rX - titleX - 6);
        McGuiChrome.drawText(g, this.font, ellipsize(titleStr, maxTitleW), titleX, topY + 1,
                dark ? SELL_COL : 0xFF202020, dark);
        String sub = metric.volume ? "Bazaar  |  Buy vs Sell Volume" : "Bazaar  |  Net spread after 1.25% tax";
        McGuiChrome.drawScaledText(g, this.font, ellipsize(sub, (int) (maxTitleW / 0.85f)),
                titleX, topY + 11, 0.85f, McGuiChrome.mutedInk(dark), dark);

        int statsY = cardY + 29;
        drawStatsStrip(g, cardX + padX, statsY, cardW - padX * 2, dark);

        int footerH = 19;
        plotTop = statsY + 23;
        plotBottom = cardY + cardH - footerH - 13;
        boolean showBook = product != null && product.book() != null && !product.book().isEmpty() && cardW >= 360;
        int bookW = showBook ? 104 : 0;
        plotLeft = cardX + padX + 36;
        plotRight = cardX + cardW - padX - (showBook ? bookW + 10 : 2);

        McGuiChrome.drawSlot(g, plotLeft - 1, plotTop - 1, (plotRight - plotLeft) + 2,
                (plotBottom - plotTop) + 2, McGuiChrome.monitorBg(dark), dark);
        if (plot == null) {
            int msgCol = dark ? 0xFF9AA0AD : 0xFF4F4F4F;
            McGuiChrome.drawText(g, this.font, status,
                    plotLeft + Math.max(10, ((plotRight - plotLeft) - this.font.width(status)) / 2),
                    plotTop + Math.max(16, (plotBottom - plotTop) / 2 - 4), msgCol, dark);
        } else {
            drawChart(g, gs, mouseX, mouseY, dark);
        }
        if (showBook) {
            int bx = plotRight + 8;
            int bh = Math.max(60, plotBottom - plotTop + 2);
            McGuiChrome.drawSlot(g, bx - 1, plotTop - 1, bookW + 2, bh, McGuiChrome.listBg(dark), dark);
            drawOrderBook(g, bx + 3, plotTop + 3, bookW - 6, bh - 8, product.book(), dark);
        }

        int fy = cardY + cardH - footerH;
        McGuiChrome.drawScaledText(g, this.font, "Free Bazaar History  |  Scroll to zoom",
                cardX + padX, fy + 4, 0.85f, McGuiChrome.mutedInk(dark), dark);
        String webTxt = "skyah.net";
        int ww = this.font.width(webTxt) + 10;
        int wx = cardX + cardW - padX - ww;
        boolean webHov = mouseX >= wx && mouseX < wx + ww && mouseY >= fy + 1 && mouseY < fy + 14;
        McGuiChrome.drawButton(g, this.font, wx, fy + 1, ww, 13, webTxt, false, webHov, BUY_COL, dark);
        hits.add(new Hit(wx, fy + 1, ww, 13, () -> {
            String url = "https://skyah.net/bazaar/" + URLEncoder.encode(productId, StandardCharsets.UTF_8);
            ConfirmLinkScreen.confirmLinkNow(this, URI.create(url));
        }));
    }

    private void drawStatsStrip(GuiGraphicsExtractor g, int x, int y, int w, boolean dark) {
        McGuiChrome.drawSlot(g, x, y, w, 17, McGuiChrome.stripBg(dark), dark);
        String buyStr = product != null && product.buy() != null ? BazaarHistoryModel.shortNum(product.buy()) : "-";
        String sellStr = product != null && product.sell() != null ? BazaarHistoryModel.shortNum(product.sell()) : "-";
        String spreadStr = "-";
        int spreadCol = McGuiChrome.statLabel(dark);
        if (product != null && product.buy() != null && product.sell() != null && product.sell() > 0.0) {
            double net = HypixelFees.bazaarNetSpread(product.buy(), product.sell());
            double netPct = net * 100.0 / product.sell();
            spreadStr = String.format(Locale.ROOT, "%s%.1f%%", netPct > 0.05 ? "+" : "", netPct);
            spreadCol = net > 0.0 ? McGuiChrome.statGreen(dark) : McGuiChrome.statRed(dark);
        }
        boolean hasNpc = product != null && product.npc() != null && product.npc() > 0.0;
        String fourthLbl = hasNpc ? "NPC " : "7d ";
        String fourthVal = hasNpc ? BazaarHistoryModel.shortNum(product.npc())
                : (product != null && product.buyWeek() > 0L ? BazaarHistoryModel.shortNum(product.buyWeek()) : "-");

        int colW = Math.max(56, (w - 8) / 4);
        int ty = y + 5;
        int bx = x + 5;
        drawStripCell(g, bx, ty, colW - 4, false, dark,
                "Buy ", buyStr, true, McGuiChrome.statAqua(dark));
        drawStripCell(g, bx + colW, ty, colW - 4, true, dark,
                "Sell ", sellStr, true, McGuiChrome.statGold(dark));
        drawStripCell(g, bx + colW * 2, ty, colW - 4, true, dark,
                "Net ", spreadStr, false, spreadCol);
        drawStripCell(g, bx + colW * 3, ty, w - 10 - colW * 3, true, dark,
                fourthLbl, fourthVal, false, McGuiChrome.statPrimary(dark));
    }

    private void drawStripCell(GuiGraphicsExtractor g, int x, int y, int maxW, boolean sep, boolean dark,
                               String label, String val, boolean boldVal, int valCol) {
        if (sep) {
            g.fill(x - 4, y - 2, x - 3, y + 9, McGuiChrome.stripSep(dark));
        }
        Component text = Component.literal(label).withColor(McGuiChrome.statLabel(dark))
                .append(boldVal
                        ? Component.literal(val).withStyle(ChatFormatting.BOLD).withColor(valCol)
                        : Component.literal(val).withColor(valCol));
        int tw = this.font.width(text);
        if (tw <= maxW || maxW < 24) {
            McGuiChrome.drawText(g, this.font, text, x, y, McGuiChrome.statPrimary(dark), dark);
        } else {
            float sc = Math.max(0.75f, (float) maxW / tw);
            McGuiChrome.drawScaledText(g, this.font, text, x, y + (1.0f - sc) * 4.0f, sc, McGuiChrome.statPrimary(dark), dark);
        }
    }

    private void drawChart(GuiGraphicsExtractor g, int gs, int mouseX, int mouseY, boolean dark) {
        int pad = 4;
        int inLeft = plotLeft + pad;
        int inRight = plotRight - pad;
        int inTop = plotTop + pad;
        int inBottom = plotBottom - pad;
        int inW = inRight - inLeft;
        int inH = inBottom - inTop;
        if (inW < 16 || inH < 16) {
            return;
        }
        BazaarHistoryModel.Sample hovered = (mouseX >= plotLeft && mouseX <= plotRight
                && mouseY >= plotTop && mouseY <= plotBottom)
                ? plot.nearest((double) (mouseX - inLeft) / inW)
                : null;

        int xc = plot.xLabels().size();
        int canvasBg = McGuiChrome.monitorBg(dark);
        int gridHCol = McGuiChrome.gridH(dark);
        int gridVCol = McGuiChrome.gridV(dark);
        int axisCol = McGuiChrome.axisLine(dark);
        int buyLineRgb = McGuiChrome.buyRgb(dark);
        int sellLineRgb = McGuiChrome.sellRgb(dark);
        int crossCol = McGuiChrome.crosshair(dark);

        NativeChartGfx.runNative(g, gs, () -> {
            int L = plotLeft * gs;
            int Rt = plotRight * gs;
            int T0 = plotTop * gs;
            int B0 = plotBottom * gs;
            int iL = inLeft * gs;
            int iR = inRight * gs;
            int iT = inTop * gs;
            int iB = inBottom * gs;
            int Wp = iR - iL;
            int Hp = iB - iT;

            g.fill(L, T0, Rt, B0, canvasBg);
            for (BazaarHistoryModel.YLabel yl : plot.yLabels()) {
                int y = iT + (int) Math.round(yl.y() * Hp);
                g.fill(L, y, Rt, y + 1, gridHCol);
            }
            if (xc >= 2) {
                for (int i = 1; i < xc - 1; i++) {
                    int gx = iL + (int) Math.round((double) i / (xc - 1) * Wp);
                    g.fill(gx, T0, gx + 1, B0, gridVCol);
                }
            }
            g.fill(L, iB, Rt, iB + 1, axisCol);
            if (!plot.secondary().isEmpty()) {
                NativeChartGfx.drawSmoothSeries(g, iL, iT, Wp, Hp, iB, plot.secondary(), plot.maxGap(),
                        sellLineRgb, 0.0f, Math.max(1.7f, gs * 0.72f), Math.max(2, gs));
            }
            NativeChartGfx.drawSmoothSeries(g, iL, iT, Wp, Hp, iB, plot.primary(), plot.maxGap(),
                    buyLineRgb, 0.0f, Math.max(1.9f, gs * 0.80f), Math.max(2, gs));
            if (hovered != null) {
                double xf = (double) (hovered.epochSec() - plot.fromSec()) / Math.max(1L, plot.toSec() - plot.fromSec());
                int hx = iL + (int) Math.round(Math.max(0.0, Math.min(1.0, xf)) * Wp);
                g.fill(hx, T0, hx + 1, B0, crossCol);
            }
        });

        int axisInk = McGuiChrome.mutedInk(dark);
        for (BazaarHistoryModel.YLabel yl : plot.yLabels()) {
            int y = inTop + (int) Math.round(yl.y() * inH);
            int lw = Math.round(this.font.width(yl.text()) * 0.85f);
            McGuiChrome.drawScaledText(g, this.font, yl.text(), plotLeft - 5 - lw, y - 3, 0.85f, axisInk, dark);
        }
        for (int i = 0; i < xc; i++) {
            String lbl = plot.xLabels().get(i);
            int lw = Math.round(this.font.width(lbl) * 0.85f);
            int x = inLeft + (int) Math.round((double) i / Math.max(1, xc - 1) * inW) - lw / 2;
            int lx = Math.max(plotLeft, Math.min(plotRight - lw, x));
            McGuiChrome.drawScaledText(g, this.font, lbl, lx, plotBottom + 4, 0.85f, axisInk, dark);
        }
        McGuiChrome.drawScaledText(g, this.font, "Buy", plotRight - 40, plotTop + 2, 0.82f, McGuiChrome.statAqua(dark), dark);
        McGuiChrome.drawScaledText(g, this.font, "Sell", plotRight - 18, plotTop + 2, 0.82f, McGuiChrome.statGold(dark), dark);
        if (plot.clippedPeak() > 0.0) {
            String pk = "Spikes capped (peak " + BazaarHistoryModel.shortNum(plot.clippedPeak()) + ")";
            McGuiChrome.drawScaledText(g, this.font, pk, plotLeft + 4, plotTop + 2, 0.74f, McGuiChrome.statSub(dark), dark);
        }

        if (hovered != null) {
            List<FormattedCharSequence> tip = new ArrayList<>();
            tip.add(Component.literal(tipTime.format(Instant.ofEpochSecond(hovered.epochSec())))
                    .withStyle(ChatFormatting.WHITE).getVisualOrderText());
            double v1 = hovered.value(metric);
            tip.add(Component.literal(metric.label + ": " + BazaarHistoryModel.shortNum(v1))
                    .withStyle(ChatFormatting.AQUA).getVisualOrderText());
            BazaarHistoryModel.Metric other = metric.counterpart();
            double v2 = hovered.value(other);
            tip.add(Component.literal(other.label + ": " + BazaarHistoryModel.shortNum(v2))
                    .withStyle(ChatFormatting.GOLD).getVisualOrderText());
            if (!metric.volume && v1 > 0.0 && v2 > 0.0) {
                double net = HypixelFees.bazaarNetSpread(v1, v2);
                double netPct = net * 100.0 / v2;
                double gross = v1 - v2;
                tip.add(Component.literal(String.format(Locale.ROOT, "Net (1.25%% tax): %s%s (%s%.1f%%)",
                                net >= 0.0 ? "+" : "", BazaarHistoryModel.shortNum(net),
                                netPct > 0.05 ? "+" : "", netPct))
                        .withStyle(net > 0.0 ? ChatFormatting.GREEN : ChatFormatting.RED).getVisualOrderText());
                tip.add(Component.literal("Gross spread: " + BazaarHistoryModel.shortNum(gross))
                        .withStyle(ChatFormatting.DARK_GRAY).getVisualOrderText());
            }
            g.setTooltipForNextFrame(tip, mouseX, mouseY);
        }
    }

    private void drawOrderBook(GuiGraphicsExtractor g, int x, int y, int w, int h, BazaarHistoryModel.Book book, boolean dark) {
        long maxAmt = 1L;
        for (BazaarHistoryModel.BookLevel l : book.offers()) {
            maxAmt = Math.max(maxAmt, l.amount());
        }
        for (BazaarHistoryModel.BookLevel l : book.orders()) {
            maxAmt = Math.max(maxAmt, l.amount());
        }
        int maxRows = Math.max(2, Math.min(5, (h - 24) / 22));
        int oy = y;
        McGuiChrome.drawScaledText(g, this.font, "SELL OFFERS", x, oy, 0.80f, McGuiChrome.statGold(dark), dark);
        oy += 10;
        oy = drawBookSide(g, x, oy, w, book.offers(), maxRows, maxAmt,
                dark ? 0x22FFAA00 : 0x33B86700, dark ? 0xFFFFCC55 : 0xFF7D4600, dark);
        oy += 5;
        McGuiChrome.drawScaledText(g, this.font, "BUY ORDERS", x, oy, 0.80f, McGuiChrome.statAqua(dark), dark);
        oy += 10;
        drawBookSide(g, x, oy, w, book.orders(), maxRows, maxAmt,
                dark ? 0x2255FFFF : 0x2E027690, dark ? 0xFF7DF9FF : 0xFF005C70, dark);
    }

    private int drawBookSide(GuiGraphicsExtractor g, int x, int y, int w,
                             List<BazaarHistoryModel.BookLevel> levels, int maxRows, long maxAmt,
                             int barCol, int priceCol, boolean dark) {
        int count = Math.min(maxRows, levels.size());
        int amtCol = dark ? 0xFF8B92A0 : 0xFF3E3E3E;
        for (int i = 0; i < count; i++) {
            BazaarHistoryModel.BookLevel l = levels.get(i);
            int bw = Math.max(4, (int) Math.round((double) l.amount() / maxAmt * w));
            g.fill(x, y, x + bw, y + 9, barCol);
            String ps = BazaarHistoryModel.shortNum(l.price());
            String as = BazaarHistoryModel.shortNum(l.amount());
            McGuiChrome.drawScaledText(g, this.font, ps, x + 2, y + 1, 0.85f, priceCol, dark);
            int aw = Math.round(this.font.width(as) * 0.85f);
            McGuiChrome.drawScaledText(g, this.font, as, x + w - aw - 2, y + 1, 0.85f, amtCol, dark);
            y += 11;
        }
        return y;
    }

    private String ellipsize(String s, int maxPx) {
        if (s == null || maxPx <= 8) {
            return "";
        }
        if (this.font.width(s) <= maxPx) {
            return s;
        }
        String out = s;
        while (out.length() > 1 && this.font.width(out + "..") > maxPx) {
            out = out.substring(0, out.length() - 1);
        }
        return out + "..";
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0 && mx >= plotLeft && mx <= plotRight && my >= plotTop && my <= plotBottom) {
            int next = scrollY > 0 ? Math.min(8, zoom * 2) : Math.max(1, zoom / 2);
            if (next != zoom) {
                zoom = next;
                rebuildPlot();
            }
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        double mx = e.x();
        double my = e.y();
        if (mx < cardX || mx > cardX + cardW || my < cardY - TAB_H || my > cardY + cardH) {
            onClose();
            return true;
        }
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (h.contains(mx, my)) {
                    h.action().run();
                    return true;
                }
            }
        } else if (e.button() == InputConstants.MOUSE_BUTTON_RIGHT && mx >= plotLeft && mx <= plotRight && my >= plotTop && my <= plotBottom) {
            zoom = zoom >= 8 ? 1 : zoom * 2;
            rebuildPlot();
            return true;
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (this.minecraft != null && this.minecraft.options != null
                && this.minecraft.options.keyInventory.matches(e)) {
            onClose();
            return true;
        }
        if (SkyAhMod.GRAPH_KEY != null && !SkyAhMod.GRAPH_KEY.isUnbound() && SkyAhMod.GRAPH_KEY.matches(e)) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void onClose() {
        Minecraft mc = this.minecraft;
        if (mc != null && parent != null && mc.player != null && mc.player.containerMenu == parent.getMenu()) {
            mc.setScreenAndShow(parent);
            return;
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
