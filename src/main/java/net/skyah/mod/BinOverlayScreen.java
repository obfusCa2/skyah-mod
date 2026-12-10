package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BinOverlayScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BACKDROP = 0x80060709;
    private static final int ACCENT_AQUA = 0xFF55FFFF;
    private static final int ACCENT_GOLD = 0xFFFFAA00;
    private static final int ACCENT_GREEN = 0xFF55FF55;
    private static final int ACCENT_RED = 0xFFFF5555;

    private static final long CREATE_SUPPRESS_MS = 4_000L;
    private static final long BED_CONFIRM_WINDOW_MS = 6_000L;
    private static final long PENDING_EAGER_MS = 8_000L;
    private static long lastCreateMenuAtMs = 0L;
    private static long lastBedOverlayAtMs = 0L;
    private static int skippedContainerId = Integer.MIN_VALUE;

    private final ContainerScreen backing;
    private final ChestMenu menu;
    private BinOverlayLogic.State state;
    private boolean bedFlipSession;
    private ItemStack currentItem = ItemStack.EMPTY;
    private Component displayTitle = Component.empty();
    private List<Component> loreLines = List.of();
    private List<String> itemPlainLore = List.of();
    private long parsedSlotPrice = 0L;
    private int scroll = 0;
    private String soldBuyer = null;
    private List<String> actionLore = List.of();
    private BedTimer.Snapshot bedSnap = new BedTimer.Snapshot(false, false, false, 0L, 0L);

    private AhHistoryModel.History cachedSparkHist;
    private long cachedSparkBuy;
    private long cachedSparkSell;
    private AhHistoryModel.Sparkline cachedSpark;
    private List<FormattedCharSequence> cachedSparkTip = List.of();

    private int panelX, panelY, panelW, panelH;
    private int headerY, kpiY, barX, barY, barW, barH;
    private int themeX, themeY, themeW, themeH;
    private int sparkX, sparkY, sparkW, sparkH;
    private int chartX, chartY, chartW, chartH;
    private int reportX, reportY, reportW, reportH;
    private int bedX, bedY, bedW, bedH;
    private int cancelX, cancelY, cancelW, cancelH;
    private int buyX, buyY, buyW, buyH;
    private int loreX, loreY, loreW, loreH;

    public BinOverlayScreen(ContainerScreen backing, BinOverlayLogic.State initial) {
        this(backing, initial, initial == BinOverlayLogic.State.WAITING);
    }

    public BinOverlayScreen(ContainerScreen backing, BinOverlayLogic.State initial, boolean bedFlipSession) {
        super(backing.getTitle());
        this.backing = backing;
        this.menu = backing.getMenu();
        this.state = initial;
        this.bedFlipSession = bedFlipSession;
    }

    ContainerScreen backing() {
        return backing;
    }

    private static boolean darkMode() {
        return SkyAhMod.CONFIG == null || SkyAhMod.CONFIG.darkChartGui;
    }

    private static String overlayMode() {
        return SkyAhMod.CONFIG == null ? "off" : SkyAhMod.CONFIG.effectiveBuyOverlayMode();
    }

    static void noteScreen(Screen screen) {
        if (screen != null && screen.getTitle() != null
                && BinOverlayLogic.isCreateListingTitle(screen.getTitle().getString())) {
            lastCreateMenuAtMs = System.currentTimeMillis();
        }
    }

    static void screenRemoved(Screen screen) {
        noteScreen(screen);
    }

    static void noteSelfListing() {
        lastCreateMenuAtMs = System.currentTimeMillis();
    }

    static void noteDealOpened() {
        lastCreateMenuAtMs = 0L;
    }

    private static boolean recentlyListed(long now) {
        return lastCreateMenuAtMs > 0L && now - lastCreateMenuAtMs <= CREATE_SUPPRESS_MS;
    }

    private static BinOverlayLogic.State classifySlot31(ChestMenu menu, BinOverlayLogic.State fallback) {
        Container c = menu.getContainer();
        if (c == null || BinOverlayLogic.BUY_SLOT >= c.getContainerSize()) {
            return fallback;
        }
        ItemStack act = c.getItem(BinOverlayLogic.BUY_SLOT);
        if (act == null || act.isEmpty()) {
            return fallback;
        }
        String id = String.valueOf(BuiltInRegistries.ITEM.getKey(act.getItem()));
        String name = act.getHoverName().getString();
        return BinOverlayLogic.classifyAction(id, name, McCompat.lore(act), fallback);
    }

    static boolean maybeOpen(Minecraft mc, Screen screen) {
        noteScreen(screen);
        String mode = overlayMode();
        if ("off".equals(mode)) {
            return false;
        }
        if (!(screen instanceof ContainerScreen cs)) {
            return false;
        }
        if (cs.getMenu().containerId == skippedContainerId) {
            return false;
        }
        String title = cs.getTitle() == null ? "" : cs.getTitle().getString();
        int size = cs.getMenu().getContainer().getContainerSize();
        BinOverlayLogic.State initial = BinOverlayLogic.detectScreen(title, size);
        if (initial == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (recentlyListed(now)) {
            skippedContainerId = cs.getMenu().containerId;
            return false;
        }
        if (initial == BinOverlayLogic.State.CONFIRMING) {
            if ("bed".equals(mode) && now - lastBedOverlayAtMs > BED_CONFIRM_WINDOW_MS) {
                return false;
            }
            mc.setScreenAndShow(new BinOverlayScreen(cs, initial, "bed".equals(mode)));
            return true;
        }
        BinOverlayLogic.State slotState = classifySlot31(cs.getMenu(), initial);
        if (BinOverlayLogic.shouldSkipOverlay(slotState)) {
            skippedContainerId = cs.getMenu().containerId;
            return false;
        }
        Flip pending = SkyAhPanel.recentPendingFlip(PENDING_EAGER_MS);
        boolean bedSignal = BinOverlayLogic.isBedFlipSignal(
                pending != null && pending.preApi,
                pending != null && pending.locked(now),
                slotState);
        if ("bed".equals(mode)) {
            if (!bedSignal) {
                return false;
            }
            lastBedOverlayAtMs = now;
            mc.setScreenAndShow(new BinOverlayScreen(cs, slotState, true));
            return true;
        }

        if (pending == null && slotState == BinOverlayLogic.State.INIT) {
            return false;
        }
        if (bedSignal) {
            lastBedOverlayAtMs = now;
        }
        mc.setScreenAndShow(new BinOverlayScreen(cs, slotState, bedSignal));
        return true;
    }

    static boolean maybeUpgrade(Minecraft mc, Screen screen) {
        if (mc == null || McCompat.screen(mc) != screen || !(screen instanceof ContainerScreen cs)) {
            return false;
        }
        String mode = overlayMode();
        if ("off".equals(mode)) {
            return false;
        }
        if (cs.getMenu().containerId == skippedContainerId) {
            return false;
        }
        String title = cs.getTitle() == null ? "" : cs.getTitle().getString();
        int size = cs.getMenu().getContainer().getContainerSize();
        if (BinOverlayLogic.detectScreen(title, size) != BinOverlayLogic.State.INIT) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (recentlyListed(now)) {
            skippedContainerId = cs.getMenu().containerId;
            return false;
        }
        Container c = cs.getMenu().getContainer();
        if (c == null || BinOverlayLogic.BUY_SLOT >= c.getContainerSize()) {
            return false;
        }
        ItemStack act = c.getItem(BinOverlayLogic.BUY_SLOT);
        if (act == null || act.isEmpty()) {
            return false;
        }
        BinOverlayLogic.State slotState = classifySlot31(cs.getMenu(), BinOverlayLogic.State.INIT);
        if (BinOverlayLogic.shouldSkipOverlay(slotState)) {
            skippedContainerId = cs.getMenu().containerId;
            return false;
        }
        ItemStack item13 = BinOverlayLogic.ITEM_SLOT < c.getContainerSize()
                ? c.getItem(BinOverlayLogic.ITEM_SLOT) : ItemStack.EMPTY;
        String uuid = item13 != null && !item13.isEmpty() ? McCompat.skyblockUuid(item13) : null;
        Flip matched = SkyAhPanel.matchForScreen(cs.getMenu(), uuid);
        boolean bedSignal = BinOverlayLogic.isBedFlipSignal(
                matched != null && matched.preApi,
                matched != null && matched.locked(now),
                slotState);
        if ("bed".equals(mode) && !bedSignal) {
            return false;
        }
        if (bedSignal) {
            lastBedOverlayAtMs = now;
        }
        mc.setScreenAndShow(new BinOverlayScreen(cs, slotState, bedSignal));
        return true;
    }

    @Override
    protected void init() {
        computeLayout(List.of(), state == BinOverlayLogic.State.WAITING);
    }

    private void computeLayout(List<FormattedCharSequence> wrappedLore, boolean showBedBar) {
        int pad = 8;
        panelW = Math.max(308, Math.min(416, this.width - 36));
        int headerH = 22;
        int kpiH = 19;
        barH = 17;
        bedH = showBedBar ? 18 : 0;
        int bedGap = showBedBar ? 5 : 0;
        int btnH = 22;
        int fixedH = pad + headerH + 5 + kpiH + 5 + barH + 5 + bedH + bedGap + 6 + btnH + pad;
        int maxLoreH = Math.max(46, Math.min(156, this.height - fixedH - 24));
        int desiredLoreH = Math.max(46, wrappedLore.size() * 10 + 10);
        loreH = Math.min(maxLoreH, desiredLoreH);

        panelH = fixedH + loreH;
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        headerY = panelY + pad;
        themeW = 15;
        themeH = 15;
        themeX = panelX + panelW - pad - themeW;
        themeY = headerY + 1;

        kpiY = headerY + headerH + 5;
        barX = panelX + pad;
        barY = kpiY + kpiH + 5;
        barW = panelW - pad * 2;
        reportW = 46;
        reportH = barH;
        reportX = barX + barW - reportW;
        reportY = barY;
        chartW = 54;
        chartH = barH;
        chartX = reportX - 3 - chartW;
        chartY = barY;
        sparkX = barX;
        sparkY = barY;
        sparkW = Math.max(0, chartX - 4 - barX);
        sparkH = barH;

        loreX = panelX + pad;
        loreY = barY + barH + 5;
        loreW = panelW - pad * 2;

        bedX = panelX + pad;
        bedY = loreY + loreH + 5;
        bedW = panelW - pad * 2;

        int btnY = showBedBar ? (bedY + bedH + 6) : (loreY + loreH + 6);
        cancelW = Math.max(82, Math.min(108, (panelW - pad * 3) / 3));
        cancelX = panelX + pad;
        cancelY = btnY;
        cancelH = btnH;

        buyX = cancelX + cancelW + 5;
        buyY = btnY;
        buyW = panelX + panelW - pad - buyX;
        buyH = btnH;
    }

    private boolean syncFromContainer() {
        Container c = menu.getContainer();
        if (c == null || c.getContainerSize() == 0) {
            return true;
        }
        if (BinOverlayLogic.ITEM_SLOT < c.getContainerSize()) {
            ItemStack item = c.getItem(BinOverlayLogic.ITEM_SLOT);
            if (!ItemStack.matches(item, currentItem)) {
                currentItem = item.copy();
                scroll = 0;
                rebuildLore();
                rememberItemForRelist(currentItem);
            }
        }
        int actionSlot = BinOverlayLogic.actionSlotFor(state);
        if (actionSlot >= 0 && actionSlot < c.getContainerSize()) {
            ItemStack act = c.getItem(actionSlot);
            if (!act.isEmpty()) {
                String id = String.valueOf(BuiltInRegistries.ITEM.getKey(act.getItem()));
                String name = act.getHoverName().getString();
                List<String> lore = McCompat.lore(act);
                actionLore = lore;
                state = BinOverlayLogic.classifyAction(id, name, lore, state);
                if (BinOverlayLogic.shouldSkipOverlay(state)) {
                    skippedContainerId = menu.containerId;
                    Minecraft mc = this.minecraft;
                    if (mc != null && McCompat.screen(mc) == this) {
                        mc.setScreenAndShow(backing);
                    }
                    return false;
                }
                if (state == BinOverlayLogic.State.SOLD && soldBuyer == null) {
                    soldBuyer = BinOverlayLogic.buyerFromLore(itemPlainLore);
                }
            }
        }
        return true;
    }

    private void rememberItemForRelist(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        String uuid = McCompat.skyblockUuid(stack);
        String rawId = McCompat.skyblockId(stack);
        String normId = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
        String eaId = normId != null ? normId : rawId;
        String name = displayTitle.getString().isBlank() ? stack.getHoverName().getString() : displayTitle.getString();
        List<String> lore = McCompat.lore(stack);
        AhSensor.Item parsed = AhSensor.read(lore, eaId, uuid, stack.getCount());
        long price = parsed != null ? parsed.price() : 0L;
        parsedSlotPrice = price;
        Flip pending = SkyAhPanel.matchForScreen(menu, uuid);
        if (price <= 0L && pending != null) {
            price = pending.price;
        }
        SkyAhMod.BUYS.rememberViewed(uuid, eaId, name, price, pending, System.currentTimeMillis());
    }

    private static boolean isWrapperHeader(String text) {
        if (text == null) {
            return true;
        }
        String up = AhSensor.plain(text).trim().toUpperCase(Locale.ROOT);
        return up.isEmpty() || up.startsWith("BUYING ITEM") || up.startsWith("AUCTION FOR");
    }

    private void rebuildLore() {
        if (currentItem.isEmpty()) {
            displayTitle = Component.empty();
            loreLines = List.of();
            itemPlainLore = List.of();
            parsedSlotPrice = 0L;
            return;
        }
        itemPlainLore = McCompat.lore(currentItem);
        Component hover = currentItem.getHoverName();
        List<Component> styledLore = McCompat.loreComponents(currentItem);
        List<Component> out = new ArrayList<>(styledLore.size() + 1);
        if (isWrapperHeader(hover.getString())) {
            displayTitle = styledLore.isEmpty() ? hover : styledLore.get(0);
            int start = styledLore.size() > 1 ? 1 : 0;
            for (int i = start; i < styledLore.size(); i++) {
                out.add(styledLore.get(i));
            }
        } else {
            displayTitle = hover;
            out.addAll(styledLore);
        }
        loreLines = out;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (!syncFromContainer()) {
            return;
        }
        int gs = McCompat.guiScale(Minecraft.getInstance());
        boolean dark = darkMode();
        Flip f = SkyAhPanel.matchForScreen(menu, McCompat.skyblockUuid(currentItem));
        long now = System.currentTimeMillis();
        bedSnap = BedTimer.observeOverlay(menu.containerId, state, actionLore, itemPlainLore, f, now);
        if (state == BinOverlayLogic.State.WAITING || (f != null && (f.preApi || f.locked(now)))) {
            bedFlipSession = true;
        }
        if (bedFlipSession) {
            lastBedOverlayAtMs = now;
        }
        boolean showBedBar = bedSnap.visible() || state == BinOverlayLogic.State.WAITING;

        int provisionalLoreW = Math.max(308, Math.min(416, this.width - 36)) - 16;
        List<FormattedCharSequence> wrapped = new ArrayList<>();
        for (Component c : loreLines) {
            if (c.getString().isEmpty()) {
                wrapped.add(Component.empty().getVisualOrderText());
            } else {
                wrapped.addAll(this.font.split(c, provisionalLoreW - 14));
            }
        }
        computeLayout(wrapped, showBedBar);

        g.fill(0, 0, this.width, this.height, BACKDROP);
        McGuiChrome.drawPanel(g, panelX, panelY, panelW, panelH, dark);

        int pad = 8;

        boolean overTheme = hit(mouseX, mouseY, themeX, themeY, themeW, themeH);
        McGuiChrome.drawButton(g, this.font, themeX, themeY, themeW, themeH,
                dark ? "L" : "D", false, overTheme, ACCENT_GOLD, dark);
        if (overTheme) {
            g.setTooltipForNextFrame(List.of(Component.literal(
                    dark ? "Switch to Vanilla Light GUI" : "Switch to Dark Stone GUI").getVisualOrderText()),
                    mouseX, mouseY);
        }

        String badgeTxt = stateBadgeText(f);
        int badgeTextCol = stateBadgeTextColor(dark);
        int badgeFill = stateBadgeFill(dark);
        int badgeW = Math.round(this.font.width(badgeTxt) * 0.85f) + 10;
        int badgeX = themeX - 3 - badgeW;
        int badgeY = themeY;
        int badgeH = themeH;
        McGuiChrome.drawBadge(g, this.font, badgeX, badgeY, badgeW, badgeH, badgeTxt, badgeTextCol, badgeFill, dark);

        int slotX = panelX + pad;
        int slotY = headerY + 1;
        McGuiChrome.drawSlot(g, slotX, slotY, 18, 18, McGuiChrome.itemSlotBg(dark), dark);
        if (!currentItem.isEmpty()) {
            McCompat.drawItem(g, currentItem, slotX + 1, slotY + 1);
        }
        int tx = slotX + 22;
        int tw = Math.max(60, badgeX - tx - 6);
        Component titleComp;
        if (f != null && f.nameFormatted != null && !f.nameFormatted.isBlank()) {
            titleComp = FlipChat.parseLegacy(f.nameFormatted);
        } else if (!displayTitle.getString().isBlank()) {
            titleComp = displayTitle;
        } else if (f != null && f.name != null && !f.name.isBlank()) {
            titleComp = Component.literal(f.name).withStyle(ChatFormatting.GOLD);
        } else {
            titleComp = this.title;
        }
        if (dark) {
            g.text(this.font, clip(titleComp, tw), tx, headerY + 1, WHITE);
        } else {
            McGuiChrome.drawText(g, this.font, ellipsize(AhSensor.plain(titleComp.getString()), tw),
                    tx, headerY + 1, 0xFF202020, false);
        }
        String subTxt;
        if (f != null && SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.debugMode) {
            subTxt = SkyAhLatency.debugOverlayBadge(f) + "  |  Press E or Esc";
        } else if (state == BinOverlayLogic.State.OWN_CLAIM) {
            subTxt = "Collect Auction  |  Press E or Esc to close";
        } else if (state == BinOverlayLogic.State.OWN_CANCEL) {
            subTxt = "Your Active Auction  |  Press E or Esc to close";
        } else if (state == BinOverlayLogic.State.CONFIRMING) {
            subTxt = "Confirm Purchase  |  Press E or Esc to close";
        } else {
            subTxt = "BIN Auction View  |  Press E or Esc to close";
        }
        McGuiChrome.drawScaledText(g, this.font, ellipsize(subTxt, (int) (tw / 0.82f)),
                tx, headerY + 12, 0.82f, McGuiChrome.mutedInk(dark), dark);

        String baseId = resolveBaseId(f);
        AhHistoryModel.Sparkline sp = (baseId != null && (SkyAhMod.CONFIG == null || SkyAhMod.CONFIG.dealChart))
                ? cachedSparkline(baseId, f) : null;
        drawKpiStrip(g, panelX + pad, kpiY, panelW - pad * 2, f, sp, dark);

        boolean showChart = baseId != null && (SkyAhMod.CONFIG == null || SkyAhMod.CONFIG.dealChart);
        boolean overSpark = showChart && sparkW > 30 && hit(mouseX, mouseY, sparkX, sparkY, sparkW, sparkH);
        if (sparkW > 30) {
            McGuiChrome.drawSlot(g, sparkX, sparkY, sparkW, sparkH, McGuiChrome.stripBg(dark), dark);
            if (showChart) {
                String leftTxt = sp != null ? "7d " + FlipChat.fmt(Math.round(sp.medianVal())) : "7d base";
                McGuiChrome.drawScaledText(g, this.font, leftTxt,
                        sparkX + 5, sparkY + 5, 0.85f, McGuiChrome.statLabel(dark), dark);
                int lx = sparkX + 9 + Math.round(this.font.width(leftTxt) * 0.85f);
                int lw = sparkX + sparkW - lx - 4;
                if (sp != null && lw > 24) {
                    double chg = sp.pctChange();
                    String trend = NativeChartGfx.formatSignedPct(chg);
                    int twTrend = Math.round(this.font.width(trend) * 0.85f);
                    int tc = chg > 2.5 ? McGuiChrome.statGreen(dark)
                            : (chg < -2.5 ? McGuiChrome.statRed(dark) : McGuiChrome.statGold(dark));
                    McGuiChrome.drawScaledText(g, this.font, trend,
                            sparkX + sparkW - twTrend - 5, sparkY + 5, 0.85f, tc, dark);
                    int plotW = Math.max(12, lw - twTrend - 8);
                    NativeChartGfx.drawSparklineBox(g, gs, lx, sparkY + 2, plotW, sparkH - 4, sp, overSpark, dark);
                    if (overSpark && !cachedSparkTip.isEmpty()) {
                        g.setTooltipForNextFrame(cachedSparkTip, mouseX, mouseY);
                    }
                } else {
                    String emptyTxt = AhHistoryFetcher.isDone(baseId, "hour") ? "no 7d data" : "loading...";
                    McGuiChrome.drawScaledText(g, this.font, emptyTxt,
                            lx, sparkY + 5, 0.85f, McGuiChrome.statSub(dark), dark);
                }
            } else {
                McGuiChrome.drawScaledText(g, this.font,
                        baseId == null ? "No item ID" : "Base chart off",
                        sparkX + 5, sparkY + 5, 0.85f, McGuiChrome.statSub(dark), dark);
            }
        }
        boolean overChart = baseId != null && hit(mouseX, mouseY, chartX, chartY, chartW, chartH);
        boolean overReport = baseId != null && hit(mouseX, mouseY, reportX, reportY, reportW, reportH);
        McGuiChrome.drawButton(g, this.font, chartX, chartY, chartW, chartH, "Chart [G]",
                false, overChart && baseId != null, ACCENT_AQUA, dark);
        McGuiChrome.drawButton(g, this.font, reportX, reportY, reportW, reportH, "Report",
                false, overReport && baseId != null, ACCENT_RED, dark);

        McGuiChrome.drawSlot(g, loreX, loreY, loreW, loreH, McGuiChrome.loreBg(dark), dark);
        int lineH = 10;
        int visible = Math.max(1, (loreH - 8) / lineH);
        int maxScroll = Math.max(0, wrapped.size() - visible);
        if (scroll > maxScroll) {
            scroll = maxScroll;
        }
        int ly = loreY + 5;
        if (wrapped.isEmpty()) {
            g.text(this.font, Component.literal("Loading item details...").withStyle(ChatFormatting.GRAY),
                    loreX + 6, ly, WHITE);
        } else {
            for (int i = scroll; i < Math.min(wrapped.size(), scroll + visible); i++) {
                g.text(this.font, wrapped.get(i), loreX + 6, ly, WHITE);
                ly += lineH;
            }
        }
        if (maxScroll > 0) {
            int trackH = loreH - 8;
            int thumbH = Math.max(14, Math.round((float) trackH * visible / wrapped.size()));
            int thumbY = loreY + 4 + Math.round((float) (trackH - thumbH) * scroll / maxScroll);
            int sbX = loreX + loreW - 5;
            g.fill(sbX, loreY + 4, sbX + 2, loreY + loreH - 4, 0x22FFFFFF);
            g.fill(sbX, thumbY, sbX + 2, thumbY + thumbH, 0x88FFFFFF);
        }

        if (showBedBar && bedH > 0) {
            drawBedCountdownBar(g, bedX, bedY, bedW, bedH, f, dark);
        }

        boolean overCancel = hit(mouseX, mouseY, cancelX, cancelY, cancelW, cancelH);
        String cancelText = BinOverlayLogic.secondaryCancelsOwn(state) ? "Cancel Auction" : "Cancel [E]";
        McGuiChrome.drawTintedButton(g, this.font, cancelX, cancelY, cancelW, cancelH, cancelText,
                false, overCancel, false,
                0xFF6B2A2E, 0xFF833338, 0xFF9C4B50, 0xFF3E1518, dark, 0.0, 0);

        boolean overUtility = overTheme || overCancel || overChart || overReport
                || (baseId != null && hit(mouseX, mouseY, sparkX, sparkY, sparkW, sparkH));
        boolean overBuy = !overUtility;
        boolean disabled = state == BinOverlayLogic.State.SOLD
                || state == BinOverlayLogic.State.CANT_AFFORD
                || state == BinOverlayLogic.State.OWN_CANCEL;
        boolean waiting = state == BinOverlayLogic.State.WAITING && !bedSnap.ready();
        double prog = (bedSnap.visible() && (state == BinOverlayLogic.State.WAITING || bedSnap.ready()))
                ? bedSnap.progress() : 0.0;
        int progCol = bedSnap.ready() ? 0xFF55FF55 : 0xFFFFCC33;

        int face = waiting ? 0xFF7A5A1A : 0xFF28723E;
        int hovFace = waiting ? 0xFF946E22 : 0xFF328C4D;
        int hiCol = waiting ? 0xFFB08A38 : 0xFF4CA867;
        int shCol = waiting ? 0xFF47330C : 0xFF154222;
        McGuiChrome.drawTintedButton(g, this.font, buyX, buyY, buyW, buyH, primaryLabel(f),
                true, overBuy, disabled, face, hovFace, hiCol, shCol, dark, prog, progCol);
    }

    private void drawBedCountdownBar(GuiGraphicsExtractor g, int x, int y, int w, int h, Flip f, boolean dark) {
        McGuiChrome.drawSlot(g, x, y, w, h, dark ? 0xFF14161C : 0xFF323232, dark);
        long rem = bedSnap.visible() ? bedSnap.remainingMs()
                : (f == null ? -1L : SkyAhOpenTracker.lockLeftMs(f, System.currentTimeMillis()));
        double prog = bedSnap.visible() ? bedSnap.progress() : 0.0;
        int fillCol;
        ChatFormatting textCol;
        String label;
        if (bedSnap.ready()) {
            fillCol = 0xFF1F6F3D;
            textCol = ChatFormatting.GREEN;
            label = "READY! BUY NOW";
            prog = 1.0;
        } else {
            if (rem >= 0L && rem <= 1_000L) {
                fillCol = 0xFF287A3A;
                textCol = ChatFormatting.GREEN;
            } else if (rem >= 0L && rem <= 3_000L) {
                fillCol = 0xFF8A5A10;
                textCol = ChatFormatting.GOLD;
            } else {
                fillCol = 0xFF5E4A14;
                textCol = ChatFormatting.YELLOW;
            }
            label = rem > 0L ? "Buy lock: " + BedTimer.format(rem) : "Buy lock: soon";
        }
        int innerW = Math.max(0, w - 2);
        int progW = (int) Math.round(innerW * Math.max(0.0, Math.min(1.0, prog)));
        if (progW > 0) {
            g.fill(x + 1, y + 1, x + 1 + progW, y + h - 1, fillCol);
        }
        g.centeredText(this.font, Component.literal(label).withStyle(textCol, ChatFormatting.BOLD),
                x + w / 2, y + (h - 8) / 2, WHITE);
    }

    private void drawKpiStrip(GuiGraphicsExtractor g, int x, int y, int w,
                              Flip f, AhHistoryModel.Sparkline sp, boolean dark) {
        McGuiChrome.drawSlot(g, x, y, w, 19, McGuiChrome.stripBg(dark), dark);
        int ty = y + 6;
        int bx = x + 5;
        if (f != null && state != BinOverlayLogic.State.OWN_CLAIM && state != BinOverlayLogic.State.OWN_CANCEL) {
            long profit = FlipChat.profitOf(f, SkyAhMod.CONFIG);
            double pct = FlipChat.pctOf(f, profit);
            ChatFormatting pc = FlipChat.ruleColor(SkyAhMod.CONFIG, profit, pct);
            int profitRgb = McGuiChrome.formatColor(pc, dark);
            int colW = Math.max(58, (w - 10) / 4);
            drawStripCell(g, bx, ty, colW - 4, false, dark,
                    Component.literal("Buy ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(FlipChat.fmt(f.price))
                                    .withStyle(ChatFormatting.BOLD).withColor(McGuiChrome.statPrimary(dark))));
            drawStripCell(g, bx + colW, ty, colW - 4, true, dark,
                    Component.literal("Sell ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(f.targetSellPrice != null ? FlipChat.fmt(f.targetSellPrice) : "-")
                                    .withColor(McGuiChrome.statAqua(dark))));
            drawStripCell(g, bx + colW * 2, ty, colW + 10, true, dark,
                    Component.literal("Net ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(FlipChat.signed(profit))
                                    .withStyle(ChatFormatting.BOLD).withColor(profitRgb))
                            .append(Component.literal(" " + FlipChat.pctText(pct)).withColor(profitRgb)));
            int floorCol = "below".equals(f.floorVsTarget) ? McGuiChrome.statRed(dark) : McGuiChrome.statGreen(dark);
            drawStripCell(g, bx + colW * 3 + 12, ty, w - 16 - (colW * 3 + 12), true, dark,
                    Component.literal("Flr ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(f.floor != null ? FlipChat.fmt(f.floor) : "-")
                                    .withColor(f.floor != null ? floorCol : McGuiChrome.statSub(dark))));
        } else {
            int colW = Math.max(70, (w - 10) / 3);
            String priceLbl = state == BinOverlayLogic.State.OWN_CLAIM ? "Sold " : "Price ";
            drawStripCell(g, bx, ty, colW - 4, false, dark,
                    Component.literal(priceLbl).withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(parsedSlotPrice > 0L ? FlipChat.fmt(parsedSlotPrice) : "-")
                                    .withStyle(ChatFormatting.BOLD).withColor(McGuiChrome.statGold(dark))));
            drawStripCell(g, bx + colW, ty, colW - 4, true, dark,
                    Component.literal("7d ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(sp != null ? FlipChat.fmt(Math.round(sp.medianVal())) : "-")
                                    .withColor(McGuiChrome.statPrimary(dark))));
            String stVal = switch (state) {
                case OWN_CLAIM -> "Ready to Claim";
                case OWN_CANCEL -> "Active Listing";
                case CONFIRMING -> "Confirming";
                case WAITING -> bedSnap.ready() ? "Ready!" : "Waiting";
                case CANT_AFFORD -> "Not enough coins";
                case SOLD -> "Sold";
                default -> "Available";
            };
            int stCol = switch (state) {
                case SOLD, CANT_AFFORD -> McGuiChrome.statRed(dark);
                case WAITING -> bedSnap.ready() ? McGuiChrome.statGreen(dark) : McGuiChrome.statGold(dark);
                case OWN_CANCEL -> McGuiChrome.statGold(dark);
                default -> McGuiChrome.statGreen(dark);
            };
            drawStripCell(g, bx + colW * 2, ty, w - 12 - colW * 2, true, dark,
                    Component.literal("Status ").withColor(McGuiChrome.statLabel(dark))
                            .append(Component.literal(stVal).withColor(stCol)));
        }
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

    private String stateBadgeText(Flip f) {
        return switch (state) {
            case INIT, BUYING -> bedSnap.ready() ? "READY!" : "BUY BIN";
            case CONFIRMING -> "CONFIRM";
            case WAITING -> {
                long rem = bedSnap.visible() ? bedSnap.remainingMs()
                        : (f == null ? -1L : SkyAhOpenTracker.lockLeftMs(f, System.currentTimeMillis()));
                yield bedSnap.ready() ? "READY!" : (rem > 0L ? "WAIT " + BedTimer.format(rem) : "WAITING");
            }
            case OWN_CLAIM -> "CLAIM";
            case OWN_CANCEL -> "OWN AUCTION";
            case CANT_AFFORD -> "NO COINS";
            case SOLD -> "SOLD";
        };
    }

    private int stateBadgeTextColor(boolean dark) {
        return switch (state) {
            case INIT, BUYING, CONFIRMING, OWN_CLAIM -> McGuiChrome.statGreen(dark);
            case WAITING -> bedSnap.ready() ? McGuiChrome.statGreen(dark) : McGuiChrome.statGold(dark);
            case OWN_CANCEL -> McGuiChrome.statGold(dark);
            case CANT_AFFORD, SOLD -> McGuiChrome.statRed(dark);
        };
    }

    private int stateBadgeFill(boolean dark) {
        return switch (state) {
            case INIT, BUYING, CONFIRMING, OWN_CLAIM -> dark ? 0xFF17281D : 0xFFA4CCA8;
            case WAITING -> bedSnap.ready()
                    ? (dark ? 0xFF17281D : 0xFFA4CCA8)
                    : (dark ? 0xFF2B2314 : 0xFFD2C096);
            case OWN_CANCEL -> dark ? 0xFF2B2314 : 0xFFD2C096;
            case CANT_AFFORD, SOLD -> dark ? 0xFF2B171A : 0xFFD0A4A4;
        };
    }

    private String primaryLabel(Flip f) {
        long price = f != null && f.price > 0L ? f.price : parsedSlotPrice;
        String priceTag = price > 0L ? " for " + FlipChat.fmt(price) : "";
        return switch (state) {
            case INIT, BUYING -> bedSnap.ready()
                    ? "READY! Buy" + priceTag + "  (Click anywhere)"
                    : "Buy" + priceTag + "  (Click anywhere)";
            case WAITING -> {
                long rem = bedSnap.visible() ? bedSnap.remainingMs()
                        : (f == null ? -1L : SkyAhOpenTracker.lockLeftMs(f, System.currentTimeMillis()));
                yield rem > 0L ? "Waiting " + BedTimer.format(rem) + "  (Click to try)" : "Waiting  (Click to try)";
            }
            case CONFIRMING -> "Confirm Buy" + priceTag + "  (Click anywhere)";
            case OWN_CLAIM -> "Claim Auction  (Click anywhere)";
            case OWN_CANCEL -> "Go Back  (Click anywhere)";
            case CANT_AFFORD -> price > 0L ? "Not enough coins (need " + FlipChat.fmt(price) + ")" : "Not enough coins";
            case SOLD -> soldBuyer != null ? "Bought by " + soldBuyer : "Already Sold";
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT && e.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
            if (SkyAhHotkey.matchesInMenu(SkyAhMod.OPEN_KEY, e)) {
                if (!SkyAhHold.pressed(this.minecraft)) {
                    SkyAhHotkey.openNext(this.minecraft);
                }
                return true;
            }
            return super.mouseClicked(e, doubleClick);
        }
        if (hit(e.x(), e.y(), themeX, themeY, themeW, themeH)) {
            if (SkyAhMod.CONFIG != null) {
                SkyAhMod.CONFIG.darkChartGui = !SkyAhMod.CONFIG.darkChartGui;
                SkyAhMod.CONFIG.save();
            }
            return true;
        }
        if (hit(e.x(), e.y(), cancelX, cancelY, cancelW, cancelH)) {
            int slot = BinOverlayLogic.secondarySlot(state);
            if (slot >= 0) {
                McCompat.clickSlot(this.minecraft, menu.containerId, slot);
            } else {
                onClose();
            }
            return true;
        }
        if (hit(e.x(), e.y(), barX, barY, barW, barH)) {
            Flip f = SkyAhPanel.matchForScreen(menu, McCompat.skyblockUuid(currentItem));
            String baseId = resolveBaseId(f);
            if (baseId != null) {
                if (hit(e.x(), e.y(), chartX, chartY, chartW, chartH)
                        || hit(e.x(), e.y(), sparkX, sparkY, sparkW, sparkH)) {
                    ItemDetailClient.ItemQuery q = ItemDetailClient.fromFlip(f, currentItem, baseId, resolveBaseName(baseId, f));
                    this.minecraft.setScreenAndShow(new AhHistoryScreen(this, menu, q));
                } else if (hit(e.x(), e.y(), reportX, reportY, reportW, reportH)) {
                    this.minecraft.setScreenAndShow(new SkyAhReportScreen(this, menu, baseId, resolveBaseName(baseId, f), f));
                }
            }
            return true;
        }
        int slot = BinOverlayLogic.primarySlot(state);
        if (slot >= 0) {
            if (bedFlipSession) {
                lastBedOverlayAtMs = System.currentTimeMillis();
            }
            McCompat.clickSlot(this.minecraft, menu.containerId, slot);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0) {
            scroll = Math.max(0, scroll + (scrollY < 0 ? 2 : -2));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (this.minecraft != null && this.minecraft.options != null
                && this.minecraft.options.keyInventory.matches(e)) {
            onClose();
            return true;
        }
        if (SkyAhMod.GRAPH_KEY != null && !SkyAhMod.GRAPH_KEY.isUnbound() && SkyAhMod.GRAPH_KEY.matches(e)) {
            Flip f = SkyAhPanel.matchForScreen(menu, McCompat.skyblockUuid(currentItem));
            String baseId = resolveBaseId(f);
            if (baseId != null && this.minecraft != null) {
                ItemDetailClient.ItemQuery q = ItemDetailClient.fromFlip(f, currentItem, baseId, resolveBaseName(baseId, f));
                this.minecraft.setScreenAndShow(new AhHistoryScreen(this, menu, q));
                return true;
            }
        }
        if (SkyAhHotkey.matchesInMenu(SkyAhMod.OPEN_KEY, e)) {
            if (!SkyAhHold.pressed(this.minecraft)) {
                SkyAhHotkey.openNext(this.minecraft);
            }
            return true;
        }
        return super.keyPressed(e);
    }

    private AhHistoryModel.Sparkline cachedSparkline(String baseId, Flip f) {
        AhHistoryModel.History hist = AhHistoryFetcher.peekOrLoad(baseId, "hour");
        if (hist == null) {
            return null;
        }
        long buy = f != null ? f.price : parsedSlotPrice;
        long sell = f != null && f.targetSellPrice != null ? f.targetSellPrice : 0L;
        if (hist == cachedSparkHist && buy == cachedSparkBuy && sell == cachedSparkSell && cachedSpark != null) {
            return cachedSpark;
        }
        AhHistoryModel.Sparkline sp = AhHistoryModel.buildSparkline(hist, AhHistoryModel.Range.WEEK.spanSec, buy, sell);
        cachedSparkHist = hist;
        cachedSparkBuy = buy;
        cachedSparkSell = sell;
        cachedSpark = sp;
        cachedSparkTip = NativeChartGfx.buildSparklineTooltip(sp, buy);
        return sp;
    }

    private String resolveBaseId(Flip f) {
        return SkyAhPanel.resolveBaseId(f, currentItem);
    }

    private String resolveBaseName(String baseId, Flip f) {
        String name = SkyAhPanel.resolveBaseName(baseId, f);
        if ((name == null || name.equals(baseId)) && !displayTitle.getString().isBlank()) {
            return PriceCache.cleanDisplayName(displayTitle.getString());
        }
        return name;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.closeContainer();
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private Component clip(Component c, int maxW) {
        String s = c.getString();
        if (this.font.width(c) <= maxW) {
            return c;
        }
        return Component.literal(this.font.plainSubstrByWidth(s, Math.max(10, maxW - 8)) + "..")
                .withStyle(c.getStyle());
    }

    private String ellipsize(String s, int maxPx) {
        if (s == null || maxPx <= 8) {
            return "";
        }
        if (this.font.width(s) <= maxPx) {
            return s;
        }
        return this.font.plainSubstrByWidth(s, Math.max(8, maxPx - 8)) + "..";
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
