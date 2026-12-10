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
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AhHistoryScreen extends Screen {
    private static final int TAB_H = 19;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BACKDROP = 0x80060709;
    private static final int PLOT_CANVAS = McGuiChrome.MONITOR_BG;
    private static final int ACCENT_AQUA = 0xFF55FFFF;
    private static final int ACCENT_GOLD = 0xFFFFAA00;
    private static final int ACCENT_GREEN = 0xFF55FF55;
    private static final int ACCENT_RED = 0xFFFF5555;
    private static final int TEXT_MUTED = 0xFF7D8594;
    private static final int TEXT_DIM = 0xFF6B7280;
    private static final int TEXT_SOFT = 0xFF9CA3AF;
    private static final int MAX_COOLDOWN_RETRIES = 2;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Screen parent;
    private final AbstractContainerMenu parentMenu;
    private final ItemDetailClient.ItemQuery query;
    private final String itemId;
    private final String displayName;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DateTimeFormatter tipTimeHour = DateTimeFormatter.ofPattern("MMM d HH:mm").withZone(zone);
    private final DateTimeFormatter tipTimeDay = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(zone);

    private String rangeCode = "1w";
    private String mode = "engine";
    private boolean showingActive = false;
    private int zoom = 1;
    private List<ItemDetailClient.Chip> knownChips = List.of();

    private ItemDetailClient.DetailResult detail;
    private AhHistoryModel.DetailPlot detailPlot;
    private AhHistoryModel.History staticHistory;
    private AhHistoryModel.Plot staticPlot;
    private boolean usingStaticFallback = false;
    private boolean rateLimited = false;
    private String status = "Loading comps...";
    private int revision = 0;
    private long wsPendingSinceMs = 0L;

    private long pendingSendAtMs = 0L;
    private boolean pendingSendForce = false;
    private int cooldownRetries = 0;

    private final Map<String, List<FormattedCharSequence>> parsedLoreFull = new HashMap<>();
    private String scrolledLoreAid = null;
    private int loreScroll = 0;
    private boolean hoveredLoreScrollable = false;
    private int hoveredLoreMaxScroll = 0;
    private int activeScroll = 0;
    private int activeMaxScroll = 0;

    private final List<Hit> hits = new ArrayList<>();
    private int cardX, cardY, cardW, cardH;
    private int plotLeft, plotTop, plotRight, plotBottom;

    public AhHistoryScreen(AbstractContainerScreen<?> parent, String itemId, String displayName) {
        this(parent, parent == null ? null : parent.getMenu(),
                new ItemDetailClient.ItemQuery(itemId, displayName, null, null, null, null));
    }

    public AhHistoryScreen(Screen parent, AbstractContainerMenu parentMenu, String itemId, String displayName) {
        this(parent, parentMenu, new ItemDetailClient.ItemQuery(itemId, displayName, null, null, null, null));
    }

    AhHistoryScreen(Screen parent, AbstractContainerMenu parentMenu, ItemDetailClient.ItemQuery query) {
        super(Component.literal(query != null && query.displayName() != null ? query.displayName() : "AH History"));
        this.parent = parent;
        this.parentMenu = parentMenu;
        this.query = query != null ? query : new ItemDetailClient.ItemQuery("", "Item", null, null, null, null);
        this.itemId = this.query.eaId() == null ? "" : this.query.eaId().toUpperCase(Locale.ROOT);
        this.displayName = this.query.displayName() == null || this.query.displayName().isBlank()
                ? this.itemId : this.query.displayName();
        this.mode = this.query.hasBuildContext() ? "engine" : "base";
    }

    @Override
    protected void init() {
        computeLayout();
        parsedLoreFull.clear();
        loreScroll = 0;
        activeScroll = 0;
        activeMaxScroll = 0;
        if (detail == null && staticHistory == null) {
            loadCurrent(false);
        } else {
            rebuildPlots();
        }
    }

    private void computeLayout() {
        cardW = Math.min(416, Math.max(308, this.width - 36));
        cardH = Math.min(238, Math.max(196, this.height - 46));
        cardX = (this.width - cardW) / 2;
        cardY = Math.max(TAB_H + 6, (this.height - cardH + TAB_H) / 2);
    }

    private static boolean darkMode() {
        return SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.darkChartGui;
    }

    private void loadCurrent(boolean force) {
        int req = ++revision;
        rateLimited = false;
        usingStaticFallback = false;
        cooldownRetries = 0;
        pendingSendAtMs = 0L;
        pendingSendForce = force;
        status = "engine".equals(mode) ? "Loading comp sales..." : "Loading base history...";

        long waitMs = ItemDetailClient.pacingDelayMs(query, mode, rangeCode, Map.of(), force);
        if (waitMs > 0L) {
            wsPendingSinceMs = 0L;
            pendingSendAtMs = System.currentTimeMillis() + waitMs + 30L;
            return;
        }
        sendDetailNow(req, force);
    }

    private void sendDetailNow(int req, boolean force) {
        pendingSendAtMs = 0L;
        wsPendingSinceMs = System.currentTimeMillis();
        boolean sent = ItemDetailClient.requestDetail(query, mode, rangeCode, Map.of(), force, res -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return;
            }
            mc.execute(() -> {
                if (req != revision || McCompat.screen(mc) != this) {
                    return;
                }
                wsPendingSinceMs = 0L;
                if (res.ok()) {
                    detail = res;
                    if (!res.chips().isEmpty()) {
                        knownChips = res.chips();
                    }
                    if (showingActive && !res.activeList().isEmpty()) {
                        activeScroll = 0;
                        prefetchActiveLore(res.activeList(), 0);
                    }
                    rateLimited = false;
                    usingStaticFallback = false;
                    rebuildPlots();
                    if (detailPlot == null) {
                        status = "No recorded sales for this build / range.";
                    }
                } else if ("cooldown".equals(res.error()) && cooldownRetries < MAX_COOLDOWN_RETRIES) {
                    cooldownRetries++;
                    long retry = Math.max(150L, Math.min(10_000L, res.retryMs() > 0L ? res.retryMs() : 1_000L));
                    ItemDetailClient.noteCooldown(retry);
                    status = "engine".equals(mode) ? "Loading comp sales..." : "Loading base history...";
                    pendingSendAtMs = System.currentTimeMillis() + retry + 40L;
                    pendingSendForce = force;
                } else if ("rate_limit".equals(res.error())) {
                    rateLimited = true;
                    showingActive = false;
                    status = "Detailed check cooldown reached.";
                    detailPlot = null;
                } else {
                    loadStaticFallback(req, force);
                }
            });
        });

        if (!sent) {
            loadStaticFallback(req, force);
        }
    }

    private void loadStaticFallback(int req, boolean force) {
        wsPendingSinceMs = 0L;
        pendingSendAtMs = 0L;
        usingStaticFallback = true;
        showingActive = false;
        rateLimited = false;
        AhHistoryModel.Range r = staticRange();
        if (!force) {
            AhHistoryModel.History cached = AhHistoryFetcher.cached(itemId, r.res);
            if (cached != null && !cached.rows().isEmpty()) {
                staticHistory = cached;
                rebuildPlots();
                return;
            }
        }
        status = "Loading base history...";
        AhHistoryFetcher.load(itemId, r.res).whenComplete((h, err) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return;
            }
            mc.execute(() -> {
                if (req != revision || McCompat.screen(mc) != this) {
                    return;
                }
                if (err != null || h == null || h.rows().isEmpty()) {
                    status = "No AH history available for " + itemId;
                    staticPlot = null;
                    return;
                }
                staticHistory = h;
                rebuildPlots();
                if (staticPlot == null) {
                    status = "No data points for this range.";
                }
            });
        });
    }

    private AhHistoryModel.Range staticRange() {
        return switch (rangeCode) {
            case "1d" -> AhHistoryModel.Range.DAY;
            case "1m" -> AhHistoryModel.Range.MONTH;
            case "all" -> AhHistoryModel.Range.ALL;
            default -> AhHistoryModel.Range.WEEK;
        };
    }

    private String effectiveMode() {
        if (usingStaticFallback) {
            return "base";
        }
        if (detail != null && detail.ok() && detail.mode() != null && !detail.mode().isBlank()) {
            return detail.mode();
        }
        return mode;
    }

    private boolean isUnitBaseRef(String effMode) {
        return "base".equals(effMode) && query.stackCount() > 1
                && query.listedPrice() != null && query.listedPrice() > 0L;
    }

    private void rebuildPlots() {
        int ticks = Math.max(2, Math.min(5, (cardW - 90) / 86 + 1));
        String effMode = effectiveMode();
        Long refPrice = effectiveRefPrice(effMode);
        if (!usingStaticFallback && detail != null && detail.ok()) {
            detailPlot = AhHistoryModel.buildDetailPlot(detail, zoom, refPrice, ticks, zone);
        } else {
            detailPlot = null;
        }
        if (usingStaticFallback && staticHistory != null) {
            staticPlot = AhHistoryModel.buildPlot(staticHistory, staticRange(),
                    AhHistoryModel.Metric.MEDIAN, zoom, false, ticks, zone);
        } else {
            staticPlot = null;
        }
    }

    private Long effectiveRefPrice(String effMode) {
        if (query.listedPrice() != null && query.listedPrice() > 0L) {
            if ("base".equals(effMode) && query.stackCount() > 1) {
                return Math.max(1L, Math.round((double) query.listedPrice() / query.stackCount()));
            }
            return query.listedPrice();
        }
        if (query.localValue() != null && query.localValue() > 0L) {
            return query.localValue();
        }
        return null;
    }

    private long currentFairPrice() {
        if (!usingStaticFallback && detail != null && detail.ok()) {
            if (detail.estimate() != null && detail.estimate().fair() > 0L) {
                return detail.estimate().fair();
            }
            if (detail.summary() != null && detail.summary().avgPrice() > 0L) {
                return detail.summary().avgPrice();
            }
        }
        PriceCache.AhStats ah = PriceCache.ah(itemId);
        return ah != null && ah.dayMedian() != null ? ah.dayMedian() : 0L;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        long nowMs = System.currentTimeMillis();
        if (pendingSendAtMs > 0L && nowMs >= pendingSendAtMs) {
            sendDetailNow(revision, pendingSendForce);
        } else if (wsPendingSinceMs > 0L && nowMs - wsPendingSinceMs > 4_500L) {
            loadStaticFallback(revision, false);
        }
        computeLayout();
        hits.clear();
        hoveredLoreScrollable = false;
        hoveredLoreMaxScroll = 0;

        int gs = McCompat.guiScale(Minecraft.getInstance());
        boolean dark = darkMode();
        String effMode = effectiveMode();
        boolean isEngine = !usingStaticFallback && "engine".equals(effMode);
        boolean isFiltered = !usingStaticFallback && "filter".equals(effMode);
        boolean isMatchedMode = isEngine || isFiltered;

        List<ItemDetailClient.ActiveListing> activeList = (!usingStaticFallback && detail != null && detail.ok())
                ? detail.activeList() : List.of();
        int totalActiveCount = (!usingStaticFallback && detail != null && detail.ok() && detail.summary() != null)
                ? Math.max(detail.summary().active(), activeList.size()) : activeList.size();
        boolean showActiveTab = !usingStaticFallback && detail != null && detail.ok();

        List<String> tabLabels = new ArrayList<>(3);
        List<Boolean> tabAct = new ArrayList<>(3);
        List<Boolean> tabDis = new ArrayList<>(3);
        List<Runnable> tabActs = new ArrayList<>(3);
        if (query.hasBuildContext()) {
            boolean compsFellBack = "engine".equals(mode) && !usingStaticFallback
                    && detail != null && detail.ok() && "base".equals(detail.mode());
            tabLabels.add("Comps");
            tabAct.add(!showingActive && isMatchedMode);
            tabDis.add(compsFellBack);
            tabActs.add(compsFellBack ? null : () -> {
                showingActive = false;
                if (!"engine".equals(mode) || usingStaticFallback) {
                    mode = "engine";
                    zoom = 1;
                    loadCurrent(false);
                }
            });
            tabLabels.add("Base");
            tabAct.add(!showingActive && !isMatchedMode);
            tabDis.add(false);
            tabActs.add(() -> {
                showingActive = false;
                if (!"base".equals(effMode) && !usingStaticFallback) {
                    mode = "base";
                    zoom = 1;
                    loadCurrent(false);
                }
            });
        } else {
            tabLabels.add("Chart");
            tabAct.add(!showingActive);
            tabDis.add(false);
            tabActs.add(() -> showingActive = false);
        }
        if (showActiveTab) {
            tabLabels.add("Live (" + formatCompactCount(totalActiveCount) + ")");
            tabAct.add(showingActive);
            tabDis.add(false);
            tabActs.add(() -> {
                showingActive = true;
                activeScroll = 0;
                prefetchActiveLore(activeList, 0);
            });
        }

        int[] tabXs = new int[tabLabels.size()];
        int[] tabWs = new int[tabLabels.size()];
        int txCur = cardX + 6;
        int tabY = cardY - TAB_H;
        for (int i = 0; i < tabLabels.size(); i++) {
            tabXs[i] = txCur;
            tabWs[i] = this.font.width(tabLabels.get(i)) + 14;
            txCur += tabWs[i] + 2;
        }

        g.fill(0, 0, this.width, this.height, BACKDROP);
        for (int i = 0; i < tabLabels.size(); i++) {
            if (!tabAct.get(i)) {
                boolean hov = !tabDis.get(i) && mouseX >= tabXs[i] && mouseX < tabXs[i] + tabWs[i]
                        && mouseY >= tabY && mouseY < cardY;
                McGuiChrome.drawTopTab(g, this.font, tabXs[i], tabY, tabWs[i], TAB_H,
                        tabLabels.get(i), false, hov, tabDis.get(i), dark);
            }
        }
        McGuiChrome.drawPanel(g, cardX, cardY, cardW, cardH, dark);
        for (int i = 0; i < tabLabels.size(); i++) {
            if (tabAct.get(i)) {
                McGuiChrome.drawTopTab(g, this.font, tabXs[i], tabY, tabWs[i], TAB_H,
                        tabLabels.get(i), true, false, false, dark);
            }
            if (!tabDis.get(i) && tabActs.get(i) != null) {
                hits.add(new Hit(tabXs[i], tabY, tabWs[i], TAB_H, tabActs.get(i)));
            }
        }

        int padX = 8;
        int topY = cardY + 7;

        int rx = cardX + cardW - padX;
        int btnH = 15;
        int btnY = topY + 1;

        int closeW = 15;
        int closeX = rx - closeW;
        boolean closeHov = mouseX >= closeX && mouseX < closeX + closeW && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, closeX, btnY, closeW, btnH, "x", false, closeHov, ACCENT_RED, dark);
        hits.add(new Hit(closeX, btnY, closeW, btnH, this::onClose));
        rx = closeX - 2;

        int themeW = 15;
        int themeX = rx - themeW;
        boolean themeHov = mouseX >= themeX && mouseX < themeX + themeW && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, themeX, btnY, themeW, btnH, dark ? "L" : "D", false, themeHov, ACCENT_GOLD, dark);
        hits.add(new Hit(themeX, btnY, themeW, btnH, () -> {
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

        String[][] rangeDefs = {{"1d", "24h"}, {"1w", "7d"}, {"1m", "30d"}, {"all", "All"}};
        int[] rWs = new int[rangeDefs.length];
        int rTot = 0;
        for (int i = 0; i < rangeDefs.length; i++) {
            rWs[i] = this.font.width(rangeDefs[i][1]) + 8;
            rTot += rWs[i] + (i > 0 ? 1 : 0);
        }
        int rX = rx - rTot;
        int curR = rX;
        for (int i = 0; i < rangeDefs.length; i++) {
            String code = rangeDefs[i][0];
            String lbl = rangeDefs[i][1];
            int rw = rWs[i];
            boolean act = !showingActive && code.equals(rangeCode);
            boolean hov = mouseX >= curR && mouseX < curR + rw && mouseY >= btnY && mouseY < btnY + btnH;
            McGuiChrome.drawButton(g, this.font, curR, btnY, rw, btnH, lbl, act, hov, ACCENT_GOLD, dark);
            hits.add(new Hit(curR, btnY, rw, btnH, () -> {
                showingActive = false;
                if (!code.equals(rangeCode)) {
                    rangeCode = code;
                    zoom = 1;
                    loadCurrent(false);
                }
            }));
            curR += rw + 1;
        }

        int slotX = cardX + padX;
        int titleX = slotX;
        ItemStack icon = query.iconStack();
        if (icon != null && !icon.isEmpty()) {
            McGuiChrome.drawSlot(g, slotX, topY, 18, 18,
                    dark ? McGuiChrome.ITEM_SLOT_BG_DARK : McGuiChrome.ITEM_SLOT_BG, dark);
            McCompat.drawItem(g, icon, slotX + 1, topY + 1);
            titleX += 22;
        }
        int maxTitleW = Math.max(40, rX - titleX - 6);
        String shownTitle = ellipsize(displayName, maxTitleW);
        McGuiChrome.drawText(g, this.font, shownTitle, titleX, topY + 1, dark ? ACCENT_GOLD : 0xFF202020, dark);
        String subLine = buildSubtitle(effMode);
        String shownSub = ellipsize(subLine, (int) (maxTitleW / 0.85f));
        McGuiChrome.drawScaledText(g, this.font, shownSub, titleX, topY + 11, 0.85f, McGuiChrome.mutedInk(dark), dark);

        int statsY = cardY + 29;
        drawStatsStrip(g, gs, cardX + padX, statsY, cardW - padX * 2, effMode, dark);

        int footerH = 19;
        plotTop = statsY + 23;
        plotBottom = cardY + cardH - footerH - 13;
        plotLeft = cardX + padX + 36;
        plotRight = cardX + cardW - padX - 2;

        if (rateLimited) {
            McGuiChrome.drawSlot(g, cardX + padX, plotTop - 1, cardW - padX * 2,
                    Math.max(60, plotBottom - plotTop + 2), McGuiChrome.monitorBg(dark), dark);
            drawRateLimitOverlay(g, gs, cardX + padX, plotTop, cardW - padX * 2,
                    Math.max(60, plotBottom - plotTop), mouseX, mouseY, dark);
        } else if (showingActive && showActiveTab) {
            drawActiveList(g, gs, cardX + padX, plotTop - 1, cardW - padX * 2,
                    Math.max(60, cardY + cardH - footerH - 3 - plotTop),
                    activeList, isMatchedMode, mouseX, mouseY, dark);
        } else if (detailPlot != null) {
            McGuiChrome.drawSlot(g, plotLeft - 1, plotTop - 1, (plotRight - plotLeft) + 2,
                    (plotBottom - plotTop) + 2, McGuiChrome.monitorBg(dark), dark);
            drawDetailChart(g, gs, mouseX, mouseY, dark);
        } else if (staticPlot != null) {
            McGuiChrome.drawSlot(g, plotLeft - 1, plotTop - 1, (plotRight - plotLeft) + 2,
                    (plotBottom - plotTop) + 2, McGuiChrome.monitorBg(dark), dark);
            drawStaticChart(g, gs, mouseX, mouseY, dark);
        } else {
            McGuiChrome.drawSlot(g, cardX + padX, plotTop - 1, cardW - padX * 2,
                    Math.max(60, plotBottom - plotTop + 2), McGuiChrome.monitorBg(dark), dark);
            int msgCol = McGuiChrome.mutedInk(dark);
            McGuiChrome.drawText(g, this.font, status,
                    cardX + (cardW - this.font.width(status)) / 2,
                    plotTop + Math.max(16, (plotBottom - plotTop) / 2 - 4), msgCol, dark);
        }

        drawFooter(g, gs, cardX + padX, cardY + cardH - footerH, cardW - padX * 2, mouseX, mouseY, dark);
    }

    private void prefetchActiveLore(List<ItemDetailClient.ActiveListing> list, int offset) {
        List<String> ids = new ArrayList<>(4);
        int start = Math.max(0, Math.min(offset, Math.max(0, list.size() - 1)));
        for (int i = start; i < list.size() && ids.size() < 4; i++) {
            ItemDetailClient.ActiveListing a = list.get(i);
            if (a.aid() != null && !a.aid().isEmpty()) {
                ids.add(a.aid());
            }
        }
        if (!ids.isEmpty()) {
            ItemDetailClient.requestLoreBatch(ids);
        }
    }

    private void drawActiveList(GuiGraphicsExtractor g, int gs, int x, int y, int w, int h,
                                List<ItemDetailClient.ActiveListing> list, boolean isMatchedMode,
                                int mouseX, int mouseY, boolean dark) {
        McGuiChrome.drawSlot(g, x, y, w, h, McGuiChrome.listBg(dark), dark);
        int ix = x + 4;
        int iy = y + 4;
        int iw = Math.max(40, w - 8);
        int ih = Math.max(40, h - 8);
        activeMaxScroll = 0;
        if (list.isEmpty()) {
            int cx = ix + iw / 2;
            int cy = iy + ih / 2 - 14;
            String msg = isMatchedMode
                    ? "No matching active BINs for this exact build right now."
                    : "No active BIN listings found for this item.";
            McGuiChrome.drawText(g, this.font, msg, cx - this.font.width(msg) / 2, cy,
                    McGuiChrome.mutedInk(dark), dark);
            if (isMatchedMode) {
                String btn = "View Base Active BINs";
                int bw = this.font.width(btn) + 14;
                drawActionBtn(g, cx - bw / 2, cy + 16, bw, 16, btn, ACCENT_GOLD, mouseX, mouseY, dark, () -> {
                    mode = "base";
                    showingActive = true;
                    activeScroll = 0;
                    zoom = 1;
                    loadCurrent(false);
                });
            }
            return;
        }
        long fair = currentFairPrice();
        long nowSec = System.currentTimeMillis() / 1000L;
        int listY = iy + 11;
        int rowGap = 2;
        int availH = Math.max(20, ih - 12);
        int rowH = 22;
        int visible = Math.max(1, (availH + rowGap) / (rowH + rowGap));
        if (list.size() <= visible) {
            rowH = Math.max(18, Math.min(24, (availH - rowGap * Math.max(0, list.size() - 1)) / Math.max(1, list.size())));
            visible = list.size();
        }
        activeMaxScroll = Math.max(0, list.size() - visible);
        if (activeScroll > activeMaxScroll) {
            activeScroll = activeMaxScroll;
        }
        if (activeScroll < 0) {
            activeScroll = 0;
        }
        boolean hasScroll = activeMaxScroll > 0;
        int rowW = hasScroll ? iw - 6 : iw;
        int shownFrom = activeScroll + 1;
        int shownTo = Math.min(list.size(), activeScroll + visible);
        String listHeader = hasScroll
                ? "Showing #" + shownFrom + "-" + shownTo + " of " + list.size()
                        + "  |  Scroll list  |  Shift+Scroll lore"
                : (isMatchedMode
                        ? "Comparable active BINs  |  Click to /viewauction  |  Scroll lore"
                        : "Cheapest base active BINs  |  Click to /viewauction  |  Scroll lore");
        McGuiChrome.drawScaledText(g, this.font, ellipsize(listHeader, (int) (iw / 0.82f)),
                ix + 2, iy, 0.82f, McGuiChrome.mutedInk(dark), dark);

        ItemDetailClient.ActiveListing hoveredRow = null;
        int hoveredIdx = -1;
        for (int rowIdx = 0; rowIdx < visible && activeScroll + rowIdx < list.size(); rowIdx++) {
            int i = activeScroll + rowIdx;
            ItemDetailClient.ActiveListing a = list.get(i);
            int ry = listY + rowIdx * (rowH + rowGap);
            boolean hov = mouseX >= ix && mouseX < ix + rowW && mouseY >= ry && mouseY < ry + rowH;
            if (hov) {
                hoveredRow = a;
                hoveredIdx = i;
            }
            int rowBg = dark
                    ? (hov ? 0xFF282C38 : (i % 2 == 0 ? 0xFF1E2027 : 0xFF1A1C22))
                    : (hov ? 0xFFD4D4D4 : (i % 2 == 0 ? 0xFFC5C5C5 : 0xFFBEBEBE));
            g.fill(ix, ry, ix + rowW, ry + rowH, rowBg);
            if (hov) {
                NativeChartGfx.frame(g, ix, ry, ix + rowW, ry + rowH, dark ? 0xCC55FFFF : 0xCC006478);
            }

            String rank = "#" + (i + 1);
            McGuiChrome.drawText(g, this.font, rank, ix + 4, ry + 3,
                    i == 0 ? McGuiChrome.statGold(dark) : McGuiChrome.statSub(dark), dark);
            String priceStr = FlipChat.fmt(a.price());
            String pctStr = "";
            int pctCol = McGuiChrome.mutedInk(dark);
            if (fair > 0L) {
                double pct = (a.price() - fair) * 100.0 / fair;
                pctStr = NativeChartGfx.formatSignedPct(pct);
                pctCol = pct <= -4.0 ? McGuiChrome.statGreen(dark)
                        : (pct >= 8.0 ? McGuiChrome.statRed(dark) : McGuiChrome.mutedInk(dark));
            }
            int rightReserve = this.font.width(priceStr) + (pctStr.isEmpty() ? 0 : this.font.width(pctStr) + 8) + 48;
            int nameX = ix + 24;
            int maxNameW = Math.max(50, rowW - (nameX - ix) - rightReserve);
            String rawName = a.name() != null && !a.name().isEmpty() ? a.name() : displayName;
            String plainName = AhSensor.plain(rawName);
            McGuiChrome.drawText(g, this.font, ellipsize(plainName, maxNameW),
                    nameX, ry + 2, dark ? ACCENT_GOLD : 0xFF1F1F1F, dark);

            if (rowH >= 20) {
                StringBuilder meta = new StringBuilder();
                if (a.reforge() != null && !a.reforge().isEmpty()) {
                    meta.append(capitalize(a.reforge()));
                }
                if (a.stars() > 0) {
                    if (!meta.isEmpty()) {
                        meta.append(" | ");
                    }
                    meta.append(a.stars()).append("*");
                }
                if (a.recomb()) {
                    if (!meta.isEmpty()) {
                        meta.append(" | ");
                    }
                    meta.append("Recomb");
                }
                if (a.startedAtSec() > 0L && nowSec > a.startedAtSec()) {
                    long age = nowSec - a.startedAtSec();
                    if (!meta.isEmpty()) {
                        meta.append(" | ");
                    }
                    meta.append(AhHistoryModel.formatSellTime(age)).append(" ago");
                }
                if (!meta.isEmpty()) {
                    McGuiChrome.drawScaledText(g, this.font,
                            ellipsize(meta.toString(), (int) (maxNameW / 0.80f)),
                            nameX, ry + 12, 0.80f, McGuiChrome.statSub(dark), dark);
                }
            }

            int rx = ix + rowW - 5;
            String actCue = hov ? "Open" : "/view";
            int cueW = Math.round(this.font.width(actCue) * 0.82f);
            rx -= cueW;
            McGuiChrome.drawScaledText(g, this.font, actCue,
                    rx, ry + (rowH - 7) / 2.0f, 0.82f, hov ? McGuiChrome.statAqua(dark) : McGuiChrome.statSub(dark), dark);
            rx -= 7;
            if (!pctStr.isEmpty()) {
                int pw = Math.round(this.font.width(pctStr) * 0.85f);
                rx -= pw;
                McGuiChrome.drawScaledText(g, this.font, pctStr,
                        rx, ry + (rowH - 7) / 2.0f, 0.85f, pctCol, dark);
                rx -= 6;
            }
            int priceW = this.font.width(priceStr);
            rx -= priceW;
            McGuiChrome.drawText(g, this.font, Component.literal(priceStr).withStyle(ChatFormatting.BOLD),
                    rx, ry + (rowH - 8) / 2, i == 0 ? McGuiChrome.statGold(dark) : McGuiChrome.statPrimary(dark), dark);

            String aid = a.aid();
            hits.add(new Hit(ix, ry, rowW, rowH, () -> openAuctionCommand(aid)));
        }

        if (hasScroll) {
            int sbX = ix + iw - 3;
            int sbTop = listY;
            int sbH = Math.max(20, availH);
            int thumbH = Math.max(14, Math.round((float) sbH * visible / list.size()));
            int thumbY = sbTop + Math.round((float) (sbH - thumbH) * activeScroll / activeMaxScroll);
            g.fill(sbX, sbTop, sbX + 3, sbTop + sbH, dark ? 0x24FFFFFF : 0x33333333);
            g.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, dark ? 0x88FFFFFF : 0xAA404040);
            int maxS = activeMaxScroll;
            hits.add(new Hit(sbX - 2, sbTop, 7, sbH, () -> {
                double frac = Math.max(0.0, Math.min(1.0, (double) (mouseY - sbTop - thumbH / 2) / Math.max(1, sbH - thumbH)));
                int next = Math.max(0, Math.min(maxS, (int) Math.round(frac * maxS)));
                if (next != activeScroll) {
                    activeScroll = next;
                    if (detail != null && detail.ok() && !detail.activeList().isEmpty()) {
                        prefetchActiveLore(detail.activeList(), activeScroll);
                    }
                }
            }));
        }

        if (hoveredRow != null) {
            List<String> batch = new ArrayList<>(4);
            batch.add(hoveredRow.aid());
            for (int r = 0; r < visible && batch.size() < 4; r++) {
                int idx = activeScroll + r;
                if (idx < list.size() && idx != hoveredIdx) {
                    batch.add(list.get(idx).aid());
                }
            }
            List<FormattedCharSequence> tip = new ArrayList<>();
            tip.add(Component.literal("Active BIN " + FlipChat.fmt(hoveredRow.price()))
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal("  Click to /viewauction").withStyle(ChatFormatting.AQUA))
                    .getVisualOrderText());
            appendSoldLore(tip, hoveredRow.aid(), batch);
            g.setTooltipForNextFrame(tip, mouseX, mouseY);
        }
    }

    private void openAuctionCommand(String aid) {
        if (aid == null || aid.isBlank()) {
            return;
        }
        String clean = aid.replace("-", "").trim();
        if (clean.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        pendingSendAtMs = 0L;
        revision++;
        mc.setScreenAndShow(null);
        ClientPacketListener conn = mc.getConnection();
        if (conn != null) {
            conn.sendCommand("viewauction " + clean);
        }
    }

    private String buildSubtitle(String effMode) {
        boolean isEngine = "engine".equals(effMode);
        boolean isFiltered = "filter".equals(effMode);
        if (showingActive) {
            if (isEngine) {
                return "Comparable live BIN listings (engine matched)";
            }
            if (isFiltered) {
                return "Filtered active BIN listings";
            }
            return "Cheapest active base BIN listings";
        }
        if ((isEngine || isFiltered) && !knownChips.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (ItemDetailClient.Chip c : knownChips) {
                if (!c.on()) {
                    continue;
                }
                if (!sb.isEmpty()) {
                    sb.append("  |  ");
                }
                sb.append(c.label());
            }
            if (!sb.isEmpty()) {
                if (isFiltered) {
                    sb.append("  |  No exact build comps");
                }
                return sb.toString();
            }
        }
        if (usingStaticFallback) {
            return "Base market history (api.skyah.net)";
        }
        if ("engine".equals(mode) && detail != null && detail.ok() && "base".equals(detail.mode())) {
            return "No exact build comps  |  Base market";
        }
        if (isFiltered) {
            return "Filtered comparable sales";
        }
        return isEngine ? "Matched comp sales" : "All sales (unfiltered base market)";
    }

    private void drawStatsStrip(GuiGraphicsExtractor g, int gs, int x, int y, int w, String effMode, boolean dark) {
        McGuiChrome.drawSlot(g, x, y, w, 17, McGuiChrome.stripBg(dark), dark);
        boolean isEngine = "engine".equals(effMode);
        boolean isFiltered = "filter".equals(effMode);
        boolean isMatchedMode = isEngine || isFiltered;
        PriceCache.Lbin cachedLb = PriceCache.lbin(itemId);
        PriceCache.AhStats cachedAh = PriceCache.ah(itemId);

        long fair = 0L;
        String fairLbl = isEngine ? "Fair " : "Base ";
        String fairSub = "";
        if (!usingStaticFallback && detail != null && detail.ok()) {
            if (detail.estimate() != null && detail.estimate().fair() > 0L) {
                fair = detail.estimate().fair();
                fairLbl = "Fair ";
                fairSub = " (" + detail.estimate().n() + ")";
            } else if (detail.summary() != null && detail.summary().avgPrice() > 0L) {
                fair = detail.summary().avgPrice();
                fairLbl = isFiltered ? "Avg " : "Base ";
                fairSub = " (" + formatCompactCount(detail.summary().totalSales()) + ")";
            }
        } else if (cachedAh != null && cachedAh.dayMedian() != null && cachedAh.dayMedian() > 0L) {
            fair = cachedAh.dayMedian();
            fairLbl = "24h ";
            fairSub = cachedAh.daySales() > 0 ? " (" + formatCompactCount(cachedAh.daySales()) + "/d)" : "";
        }

        Long lbin = null;
        int active = 0;
        if (!usingStaticFallback && detail != null && detail.ok() && detail.summary() != null) {
            lbin = detail.summary().lbin();
            active = detail.summary().active();
        }
        if (lbin == null && !isMatchedMode) {
            lbin = PriceCache.resolveLowestBin(cachedLb, cachedAh);
            if (active <= 0) {
                active = cachedLb != null ? cachedLb.listings() : (cachedAh != null ? cachedAh.listings() : 0);
            }
        }
        String lbinSub = active > 0 ? " (" + formatCompactCount(active) + ")" : "";

        Long sellS = null;
        if (!usingStaticFallback && detail != null && detail.ok()) {
            if (detail.estimate() != null) {
                sellS = detail.estimate().sellTimeSec();
            }
            if (sellS == null && detail.summary() != null) {
                sellS = detail.summary().sellTimeP70();
            }
        }
        String sellVal = sellS != null && sellS > 0L ? "~" + AhHistoryModel.formatSellTime(sellS) : "-";

        Long ref = effectiveRefPrice(effMode);
        String refLbl = isUnitBaseRef(effMode) ? "1x " : (query.listedPrice() != null ? "This " : "Est ");
        String refVal = ref != null && ref > 0L ? FlipChat.fmt(ref) : "-";
        String refPct = "";
        int refPctCol = McGuiChrome.statSub(dark);
        if (ref != null && ref > 0L && fair > 0L) {
            double pct = (ref - fair) * 100.0 / fair;
            refPct = " " + NativeChartGfx.formatSignedPct(pct);
            refPctCol = pct <= -4.0 ? McGuiChrome.statGreen(dark)
                    : (pct >= 8.0 ? McGuiChrome.statRed(dark) : McGuiChrome.statSub(dark));
        }

        int colW = Math.max(56, (w - 8) / 4);
        int ty = y + 5;
        int bx = x + 5;
        drawStripCell(g, bx, ty, colW - 4, false, dark,
                Component.literal(fairLbl).withColor(McGuiChrome.statLabel(dark))
                        .append(Component.literal(fair > 0L ? FlipChat.fmt(fair) : "-")
                                .withStyle(ChatFormatting.BOLD).withColor(McGuiChrome.statPrimary(dark)))
                        .append(Component.literal(fairSub).withColor(McGuiChrome.statSub(dark))));
        drawStripCell(g, bx + colW, ty, colW - 4, true, dark,
                Component.literal("LBIN ").withColor(McGuiChrome.statLabel(dark))
                        .append(Component.literal(lbin != null && lbin > 0L ? FlipChat.fmt(lbin) : "-")
                                .withColor(McGuiChrome.statGold(dark)))
                        .append(Component.literal(lbinSub).withColor(McGuiChrome.statSub(dark))));
        drawStripCell(g, bx + colW * 2, ty, colW - 4, true, dark,
                Component.literal("Sell ").withColor(McGuiChrome.statLabel(dark))
                        .append(Component.literal(sellVal).withColor(McGuiChrome.statPrimary(dark))));
        drawStripCell(g, bx + colW * 3, ty, w - 10 - colW * 3, true, dark,
                Component.literal(refLbl).withColor(McGuiChrome.statLabel(dark))
                        .append(Component.literal(refVal).withColor(McGuiChrome.statAqua(dark)))
                        .append(Component.literal(refPct).withColor(refPctCol)));
    }

    private void drawStripCell(GuiGraphicsExtractor g, int x, int y, int maxW, boolean sep, boolean dark, Component text) {
        if (sep) {
            g.fill(x - 4, y - 2, x - 3, y + 9, McGuiChrome.stripSep(dark));
        }
        int tw = this.font.width(text);
        if (tw <= maxW || maxW < 24) {
            McGuiChrome.drawText(g, this.font, text, x, y, McGuiChrome.statPrimary(dark), dark);
        } else {
            float sc = Math.max(0.75f, (float) maxW / tw);
            McGuiChrome.drawScaledText(g, this.font, text, x, y + (1.0f - sc) * 4.0f, sc, McGuiChrome.statPrimary(dark), dark);
        }
    }

    private static String formatCompactCount(int n) {
        if (n >= 10_000) {
            return (n / 1_000) + "k";
        }
        if (n >= 1_000) {
            double k = n / 1_000.0;
            return String.format(Locale.ROOT, "%.1fk", k).replace(".0k", "k");
        }
        return Integer.toString(n);
    }

    private void drawDetailChart(GuiGraphicsExtractor g, int gs, int mouseX, int mouseY, boolean dark) {
        int pad = 5;
        int inLeft = plotLeft + pad;
        int inRight = plotRight - pad;
        int inTop = plotTop + pad;
        int inBottom = plotBottom - pad;
        int inW = inRight - inLeft;
        int inH = inBottom - inTop;
        if (inW < 16 || inH < 16) {
            return;
        }
        AhHistoryModel.DetailPlot p = detailPlot;

        boolean inPlot = mouseX >= plotLeft - 4 && mouseX <= plotRight + 4
                && mouseY >= plotTop - 4 && mouseY <= plotBottom + 4;
        AhHistoryModel.SampleDot hoveredDot = inPlot
                ? p.nearestDot(mouseX, mouseY, inLeft, inTop, inW, inH, 12.0) : null;
        ItemDetailClient.Bucket hoveredBucket = (hoveredDot == null && mouseX >= plotLeft && mouseX <= plotRight
                && mouseY >= plotTop && mouseY <= plotBottom)
                ? p.nearestBucket((double) (mouseX - inLeft) / inW)
                : null;

        int xc = p.xLabels().size();
        int canvasBg = McGuiChrome.monitorBg(dark);
        int bandFill = McGuiChrome.bandFill(dark);
        int bandBorder = McGuiChrome.bandBorder(dark);
        int gridHCol = McGuiChrome.gridH(dark);
        int gridVCol = McGuiChrome.gridV(dark);
        int axisCol = McGuiChrome.axisLine(dark);
        int trendRgb = McGuiChrome.trendRgb(dark);
        int refCol = McGuiChrome.refLine(dark);
        int dotBorderCol = McGuiChrome.dotBorder(dark);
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

            if (p.q1Y() != null && p.q3Y() != null) {
                int y1 = iT + (int) Math.round(Math.min(p.q1Y(), p.q3Y()) * Hp);
                int y2 = iT + (int) Math.round(Math.max(p.q1Y(), p.q3Y()) * Hp);
                if (y2 > y1) {
                    g.fill(L, y1, Rt, y2, bandFill);
                    g.fill(L, y1, Rt, y1 + 1, bandBorder);
                    g.fill(L, y2, Rt, y2 + 1, bandBorder);
                }
            }

            for (BazaarHistoryModel.YLabel yl : p.yLabels()) {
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

            long span = Math.max(1L, p.toSec() - p.fromSec());
            if (p.line().size() >= 2) {
                NativeChartGfx.drawSmoothSeries(g, iL, iT, Wp, Hp, iB, p.line(), p.maxGap(),
                        trendRgb, 0.0f, Math.max(1.9f, gs * 0.80f), Math.max(2, gs));
            }

            if (p.refY() != null) {
                int ry = iT + (int) Math.round(p.refY() * Hp);
                NativeChartGfx.dashedHLine(g, L, Rt, ry, Math.max(4, 2 * gs), Math.max(4, 2 * gs), refCol);
            }

            int sqR = Math.max(2, Math.round(gs * 0.85f));
            int minX = L + sqR + 2;
            int maxX = Rt - sqR - 2;
            int minY = T0 + sqR + 2;
            int maxY = B0 - sqR - 2;
            for (AhHistoryModel.SampleDot d : p.dots()) {
                int cx = Math.max(minX, Math.min(maxX, iL + (int) Math.round(d.x() * Wp)));
                int cy = Math.max(minY, Math.min(maxY, iT + (int) Math.round(d.y() * Hp)));
                int rgb = McGuiChrome.dotRgb(d.sample().sellTimeSec(), dark);
                if (d == hoveredDot) {
                    NativeChartGfx.drawSquare(g, cx, cy, sqR + 2, rgb, 0.28f, 0);
                    NativeChartGfx.drawSquare(g, cx, cy, sqR + 1, dark ? 0xFFFFFF : 0x1A1A1A, 1.0f, dotBorderCol);
                    NativeChartGfx.drawSquare(g, cx, cy, Math.max(1, sqR), rgb, 1.0f, 0);
                } else {
                    NativeChartGfx.drawSquare(g, cx, cy, sqR, rgb, 0.94f, dotBorderCol);
                }
            }

            if (hoveredDot != null) {
                int sx = Math.max(L + 1, Math.min(Rt - 2, iL + (int) Math.round(hoveredDot.x() * Wp)));
                g.fill(sx, T0, sx + 1, B0, crossCol);
            } else if (hoveredBucket != null) {
                double xf = (double) (hoveredBucket.epochSec() - p.fromSec()) / span;
                double yf = Math.max(0.0, Math.min(1.0, 1.0 - (hoveredBucket.typical() - p.lo()) / Math.max(1e-6, p.hi() - p.lo())));
                int hx = Math.max(minX, Math.min(maxX, iL + (int) Math.round(xf * Wp)));
                int hy = Math.max(minY, Math.min(maxY, iT + (int) Math.round(yf * Hp)));
                g.fill(hx, T0, hx + 1, B0, crossCol);
                NativeChartGfx.drawSquare(g, hx, hy, sqR + 1, trendRgb, 1.0f, dotBorderCol);
            }
        });

        int axisInk = McGuiChrome.mutedInk(dark);
        for (BazaarHistoryModel.YLabel yl : p.yLabels()) {
            int y = inTop + (int) Math.round(yl.y() * inH);
            int lw = Math.round(this.font.width(yl.text()) * 0.85f);
            McGuiChrome.drawScaledText(g, this.font, yl.text(), plotLeft - 5 - lw, y - 3, 0.85f, axisInk, dark);
        }

        for (int i = 0; i < xc; i++) {
            String lbl = p.xLabels().get(i);
            int lw = Math.round(this.font.width(lbl) * 0.85f);
            int x = inLeft + (int) Math.round((double) i / Math.max(1, xc - 1) * inW) - lw / 2;
            int lx = Math.max(plotLeft, Math.min(plotRight - lw, x));
            McGuiChrome.drawScaledText(g, this.font, lbl, lx, plotBottom + 4, 0.85f, axisInk, dark);
        }

        if (p.dots().size() >= 3) {
            int lx = plotLeft + 5;
            int ly = plotTop + 3;
            int[] cols = {
                    McGuiChrome.dotRgb(1_000L, dark),
                    McGuiChrome.dotRgb(20_000L, dark),
                    McGuiChrome.dotRgb(80_000L, dark)
            };
            String[] lbls = {"<3h", "3-12h", ">12h"};
            int cur = lx;
            int legInk = dark ? TEXT_DIM : 0xFF504B40;
            for (int i = 0; i < cols.length; i++) {
                int cx0 = cur;
                int rgb0 = cols[i];
                NativeChartGfx.runNative(g, gs, () -> NativeChartGfx.drawSquare(
                        g, (cx0 + 2) * gs, Math.round((ly + 3.0f) * gs), Math.max(2, Math.round(gs * 0.65f)), rgb0, 0.92f, 0));
                McGuiChrome.drawScaledText(g, this.font, lbls[i], cur + 6, ly + 0.5f, 0.74f, legInk, dark);
                cur += 11 + Math.round(this.font.width(lbls[i]) * 0.74f);
            }
        }

        String effMode = effectiveMode();
        Long ref = effectiveRefPrice(effMode);
        if (p.refY() != null && ref != null) {
            int ry = inTop + (int) Math.round(p.refY() * inH);
            String prefix = isUnitBaseRef(effMode) ? "1x " : (query.listedPrice() != null ? "This " : "Est ");
            String tag = prefix + FlipChat.fmt(ref);
            int tw = Math.round(this.font.width(tag) * 0.82f) + 6;
            int ty = ry < plotTop + 14 ? Math.min(plotBottom - 10, ry + 3) : Math.max(plotTop + 1, ry - 10);
            g.fill(plotRight - tw - 1, ty, plotRight - 1, ty + 9, McGuiChrome.refTagBg(dark));
            McGuiChrome.drawScaledText(g, this.font, tag,
                    plotRight - tw + 2, ty + 1.5f, 0.82f, McGuiChrome.refTagInk(dark), dark);
        }

        if (zoom > 1) {
            String zt = zoom + "x (R-click reset)";
            int zw = Math.round(this.font.width(zt) * 0.82f) + 6;
            g.fill(plotRight - zw - 1, plotTop + 1, plotRight - 1, plotTop + 11,
                    dark ? 0xCC1F2125 : 0xDDD0CCC0);
            McGuiChrome.drawScaledText(g, this.font, zt,
                    plotRight - zw + 2, plotTop + 2.5f, 0.82f, dark ? TEXT_SOFT : 0xFF3A3730, dark);
        }

        if (hoveredDot != null) {
            renderSampleTooltip(g, p, hoveredDot, inW, inH, mouseX, mouseY);
        } else if (hoveredBucket != null) {
            renderBucketTooltip(g, p, hoveredBucket, mouseX, mouseY);
        }
    }

    private void drawStaticChart(GuiGraphicsExtractor g, int gs, int mouseX, int mouseY, boolean dark) {
        AhHistoryModel.Plot p = staticPlot;
        int pad = 5;
        int inLeft = plotLeft + pad;
        int inRight = plotRight - pad;
        int inTop = plotTop + pad;
        int inBottom = plotBottom - pad;
        int inW = inRight - inLeft;
        int inH = inBottom - inTop;
        if (inW < 16 || inH < 16) {
            return;
        }
        AhHistoryModel.Row hovered = (mouseX >= plotLeft && mouseX <= plotRight && mouseY >= plotTop && mouseY <= plotBottom)
                ? p.nearest((double) (mouseX - inLeft) / inW)
                : null;
        int xc = p.xLabels().size();
        int canvasBg = McGuiChrome.monitorBg(dark);
        int gridHCol = McGuiChrome.gridH(dark);
        int gridVCol = McGuiChrome.gridV(dark);
        int axisCol = McGuiChrome.axisLine(dark);
        int trendRgb = McGuiChrome.trendRgb(dark);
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
            for (BazaarHistoryModel.YLabel yl : p.yLabels()) {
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
            NativeChartGfx.drawSmoothSeries(g, iL, iT, Wp, Hp, iB, p.primary(), p.maxGap(),
                    trendRgb, 0.0f, Math.max(1.9f, gs * 0.80f), Math.max(2, gs));
            if (hovered != null) {
                double xf = (double) (hovered.epochSec() - p.fromSec()) / Math.max(1L, p.toSec() - p.fromSec());
                int hx = iL + (int) Math.round(Math.max(0.0, Math.min(1.0, xf)) * Wp);
                g.fill(hx, T0, hx + 1, B0, crossCol);
            }
        });

        int axisInk = McGuiChrome.mutedInk(dark);
        for (BazaarHistoryModel.YLabel yl : p.yLabels()) {
            int y = inTop + (int) Math.round(yl.y() * inH);
            int lw = Math.round(this.font.width(yl.text()) * 0.85f);
            McGuiChrome.drawScaledText(g, this.font, yl.text(), plotLeft - 5 - lw, y - 3, 0.85f, axisInk, dark);
        }
        for (int i = 0; i < xc; i++) {
            String lbl = p.xLabels().get(i);
            int lw = Math.round(this.font.width(lbl) * 0.85f);
            int x = inLeft + (int) Math.round((double) i / Math.max(1, xc - 1) * inW) - lw / 2;
            int lx = Math.max(plotLeft, Math.min(plotRight - lw, x));
            McGuiChrome.drawScaledText(g, this.font, lbl, lx, plotBottom + 4, 0.85f, axisInk, dark);
        }

        if (hovered != null) {
            DateTimeFormatter tf = "hour".equals(staticRange().res) ? tipTimeHour : tipTimeDay;
            List<FormattedCharSequence> tip = new ArrayList<>();
            tip.add(Component.literal(tf.format(Instant.ofEpochSecond(hovered.epochSec())))
                    .withStyle(ChatFormatting.WHITE).getVisualOrderText());
            if (hovered.p50() > 0L) {
                tip.add(Component.literal("Base Median: " + FlipChat.fmt(hovered.p50()))
                        .withStyle(ChatFormatting.GOLD).getVisualOrderText());
            }
            if (hovered.cleanP50() > 0L) {
                tip.add(Component.literal("Clean P50: " + FlipChat.fmt(hovered.cleanP50()))
                        .withStyle(ChatFormatting.AQUA).getVisualOrderText());
            }
            tip.add(Component.literal("Sales: " + hovered.sales()).withStyle(ChatFormatting.GRAY).getVisualOrderText());
            g.setTooltipForNextFrame(tip, mouseX, mouseY);
        }
    }

    private void renderSampleTooltip(GuiGraphicsExtractor g, AhHistoryModel.DetailPlot plot,
                                     AhHistoryModel.SampleDot hovered, int plotW, int plotH,
                                     int mouseX, int mouseY) {
        ItemDetailClient.Sample s = hovered.sample();
        List<FormattedCharSequence> tip = new ArrayList<>();
        DateTimeFormatter tf = "all".equals(rangeCode) ? tipTimeDay : tipTimeHour;
        long paid = s.rawPrice() > 0L ? s.rawPrice() : s.price();
        StringBuilder head = new StringBuilder("Sold ").append(FlipChat.fmt(paid));
        if (s.rawPrice() > 0L && s.rawPrice() != s.price()) {
            head.append(" (comp ").append(FlipChat.fmt(s.price())).append(')');
        }
        tip.add(Component.literal(head.toString()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("  " + tf.format(Instant.ofEpochSecond(s.epochSec())))
                        .withStyle(ChatFormatting.GRAY))
                .getVisualOrderText());
        StringBuilder meta = new StringBuilder();
        if (s.sellTimeSec() > 0L) {
            meta.append("Sold in ").append(AhHistoryModel.formatSellTime(s.sellTimeSec()));
        }
        if (s.reforge() != null && !s.reforge().isEmpty()) {
            if (!meta.isEmpty()) {
                meta.append("  |  ");
            }
            meta.append(s.reforge());
        }
        if (s.stars() > 0) {
            if (!meta.isEmpty()) {
                meta.append("  |  ");
            }
            meta.append(s.stars()).append("*");
        }
        if (!meta.isEmpty()) {
            tip.add(Component.literal(meta.toString()).withStyle(ChatFormatting.GRAY).getVisualOrderText());
        }
        List<String> batch = neighborDotAids(plot, hovered, plotW, plotH);
        appendSoldLore(tip, s.aid(), batch);
        g.setTooltipForNextFrame(tip, mouseX, mouseY);
    }

    private static List<String> neighborDotAids(AhHistoryModel.DetailPlot plot, AhHistoryModel.SampleDot target,
                                                int plotW, int plotH) {
        Set<String> out = new LinkedHashSet<>(4);
        String primary = target.sample().aid();
        if (primary != null && !primary.isEmpty()) {
            out.add(primary);
        }
        List<AhHistoryModel.SampleDot> others = new ArrayList<>();
        for (AhHistoryModel.SampleDot d : plot.dots()) {
            if (d != target && d.sample().aid() != null && !d.sample().aid().isEmpty()) {
                others.add(d);
            }
        }
        others.sort(Comparator.comparingDouble(d -> {
            double dx = (d.x() - target.x()) * plotW;
            double dy = (d.y() - target.y()) * plotH;
            return dx * dx + dy * dy;
        }));
        for (AhHistoryModel.SampleDot d : others) {
            out.add(d.sample().aid());
            if (out.size() >= 4) {
                break;
            }
        }
        return new ArrayList<>(out);
    }

    private void renderBucketTooltip(GuiGraphicsExtractor g, AhHistoryModel.DetailPlot plot,
                                     ItemDetailClient.Bucket b, int mouseX, int mouseY) {
        List<FormattedCharSequence> tip = new ArrayList<>();
        DateTimeFormatter tf = "all".equals(rangeCode) ? tipTimeDay : tipTimeHour;
        tip.add(Component.literal("Typical " + FlipChat.fmt(b.typical())).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("  " + tf.format(Instant.ofEpochSecond(b.epochSec())))
                        .withStyle(ChatFormatting.GRAY))
                .getVisualOrderText());
        StringBuilder meta = new StringBuilder();
        meta.append(b.count()).append(b.count() == 1 ? " sale" : " sales");
        if (b.count() > 1 && b.min() > 0L && b.max() > b.min()) {
            meta.append(" (").append(FlipChat.fmt(b.min())).append(" - ").append(FlipChat.fmt(b.max())).append(')');
        }
        if (b.sellTimeSec() > 0L) {
            meta.append("  |  ~").append(AhHistoryModel.formatSellTime(b.sellTimeSec()));
        }
        tip.add(Component.literal(meta.toString()).withStyle(ChatFormatting.GRAY).getVisualOrderText());
        List<String> batch = neighborBucketAids(plot, b);
        appendSoldLore(tip, b.aid(), batch);
        g.setTooltipForNextFrame(tip, mouseX, mouseY);
    }

    private static List<String> neighborBucketAids(AhHistoryModel.DetailPlot plot, ItemDetailClient.Bucket target) {
        Set<String> out = new LinkedHashSet<>(4);
        if (target.aid() != null && !target.aid().isEmpty()) {
            out.add(target.aid());
        }
        List<ItemDetailClient.Bucket> bs = plot.buckets();
        int idx = bs.indexOf(target);
        if (idx >= 0) {
            int[] offsets = {1, -1, 2, -2};
            for (int off : offsets) {
                int j = idx + off;
                if (j >= 0 && j < bs.size()) {
                    String aid = bs.get(j).aid();
                    if (aid != null && !aid.isEmpty()) {
                        out.add(aid);
                        if (out.size() >= 4) {
                            break;
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    private void appendSoldLore(List<FormattedCharSequence> tip, String aid, List<String> prefetchBatch) {
        if (aid == null || aid.isEmpty()) {
            return;
        }

        if (prefetchBatch != null && !prefetchBatch.isEmpty()) {
            ItemDetailClient.requestLoreBatch(prefetchBatch);
        }
        if (!aid.equals(scrolledLoreAid)) {
            scrolledLoreAid = aid;
            loreScroll = 0;
        }
        List<FormattedCharSequence> fullLines = parsedLoreFull.get(aid);
        if (fullLines == null) {
            ItemDetailClient.SoldLore lore = ItemDetailClient.cachedLore(aid);
            if (lore == null) {
                if (ItemDetailClient.isLoreMissing(aid)) {
                    tip.add(Component.literal("Lore unavailable (listing expired or unarchived)")
                            .withStyle(ChatFormatting.DARK_GRAY).getVisualOrderText());
                    return;
                }
                ItemDetailClient.requestLore(aid);
                tip.add(Component.literal("Loading item lore...").withStyle(ChatFormatting.DARK_GRAY)
                        .getVisualOrderText());
                return;
            }
            List<FormattedCharSequence> built = new ArrayList<>();
            if (lore.name() != null && !lore.name().isEmpty()) {
                built.add(parseStyledLegacy(lore.name()).getVisualOrderText());
            }
            for (String line : lore.lines()) {
                if (line == null || line.isEmpty()) {
                    if (!built.isEmpty()) {
                        built.add(Component.empty().getVisualOrderText());
                    }
                    continue;
                }
                built.add(parseStyledLegacy(line).getVisualOrderText());
            }
            fullLines = List.copyOf(built);
            if (parsedLoreFull.size() < 128) {
                parsedLoreFull.put(aid, fullLines);
            }
        }

        tip.add(Component.literal("------------------------").withStyle(ChatFormatting.DARK_GRAY)
                .getVisualOrderText());
        int maxTotal = Math.max(10, (this.height - 64) / 10);
        int headerCount = tip.size();
        int availBody = Math.max(5, maxTotal - headerCount);
        if (fullLines.size() <= availBody) {
            tip.addAll(fullLines);
            hoveredLoreScrollable = false;
            hoveredLoreMaxScroll = 0;
            return;
        }

        int viewBody = Math.max(4, availBody - 2);
        int maxScroll = Math.max(0, fullLines.size() - viewBody);
        if (loreScroll > maxScroll) {
            loreScroll = maxScroll;
        }
        if (loreScroll < 0) {
            loreScroll = 0;
        }
        hoveredLoreScrollable = true;
        hoveredLoreMaxScroll = maxScroll;

        boolean liveNeedsMod = showingActive && activeMaxScroll > 0;
        if (loreScroll > 0) {
            String upCue = liveNeedsMod
                    ? "^ Shift+Scroll / Up (" + loreScroll + " lines above)"
                    : "^ Scroll up (" + loreScroll + " lines above)";
            tip.add(Component.literal(upCue).withStyle(ChatFormatting.AQUA).getVisualOrderText());
        }
        int end = Math.min(fullLines.size(), loreScroll + viewBody);
        for (int i = loreScroll; i < end; i++) {
            tip.add(fullLines.get(i));
        }
        int below = fullLines.size() - end;
        if (below > 0) {
            String downCue = liveNeedsMod
                    ? "v Shift+Scroll / Down (" + below + " lines below)"
                    : "v Scroll wheel for more (" + below + " lines below)";
            tip.add(Component.literal(downCue).withStyle(ChatFormatting.AQUA).getVisualOrderText());
        }
    }

    private static Component parseStyledLegacy(String text) {
        MutableComponent root = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < text.length()) {
                ChatFormatting code = ChatFormatting.getByCode(Character.toLowerCase(text.charAt(i + 1)));
                if (code != null) {
                    if (!buf.isEmpty()) {
                        root.append(Component.literal(buf.toString()).setStyle(style));
                        buf.setLength(0);
                    }
                    if (code == ChatFormatting.RESET) {
                        style = Style.EMPTY;
                    } else if (code == ChatFormatting.BOLD || code == ChatFormatting.ITALIC
                            || code == ChatFormatting.UNDERLINE || code == ChatFormatting.STRIKETHROUGH
                            || code == ChatFormatting.OBFUSCATED) {
                        style = style.applyFormat(code);
                    } else {
                        style = Style.EMPTY.withColor(code);
                    }
                    i++;
                    continue;
                }
            }
            buf.append(c);
        }
        if (!buf.isEmpty()) {
            root.append(Component.literal(buf.toString()).setStyle(style));
        }
        return root;
    }

    private void drawRateLimitOverlay(GuiGraphicsExtractor g, int gs, int x, int y, int w, int h,
                                      int mouseX, int mouseY, boolean dark) {
        ItemDetailClient.Quota q = ItemDetailClient.latestQuota();
        long now = System.currentTimeMillis();
        int waitSec = q != null ? q.liveNextSec(now) : 30;
        int cx = x + w / 2;
        int cy = y + h / 2 - 22;

        String cdTitle = "Check cooldown (" + waitSec + "s)";
        McGuiChrome.drawText(g, this.font, cdTitle, cx - this.font.width(cdTitle) / 2, cy,
                McGuiChrome.statGold(dark), dark);
        String hint = q != null && q.isKeyInactive()
                ? "Activate your key on skyah.net/mod for 15 checks (+1 every 5s)"
                : (q != null && q.isActive()
                ? "Active key refills 1 check every " + q.refillSec() + "s"
                : "Get a free key on skyah.net/mod for faster detailed checks");
        McGuiChrome.drawText(g, this.font, hint, cx - this.font.width(hint) / 2, cy + 13,
                McGuiChrome.mutedInk(dark), dark);

        int by = cy + 30;
        int b1w = this.font.width("Base Chart (Free)") + 12;
        int b2w = this.font.width("skyah.net/mod") + 12;
        boolean showKeyBtn = q == null || !q.isActive();
        int totalW = showKeyBtn ? b1w + 6 + b2w : b1w;
        int sx = cx - totalW / 2;
        drawActionBtn(g, sx, by, b1w, 16, "Base Chart (Free)", ACCENT_GOLD, mouseX, mouseY, dark,
                () -> loadStaticFallback(++revision, false));
        if (showKeyBtn) {
            drawActionBtn(g, sx + b1w + 6, by, b2w, 16, "skyah.net/mod", ACCENT_AQUA, mouseX, mouseY, dark,
                    () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(SkyAhKey.ACTIVATE_URL)));
        }
    }

    private void drawActionBtn(GuiGraphicsExtractor g, int x, int y, int w, int h,
                               String lbl, int accent, int mouseX, int mouseY, boolean dark, Runnable action) {
        boolean hov = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        McGuiChrome.drawButton(g, this.font, x, y, w, h, lbl, false, hov, accent, dark);
        hits.add(new Hit(x, y, w, h, action));
    }

    private void drawFooter(GuiGraphicsExtractor g, int gs, int x, int y, int w, int mouseX, int mouseY, boolean dark) {
        int btnY = y + 1;
        int btnH = 13;
        int rx = x + w;

        String webTxt = "skyah.net";
        int ww = this.font.width(webTxt) + 10;
        rx -= ww;
        boolean webHov = mouseX >= rx && mouseX < rx + ww && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, rx, btnY, ww, btnH, webTxt, false, webHov, ACCENT_GOLD, dark);
        hits.add(new Hit(rx, btnY, ww, btnH, () -> {
            String url = ItemDetailClient.buildWebItemUrl(query, detail);
            ConfirmLinkScreen.confirmLinkNow(this, URI.create(url));
        }));

        rx -= 3;
        String repTxt = "Report";
        int rw = this.font.width(repTxt) + 10;
        rx -= rw;
        boolean repHov = mouseX >= rx && mouseX < rx + rw && mouseY >= btnY && mouseY < btnY + btnH;
        McGuiChrome.drawButton(g, this.font, rx, btnY, rw, btnH, repTxt, false, repHov, ACCENT_RED, dark);
        hits.add(new Hit(rx, btnY, rw, btnH, () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.setScreenAndShow(new SkyAhReportScreen(this, parentMenu, itemId, displayName, null));
            }
        }));

        int ty = y + 4;
        long now = System.currentTimeMillis();
        ItemDetailClient.Quota q = ItemDetailClient.latestQuota();
        if (q != null && q.max() > 0) {
            int cur = q.liveTokens(now);
            int nextS = q.liveNextSec(now);
            String tok = cur + "/" + q.max() + " checks";
            if (cur < q.max() && nextS > 0) {
                tok += " (+" + nextS + "s)";
            }
            int dotCol = cur == 0 ? 0xFFFF4444 : (q.isActive() ? 0xFF2FA82F : 0xFFD98800);
            g.fill(x, ty + 2, x + 4, ty + 6, 0xFF000000);
            g.fill(x + 1, ty + 3, x + 3, ty + 5, dotCol);
            int tokCol = cur == 0 ? (dark ? ACCENT_RED : 0xFFAA1111) : McGuiChrome.mutedInk(dark);
            McGuiChrome.drawScaledText(g, this.font, tok, x + 7, ty, 0.85f, tokCol, dark);
            int afterTok = x + 7 + Math.round(this.font.width(tok) * 0.85f) + 6;
            if (!q.isActive()) {
                String cta = q.isKeyInactive() ? "Activate key" : "Get key";
                int cw = Math.round(this.font.width(cta) * 0.85f);
                if (afterTok + cw < rx - 6) {
                    boolean ctaHov = mouseX >= afterTok - 2 && mouseX < afterTok + cw + 2
                            && mouseY >= y && mouseY < y + 14;
                    int ctaCol = dark ? (ctaHov ? WHITE : ACCENT_AQUA) : (ctaHov ? 0xFF0055AA : 0xFF1A5C8A);
                    McGuiChrome.drawScaledText(g, this.font, cta, afterTok, ty, 0.85f, ctaCol, dark);
                    hits.add(new Hit(afterTok - 2, y, cw + 4, 14,
                            () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(SkyAhKey.ACTIVATE_URL))));
                }
            }
        } else {
            String note = usingStaticFallback ? "Base history (api.skyah.net)" : "Scroll chart to zoom";
            McGuiChrome.drawScaledText(g, this.font, note, x, ty, 0.85f, McGuiChrome.mutedInk(dark), dark);
        }
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    private static String rangeLabel(String code) {
        return switch (code) {
            case "1d" -> "24h";
            case "1m" -> "30d";
            case "all" -> "all";
            default -> "7d";
        };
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

    static void drawSparkline(GuiGraphicsExtractor g, int left, int top, int w, int h,
                              AhHistoryModel.Sparkline sp) {
        if (sp == null || sp.points().size() < 2 || w < 8 || h < 6) {
            return;
        }
        int col = sp.pctChange() > 2.5 ? ACCENT_GREEN : (sp.pctChange() < -2.5 ? ACCENT_RED : ACCENT_GOLD);
        BazaarHistoryModel.Point prev = null;
        for (BazaarHistoryModel.Point p : sp.points()) {
            int px = left + (int) Math.round(p.x() * (w - 1));
            int py = top + (int) Math.round(p.y() * (h - 1));
            if (prev != null && p.x() - prev.x() <= sp.maxGap()) {
                int x1 = left + (int) Math.round(prev.x() * (w - 1));
                int y1 = top + (int) Math.round(prev.y() * (h - 1));
                drawLine(g, x1, y1, px, py, col);
            }
            prev = p;
        }
    }

    private static void drawLine(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        if (x1 == x2) {
            g.fill(x1, Math.min(y1, y2), x1 + 1, Math.max(y1, y2) + 1, color);
            return;
        }
        int prevY = y1;
        for (int x = x1; x <= x2; x++) {
            int y = y1 + (int) Math.round((double) (x - x1) * (y2 - y1) / (x2 - x1));
            g.fill(x, Math.min(prevY, y), x + 1, Math.max(prevY, y) + 1, color);
            prevY = y;
        }
    }

    static void frame(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        NativeChartGfx.frame(g, x1, y1, x2, y2, color);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        boolean horizontalOnly = scrollX != 0.0 && scrollY == 0.0;
        double wheel = scrollY != 0.0 ? scrollY : scrollX;
        if (wheel == 0.0) {
            return super.mouseScrolled(mx, my, scrollX, scrollY);
        }
        Minecraft mc = Minecraft.getInstance();
        boolean loreMod = McCompat.isShiftDown(mc) || McCompat.isCtrlDown(mc) || horizontalOnly;
        if (showingActive && activeMaxScroll > 0) {
            if (loreMod) {
                if (hoveredLoreScrollable && hoveredLoreMaxScroll > 0) {
                    loreScroll = Math.max(0, Math.min(hoveredLoreMaxScroll, loreScroll + (wheel < 0 ? 3 : -3)));
                }
                return true;
            }
            int next = Math.max(0, Math.min(activeMaxScroll, activeScroll + (wheel < 0 ? 1 : -1)));
            if (next != activeScroll) {
                activeScroll = next;
                if (detail != null && detail.ok() && !detail.activeList().isEmpty()) {
                    prefetchActiveLore(detail.activeList(), activeScroll);
                }
            }
            return true;
        }
        if (hoveredLoreScrollable && hoveredLoreMaxScroll > 0) {
            loreScroll = Math.max(0, Math.min(hoveredLoreMaxScroll, loreScroll + (wheel < 0 ? 3 : -3)));
            return true;
        }
        if (!showingActive && mx >= plotLeft && mx <= plotRight && my >= plotTop && my <= plotBottom) {
            int next = wheel > 0 ? Math.min(8, zoom * 2) : Math.max(1, zoom / 2);
            if (next != zoom) {
                zoom = next;
                rebuildPlots();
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
        } else if (!showingActive && e.button() == InputConstants.MOUSE_BUTTON_RIGHT
                && mx >= plotLeft && mx <= plotRight && my >= plotTop && my <= plotBottom) {
            zoom = zoom >= 8 ? 1 : zoom * 2;
            rebuildPlots();
            return true;
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == InputConstants.KEY_DOWN || e.key() == InputConstants.KEY_UP) {
            int dir = e.key() == InputConstants.KEY_DOWN ? 1 : -1;
            if (hoveredLoreScrollable && hoveredLoreMaxScroll > 0) {
                loreScroll = Math.max(0, Math.min(hoveredLoreMaxScroll, loreScroll + dir * 3));
                return true;
            }
            if (showingActive && activeMaxScroll > 0) {
                int next = Math.max(0, Math.min(activeMaxScroll, activeScroll + dir));
                if (next != activeScroll) {
                    activeScroll = next;
                    if (detail != null && detail.ok() && !detail.activeList().isEmpty()) {
                        prefetchActiveLore(detail.activeList(), activeScroll);
                    }
                }
                return true;
            }
        }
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
        pendingSendAtMs = 0L;
        revision++;
        Minecraft mc = this.minecraft;
        if (mc != null && parent != null && (parentMenu == null || (mc.player != null && mc.player.containerMenu == parentMenu))) {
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
