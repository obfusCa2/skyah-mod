package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SkyAhRelistPanel {
    static final int W = 166;
    private static final int LISTING_SLOT = 13;
    private static final int QUEUE_MAX = 7;
    private static final long BUYS_REFRESH_COOLDOWN_MS = 30_000L;
    private static final long LAST_SHOWN_TTL_MS = 30_000L;

    private static volatile PurchaseBook.Entry lastShownEntry;
    private static volatile long lastShownAt = 0L;
    private static volatile String lastSlotKey = "";
    private static volatile int selectedIndex = 0;
    private static volatile int lastMatchCount = 0;
    private static volatile long lastBuysReqAt = 0L;

    private static volatile long copied1Until = 0L;
    private static volatile long copied2Until = 0L;
    private static volatile PurchaseBook.Entry queueCopiedEntry = null;
    private static volatile long queueCopiedUntil = 0L;

    private record QueueHit(PurchaseBook.Entry entry, long copyPrice, int x, int y, int w, int h) {
    }

    private static volatile int btn1X, btn1Y, btn1W, btn1H;
    private static volatile long btn1Price = 0L;
    private static volatile int btn2X, btn2Y, btn2W, btn2H;
    private static volatile long btn2Price = 0L;
    private static volatile int prevX, prevY, prevW, prevH;
    private static volatile int nextX, nextY, nextW, nextH;
    private static volatile int listBtnX, listBtnY, listBtnW, listBtnH;
    private static volatile int compsBtnX, compsBtnY, compsBtnW, compsBtnH;
    private static volatile ItemDetailClient.ItemQuery compsQuery = null;
    private static volatile List<QueueHit> queueHits = List.of();

    private record Box(Screen screen, int x, int y, int w, int h, int left, int top, int right, int bottom, float sc) {
        boolean hit(double mx, double my) {
            return mx >= left && mx < right && my >= top && my < bottom;
        }

        boolean hitOrCorner(double mx, double my) {
            return hit(mx, my) || PanelLayout.cornerAt(mx, my, left, top, right, bottom) != PanelLayout.Corner.NONE;
        }
    }

    private enum DragMode { NONE, MOVE, RESIZE }

    private static Box lastBox;
    private static DragMode dragMode = DragMode.NONE;
    private static int dragButton = -1;
    private static Screen dragScreen;
    private static int grabX;
    private static int grabY;
    private static PanelLayout.Corner resizeCorner = PanelLayout.Corner.NONE;
    private static double resizeAnchorX;
    private static double resizeAnchorY;

    private SkyAhRelistPanel() {
    }

    static boolean onMouseClick(Screen screen, int button, double mx, double my) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) {
            if (dragMode != DragMode.NONE && dragScreen == screen) {
                finishDrag();
            }
            return false;
        }
        Box b = lastBox;
        if (b == null || b.screen() != screen || !b.hitOrCorner(mx, my)) {
            return false;
        }
        PanelLayout.Corner corner = PanelLayout.cornerAt(mx, my, b.left(), b.top(), b.right(), b.bottom());
        if (corner != PanelLayout.Corner.NONE) {
            dragScreen = screen;
            dragButton = button;
            dragMode = DragMode.RESIZE;
            resizeCorner = corner;
            resizeAnchorX = corner.anchorLeft() ? b.left() : b.right();
            resizeAnchorY = corner.anchorTop() ? b.top() : b.bottom();
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_RIGHT) {
            return false;
        }
        dragScreen = screen;
        dragButton = button;
        dragMode = DragMode.MOVE;
        grabX = (int) Math.floor(mx / b.sc()) - b.x();
        grabY = (int) Math.floor(my / b.sc()) - b.y();
        return true;
    }

    static boolean onMouseDrag(Screen screen, int button, double mx, double my) {
        if (dragMode == DragMode.NONE || dragScreen != screen) {
            return false;
        }
        applyDrag(screen, mx, my);
        return true;
    }

    static boolean onMouseRelease(Screen screen, int button) {
        if (dragMode == DragMode.NONE || dragScreen != screen || (dragButton >= 0 && button != dragButton)) {
            return false;
        }
        finishDrag();
        return true;
    }

    static void onScreenRemoved(Screen screen) {
        if (dragScreen == screen && dragMode != DragMode.NONE) {
            finishDrag();
        }
        if (lastBox != null && lastBox.screen() == screen) {
            lastBox = null;
        }
    }

    private static void applyDrag(Screen screen, double mx, double my) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        Box b = lastBox;
        if (cfg == null || b == null || b.screen() != screen) {
            return;
        }
        int guiScale = McCompat.guiScale(Minecraft.getInstance());
        PanelLayout.Place edit = PanelLayout.edit(cfg.panels, PanelLayout.RELIST);
        if (dragMode == DragMode.RESIZE) {
            PanelLayout.resizeFromCorner(edit, resizeCorner, mx, my,
                    resizeAnchorX, resizeAnchorY, screen.width, screen.height, W, b.h(), guiScale);
        } else if (dragMode == DragMode.MOVE) {
            float scCur = PanelScale.effective(edit.scale, guiScale);
            int nx = (int) Math.floor(mx / scCur) - grabX;
            int ny = (int) Math.floor(my / scCur) - grabY;
            PanelLayout.moveTo(edit, nx, ny, PanelLayout.units(screen.width, scCur),
                    PanelLayout.units(screen.height, scCur), W, b.h());
        }
    }

    private static void finishDrag() {
        DragMode ended = dragMode;
        dragMode = DragMode.NONE;
        dragButton = -1;
        dragScreen = null;
        resizeCorner = PanelLayout.Corner.NONE;
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg != null && ended != DragMode.NONE) {
            cfg.save();
            SkyAhLog.add("relist panel " + (ended == DragMode.RESIZE ? "resized" : "moved") + ": "
                    + PanelLayout.describe(cfg.panels));
        }
    }

    private static void drawHoverFrame(Screen screen, GuiGraphicsExtractor g, Font font,
                                       int x, int y, int h, float sc, int mouseX, int mouseY) {
        int l = (int) Math.floor(x * sc);
        int t = (int) Math.floor(y * sc);
        int r = (int) Math.ceil((x + W) * sc);
        int b = (int) Math.ceil((y + h) * sc);
        Box box = new Box(screen, x, y, W, h, l, t, r, b, sc);
        lastBox = box;
        boolean active = dragMode != DragMode.NONE && dragScreen == screen;
        boolean hovered = box.hitOrCorner(mouseX, mouseY);
        if (active || hovered) {
            PanelLayout.Corner corner = active && dragMode == DragMode.RESIZE
                    ? resizeCorner
                    : PanelLayout.cornerAt(mouseX, mouseY, l, t, r, b);
            int border = active ? 0xFFFFAA00 : 0x60FFFFFF;
            SkyAhPanel.drawBorder(g, l - 1, t - 1, r + 1, b + 1, border);
            SkyAhPanel.drawCornerGrips(g, l, t, r, b, corner, active);
            if (active && dragMode == DragMode.RESIZE) {
                String pct = PanelScale.percent(sc);
                int pw = font.width(pct) + 6;
                int px = Math.min(screen.width - pw - 2, Math.max(2, l));
                int py = t >= 14 ? t - 13 : b + 3;
                g.fill(px, py, px + pw, py + 11, 0xD0101010);
                g.text(font, Component.literal(pct).withStyle(ChatFormatting.GOLD), px + 3, py + 2, 0xFFFFFFFF);
            }
        }
    }

    static PanelLayout.Place place() {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        return PanelLayout.get(cfg == null ? null : cfg.panels, PanelLayout.RELIST);
    }

    static boolean isCreateAuctionTitle(String title) {
        if (title == null) {
            return false;
        }
        String plain = AhSensor.plain(title).trim();
        return plain.equals("Create BIN Auction") || plain.equals("Create Auction");
    }

    static void requestBuysSync(boolean force) {
        long now = System.currentTimeMillis();
        if ((force || now - lastBuysReqAt >= BUYS_REFRESH_COOLDOWN_MS)
                && SkyAhMod.SOCKET != null && SkyAhMod.SOCKET.isOpen()) {
            lastBuysReqAt = now;
            SkyAhMod.SOCKET.send("{\"type\":\"buys_req\"}");
        }
    }

    static void screenOpened(Screen screen) {
        if (SkyAhMod.CONFIG == null || !SkyAhMod.CONFIG.relistPanel) {
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> cs)) {
            return;
        }
        if (!isCreateAuctionTitle(cs.getTitle().getString())) {
            return;
        }
        PriceCache.ensureAhPrices();
        requestBuysSync(false);
    }

    static void chat(String text) {
        PurchaseBook.Entry shown = lastShownEntry;
        if (text == null || shown == null || shown.listed) {
            return;
        }
        if (!AhSensor.selfListing(text)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastShownAt > LAST_SHOWN_TTL_MS) {
            lastShownEntry = null;
            return;
        }
        String plain = SkyAhPanel.normalized(text);
        String want = SkyAhPanel.normalized(shown.name);

        boolean nameOk = want.isEmpty() || plain.contains(want)
                || (want.length() >= 6 && plain.contains(want.substring(0, Math.min(want.length(), 10))));
        if (!nameOk) {
            return;
        }
        if (SkyAhMod.BUYS.consume(shown)) {
            SkyAhLog.add("relist: marked listed " + shown.name);
        }
        lastShownEntry = null;
        lastShownAt = 0L;
        selectedIndex = 0;
    }

    static boolean handleClick(Minecraft mc, Screen screen, MouseButtonEvent e) {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (!(screen instanceof AbstractContainerScreen<?>) || !isCreateAuctionTitle(screen.getTitle().getString())) {
            return false;
        }
        if (compsBtnW > 0 && compsQuery != null && hit(e.x(), e.y(), compsBtnX, compsBtnY, compsBtnW, compsBtnH)) {
            if (mc != null && screen instanceof AbstractContainerScreen<?> cs) {
                mc.setScreenAndShow(new AhHistoryScreen(cs, cs.getMenu(), compsQuery));
            }
            return true;
        }
        if (listBtnW > 0 && hit(e.x(), e.y(), listBtnX, listBtnY, listBtnW, listBtnH)) {
            if (mc != null) {
                mc.setScreenAndShow(new SkyAhBuysScreen(screen));
            }
            return true;
        }
        for (QueueHit q : queueHits) {
            if (q.copyPrice() > 0L && hit(e.x(), e.y(), q.x(), q.y(), q.w(), q.h())) {
                if (mc != null && mc.keyboardHandler != null) {
                    mc.keyboardHandler.setClipboard(Long.toString(q.copyPrice()));
                    queueCopiedEntry = q.entry();
                    queueCopiedUntil = System.currentTimeMillis() + 1_500L;
                    SkyAhLog.add("relist queue: copied price " + q.copyPrice() + " for " + q.entry().name);
                }
                return true;
            }
        }
        if (lastMatchCount > 1 && prevW > 0 && hit(e.x(), e.y(), prevX, prevY, prevW, prevH)) {
            selectedIndex = (selectedIndex - 1 + lastMatchCount) % lastMatchCount;
            return true;
        }
        if (lastMatchCount > 1 && nextW > 0 && hit(e.x(), e.y(), nextX, nextY, nextW, nextH)) {
            selectedIndex = (selectedIndex + 1) % lastMatchCount;
            return true;
        }
        if (btn1Price > 0L && btn1W > 0 && hit(e.x(), e.y(), btn1X, btn1Y, btn1W, btn1H)) {
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(Long.toString(btn1Price));
                copied1Until = System.currentTimeMillis() + 1_500L;
                SkyAhLog.add("relist: copied price " + btn1Price);
            }
            return true;
        }
        if (btn2Price > 0L && btn2W > 0 && hit(e.x(), e.y(), btn2X, btn2Y, btn2W, btn2H)) {
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(Long.toString(btn2Price));
                copied2Until = System.currentTimeMillis() + 1_500L;
                SkyAhLog.add("relist: copied target price " + btn2Price);
            }
            return true;
        }
        return false;
    }

    private static final Pattern MENU_ITEM_RE = Pattern.compile("^Item:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MENU_PRICE_RE = Pattern.compile("^(?:Item price|Starting bid):\\s*([0-9][0-9,]*)\\s*coins", Pattern.CASE_INSENSITIVE);
    private static final Pattern MENU_FEE_RE = Pattern.compile("^Creation fee:\\s*([0-9][0-9,]*)\\s*coins", Pattern.CASE_INSENSITIVE);
    private static final Pattern MENU_DUR_RE = Pattern.compile("^Auction duration:\\s*(\\d+)\\s*(Hour|Day)", Pattern.CASE_INSENSITIVE);

    record MenuPricing(String itemName, Long enteredPrice, Long creationFee, int durationHours) {
        static final MenuPricing EMPTY = new MenuPricing(null, null, null, 6);
    }

    record View(String itemName, PurchaseBook.Match match, int matchIndex, Long liveLbin, Long median, Long localEst,
                boolean baseLbinMismatch, boolean showCompsBtn, boolean usingEntered, boolean lowPriceWarn, boolean hasClaimTax,
                long evalPrice, long recommended, long lbinCopy, long targetCopy, long fee, Long netProfit, Double netPct,
                List<FormattedCharSequence> nameLines, int nameDraw, int totalTracked, int h) {
        boolean dualCopy() {
            return lbinCopy > 0L && targetCopy > 0L && lbinCopy != targetCopy;
        }
    }

    record Layout(int btnY, int compsBtnY, int listBtnY, int prevX, int prevW, int nextX, int nextW, int headerY) {
    }

    static View sampleView(Font font) {
        PurchaseBook.Entry sample = new PurchaseBook.Entry(
                null, "HYPERION", "Heroic Hyperion", 1_620_000_000L, 1_725_000_000L, 1_700_000_000L,
                null, System.currentTimeMillis(), "mod");
        return buildView(font, sample.name, sample.eaId, new PurchaseBook.Match(sample, 1, true, false), 0,
                1_705_000_000L, 1_715_000_000L, 4, MenuPricing.EMPTY, false, null);
    }

    static View buildView(Font font, String itemName, PurchaseBook.Match match, int matchIndex,
                          Long liveLbin, Long median) {
        return buildView(font, itemName, match != null ? match.entry().eaId : null, match, matchIndex,
                liveLbin, median, 0, MenuPricing.EMPTY, false, null);
    }

    static View buildView(Font font, String itemName, PurchaseBook.Match match, int matchIndex,
                          Long liveLbin, Long median, int totalTracked) {
        return buildView(font, itemName, match != null ? match.entry().eaId : null, match, matchIndex,
                liveLbin, median, totalTracked, MenuPricing.EMPTY, false, null);
    }

    static View buildView(Font font, String itemName, String itemKey, PurchaseBook.Match match, int matchIndex,
                          Long liveLbin, Long median, int totalTracked, MenuPricing menuPricing) {
        return buildView(font, itemName, itemKey, match, matchIndex, liveLbin, median, totalTracked,
                menuPricing, false, null);
    }

    static View buildView(Font font, String itemName, String itemKey, PurchaseBook.Match match, int matchIndex,
                          Long liveLbin, Long median, int totalTracked, MenuPricing menuPricing,
                          boolean itemHasUpgrades, Long localEst) {
        MenuPricing mp = menuPricing == null ? MenuPricing.EMPTY : menuPricing;
        String name = itemName == null || itemName.isEmpty() ? "Item" : AhSensor.plain(itemName).trim();
        List<FormattedCharSequence> nameLines = font.split(Component.literal(name).withStyle(ChatFormatting.GOLD), W - 12);
        int nameDraw = Math.min(nameLines.size(), 2);
        Long target = match != null ? match.entry().targetSell : null;
        String effKey = itemKey != null && !itemKey.isBlank() ? itemKey
                : (match != null ? match.entry().eaId : null);
        boolean baseLbinMismatch = HypixelFees.isBaseLbinIncompatible(effKey, target, liveLbin, itemHasUpgrades, localEst);
        long rec = HypixelFees.recommendedPrice(effKey, target, liveLbin, median, itemHasUpgrades, localEst);
        long lbinCopy = (!baseLbinMismatch && liveLbin != null && liveLbin > 0L) ? HypixelFees.undercut(liveLbin) : 0L;
        long targetCopy = target != null && target > 0L ? target : 0L;
        boolean showCompsBtn = rec <= 0L && effKey != null && !effKey.isBlank();

        Long entered = mp.enteredPrice();
        boolean usingEntered = entered != null && entered > 0L && (entered > 500L || (rec > 0L && rec <= 1_000L));
        long evalPrice = usingEntered ? entered : rec;
        int durHrs = mp.durationHours() > 0 ? mp.durationHours() : 6;
        long fee;
        if (evalPrice <= 0L) {
            fee = 0L;
        } else if (usingEntered && mp.creationFee() != null && mp.creationFee() > 0L) {
            fee = mp.creationFee() + HypixelFees.claimTax(evalPrice);
        } else {
            fee = HypixelFees.totalTax(evalPrice, durHrs);
        }
        boolean hasClaimTax = evalPrice > 1_000_000L;
        boolean lowPriceWarn = usingEntered && (
                (match != null && match.entry().buyPrice > 0L && evalPrice < Math.round(match.entry().buyPrice * 0.6))
                || (rec > 0L && evalPrice < Math.round(rec * 0.55))
                || (localEst != null && localEst > 0L && evalPrice < Math.round(localEst * 0.60)));
        Long profit = null;
        Double pct = null;
        if (match != null && match.entry().buyPrice > 0L && evalPrice > 0L) {
            profit = evalPrice - match.entry().buyPrice - fee;
            pct = profit * 100.0 / match.entry().buyPrice;
        }
        int rows = 0;
        if (match != null) {
            rows++;
            if (target != null && target > 0L) {
                rows++;
            }
        } else {
            rows++;
        }
        if (baseLbinMismatch && localEst != null && localEst > 0L) {
            rows++;
        }
        if (liveLbin != null && liveLbin > 0L) {
            rows++;
        }
        if (median != null && median > 0L) {
            rows++;
        }
        if (evalPrice > 0L) {
            rows += 2;
        }
        int profitBlock = profit != null ? 18 : 0;
        int actionBlock = (rec > 0L || showCompsBtn) ? 18 : 0;
        int listBlock = totalTracked > 0 ? 17 : 0;
        int h = 24 + nameDraw * 11 + rows * 12 + profitBlock + actionBlock + listBlock + 6;
        return new View(name, match, matchIndex, liveLbin, median, localEst, baseLbinMismatch, showCompsBtn,
                usingEntered, lowPriceWarn, hasClaimTax, evalPrice, rec, lbinCopy, targetCopy, fee, profit, pct,
                nameLines, nameDraw, totalTracked, h);
    }

    static boolean hasItemModifiers(String itemKey, JsonObject ea, int stackCount) {
        if (stackCount > 1) {
            return true;
        }
        String up = itemKey == null ? "" : itemKey.toUpperCase(Locale.ROOT);
        if (up.equals("PET") || up.startsWith("PET_")) {
            return true;
        }
        if (ea == null || ea.size() == 0) {
            return false;
        }
        if (ea.has("petInfo")) {
            return true;
        }
        for (String numKey : new String[] {
                "rarity_upgrades", "upgrade_level", "dungeon_item_level", "hot_potato_count",
                "ethermerge", "ethertrans", "art_of_war_count", "artOfPeaceApplied",
                "farming_for_dummies_count", "tuned_transmission", "wood_singularity_count",
                "polarvoid", "divan_powder_coating", "new_years_cake", "mana_disintegrator_count",
                "jalapeno_count", "wet_book_count", "is_shiny", "winning_bid", "additional_coins"
        }) {
            if (positiveOrTrue(ea.get(numKey))) {
                return true;
            }
        }
        for (String strKey : new String[] {
                "modifier", "dye_item", "skin", "talisman_enrichment", "power_ability_scroll",
                "drill_part_engine", "drill_part_fuel_tank", "drill_part_upgrade_module",
                "hook", "line", "sinker"
        }) {
            if (nonEmptyStr(ea.get(strKey))) {
                return true;
            }
        }
        boolean isBook = "ENCHANTED_BOOK".equals(up) || up.startsWith("ENCHANTED_BOOK_");
        if (!isBook && nonEmptyCollection(ea.get("enchantments"))) {
            return true;
        }
        for (String colKey : new String[] {
                "ability_scroll", "ability_scrolls", "gems", "gemstone_slots", "runes",
                "attributes", "booster_tiers", "boosters"
        }) {
            if (nonEmptyCollection(ea.get(colKey))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasItemModifiers(ItemStack stack, String itemKey) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        JsonObject ea = null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null && !data.isEmpty()) {
            JsonElement raw = ValueTooltip.json(data.copyTag());
            if (raw.isJsonObject()) {
                JsonObject obj = raw.getAsJsonObject();
                if (!obj.has("id") && obj.has("ExtraAttributes") && obj.get("ExtraAttributes").isJsonObject()) {
                    obj = obj.getAsJsonObject("ExtraAttributes");
                }
                ea = obj;
            }
        }
        return hasItemModifiers(itemKey, ea, Math.max(1, stack.getCount()));
    }

    private static boolean positiveOrTrue(JsonElement el) {
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return false;
        }
        var p = el.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            return p.getAsDouble() > 0.0;
        }
        if (p.isString()) {
            String s = p.getAsString().trim();
            return "true".equalsIgnoreCase(s) || (!s.isEmpty() && !"0".equals(s) && !"false".equalsIgnoreCase(s));
        }
        return false;
    }

    private static boolean nonEmptyStr(JsonElement el) {
        return el != null && el.isJsonPrimitive() && !el.getAsString().trim().isEmpty();
    }

    private static boolean nonEmptyCollection(JsonElement el) {
        if (el == null || el.isJsonNull()) {
            return false;
        }
        if (el.isJsonObject()) {
            return el.getAsJsonObject().size() > 0;
        }
        if (el.isJsonArray()) {
            return el.getAsJsonArray().size() > 0;
        }
        return false;
    }

    public static void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        btn1W = 0;
        btn1Price = 0L;
        btn2W = 0;
        btn2Price = 0L;
        prevW = 0;
        nextW = 0;
        listBtnW = 0;
        compsBtnW = 0;
        compsQuery = null;
        lastMatchCount = 0;
        queueHits = List.of();
        if (SkyAhMod.CONFIG == null || !SkyAhMod.CONFIG.isPanelShown(PanelLayout.RELIST)) {
            if (lastBox != null && lastBox.screen() == screen) {
                lastBox = null;
            }
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> cs)) {
            return;
        }
        if (!isCreateAuctionTitle(cs.getTitle().getString())) {
            if (lastBox != null && lastBox.screen() == screen) {
                lastBox = null;
            }
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (dragMode != DragMode.NONE && dragScreen == screen) {
            if (!McCompat.isMouseButtonDown(mc, dragButton)) {
                finishDrag();
            } else {
                applyDrag(screen, mouseX, mouseY);
            }
        }
        ItemStack listed = listingItem(cs);
        if (listed == null || listed.isEmpty()) {
            lastSlotKey = "";
            selectedIndex = 0;
            drawRecentQueue(cs, g, mouseX, mouseY);
            return;
        }
        String rawId = McCompat.skyblockId(listed);
        String uuid = McCompat.skyblockUuid(listed);
        String rawHover = listed.getHoverName().getString();
        List<String> slotLore = McCompat.lore(listed);
        MenuPricing menuPricing = readMenuPricing(cs);
        String resolvedName = resolveListingName(rawHover, slotLore, menuPricing.itemName(), null);
        String key = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(listed), McCompat.petInfo(listed));
        String slotKey = (uuid != null ? uuid : "") + "|" + (key != null ? key : "") + "|" + resolvedName;
        if (!slotKey.equals(lastSlotKey)) {
            lastSlotKey = slotKey;
            selectedIndex = 0;
        }

        PurchaseBook.MatchList hits = SkyAhMod.BUYS.matchForRelist(uuid, key != null ? key : rawId, resolvedName);
        PurchaseBook.Match match = null;
        int idx = 0;
        if (!hits.isEmpty()) {
            int count = hits.entries().size();
            lastMatchCount = hits.byUuid() ? 1 : count;
            idx = Math.floorMod(selectedIndex, count);
            selectedIndex = idx;
            match = new PurchaseBook.Match(hits.entries().get(idx), count, hits.byUuid(), hits.fromListed());
        }
        String displayName = resolveListingName(rawHover, slotLore, menuPricing.itemName(), match);
        lastShownEntry = match != null ? match.entry() : null;
        lastShownAt = match != null ? System.currentTimeMillis() : 0L;

        PriceCache.Lbin lb = PriceCache.lbin(key);
        PriceCache.AhStats ah = PriceCache.ah(key);
        Long liveLbin = PriceCache.resolveLowestBin(lb, ah);
        Long median = ah != null ? ah.dayMedian() : null;
        String effKey = key != null ? key : rawId;
        LocalValueCalc.Result localRes = ValueTooltip.peekEstimate(listed);
        Long localEst = localRes != null && localRes.estimate() != null && localRes.estimate() > 0L
                ? localRes.estimate() : null;
        boolean itemHasUpgrades = hasItemModifiers(listed, effKey)
                || (localRes != null && (localRes.pet() || localRes.upgradesCost() > 0L || localRes.count() > 1L));

        Font font = mc.font;
        View view = buildView(font, displayName, effKey, match, idx, liveLbin, median,
                SkyAhMod.BUYS.totalCount(), menuPricing, itemHasUpgrades, localEst);
        PanelLayout.Place p = place();
        float sc = PanelScale.effective(p.scale, McCompat.guiScale(mc));
        int rows = cs.getMenu().slots.size() / 9;
        int[] def = PanelLayout.relistDefault(screen.width, screen.height, rows, sc, W);
        int[] at = PanelLayout.place(p, PanelLayout.units(screen.width, sc), PanelLayout.units(screen.height, sc),
                W, view.h(), def[0], def[1]);

        McCompat.pushScale(g, sc);
        try {
            Layout lay = paint(g, font, view, at[0], at[1], true);
            if (lay.prevW() > 0) {
                prevX = (int) Math.floor(lay.prevX() * sc);
                prevY = (int) Math.floor(lay.headerY() * sc);
                prevW = (int) Math.ceil(lay.prevW() * sc);
                prevH = (int) Math.ceil(11 * sc);
                nextX = (int) Math.floor(lay.nextX() * sc);
                nextY = prevY;
                nextW = (int) Math.ceil(lay.nextW() * sc);
                nextH = prevH;
            }
            if (lay.btnY() >= 0 && view.recommended() > 0L) {
                if (view.dualCopy()) {
                    int halfW = (W - 12 - 4) / 2;
                    btn1X = (int) Math.floor((at[0] + 6) * sc);
                    btn1Y = (int) Math.floor(lay.btnY() * sc);
                    btn1W = (int) Math.ceil(halfW * sc);
                    btn1H = (int) Math.ceil(14 * sc);
                    btn1Price = view.lbinCopy();

                    btn2X = (int) Math.floor((at[0] + 6 + halfW + 4) * sc);
                    btn2Y = btn1Y;
                    btn2W = (int) Math.ceil((W - 12 - halfW - 4) * sc);
                    btn2H = btn1H;
                    btn2Price = view.targetCopy();
                } else {
                    btn1X = (int) Math.floor((at[0] + 6) * sc);
                    btn1Y = (int) Math.floor(lay.btnY() * sc);
                    btn1W = (int) Math.ceil((W - 12) * sc);
                    btn1H = (int) Math.ceil(14 * sc);
                    btn1Price = view.recommended();
                }
            } else if (lay.compsBtnY() >= 0 && effKey != null && !effKey.isBlank()) {
                compsBtnX = (int) Math.floor((at[0] + 6) * sc);
                compsBtnY = (int) Math.floor(lay.compsBtnY() * sc);
                compsBtnW = (int) Math.ceil((W - 12) * sc);
                compsBtnH = (int) Math.ceil(14 * sc);
                compsQuery = ItemDetailClient.fromStack(listed, effKey, displayName);
            }
            if (lay.listBtnY() >= 0) {
                listBtnX = (int) Math.floor((at[0] + 6) * sc);
                listBtnY = (int) Math.floor(lay.listBtnY() * sc);
                listBtnW = (int) Math.ceil((W - 12) * sc);
                listBtnH = (int) Math.ceil(13 * sc);
            }
        } finally {
            McCompat.popScale(g);
        }
        drawHoverFrame(screen, g, font, at[0], at[1], view.h(), sc, mouseX, mouseY);
    }

    private static void drawRecentQueue(AbstractContainerScreen<?> cs, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        List<PurchaseBook.Entry> recent = SkyAhMod.BUYS.recentAll(QUEUE_MAX);
        if (recent.isEmpty()) {
            if (lastBox != null && lastBox.screen() == cs) {
                lastBox = null;
            }
            return;
        }
        int total = SkyAhMod.BUYS.totalCount();
        int open = SkyAhMod.BUYS.size();
        int rowH = 22;
        int h = 22 + recent.size() * rowH + 20;

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PanelLayout.Place p = place();
        float sc = PanelScale.effective(p.scale, McCompat.guiScale(mc));
        int rows = cs.getMenu().slots.size() / 9;
        int[] def = PanelLayout.relistDefault(cs.width, cs.height, rows, sc, W);
        int[] at = PanelLayout.place(p, PanelLayout.units(cs.width, sc), PanelLayout.units(cs.height, sc),
                W, h, def[0], def[1]);
        int x = at[0];
        int y = at[1];

        long now = System.currentTimeMillis();
        List<QueueHit> hits = new ArrayList<>(recent.size());

        McCompat.pushScale(g, sc);
        try {
            g.fill(x, y, x + W, y + h, 0xC8101216);
            g.fill(x, y, x + W, y + 1, 0x80FFAA00);
            g.fill(x, y + h - 1, x + W, y + h, 0x60FFFFFF);

            g.text(font, Component.literal("Recent buys").withStyle(ChatFormatting.AQUA), x + 6, y + 6, 0xFFFFFFFF);
            String countTag = open > 0 ? (open + " open") : (total + " saved");
            g.text(font, Component.literal(countTag).withStyle(open > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY),
                    x + W - 6 - font.width(countTag), y + 6, 0xFFFFFFFF);

            int ry = y + 20;
            for (PurchaseBook.Entry e : recent) {
                PriceCache.Lbin lb = e.eaId == null ? null : PriceCache.lbin(e.eaId);
                PriceCache.AhStats ah = e.eaId == null ? null : PriceCache.ah(e.eaId);
                Long liveLbin = PriceCache.resolveLowestBin(lb, ah);
                Long median = ah != null ? ah.dayMedian() : null;
                long rec = SkyAhBuysScreen.recommendedFor(e, liveLbin, median);
                boolean copied = e == queueCopiedEntry && now < queueCopiedUntil;

                g.fill(x + 4, ry, x + W - 4, ry + rowH - 2, copied ? 0x991F5A34 : 0x661B202A);
                String tag = e.listed ? "LIST" : SkyAhBuysScreen.formatAge(Math.max(0L, now - e.boughtAt));
                int tagW = font.width(tag);
                String name = e.name == null || e.name.isBlank() ? (e.eaId != null ? e.eaId : "Item") : e.name;
                int maxNameW = W - 18 - tagW;
                String shownName = font.width(name) <= maxNameW ? name
                        : font.plainSubstrByWidth(name, Math.max(12, maxNameW - 6)) + "..";
                g.text(font, Component.literal(shownName).withStyle(e.listed ? ChatFormatting.GRAY : ChatFormatting.GOLD),
                        x + 6, ry + 2, 0xFFFFFFFF);
                g.text(font, Component.literal(tag).withStyle(e.listed ? ChatFormatting.DARK_GRAY : ChatFormatting.GRAY),
                        x + W - 6 - tagW, ry + 2, 0xFFFFFFFF);

                if (copied) {
                    String msg = "Copied " + FlipChat.fmt(rec) + "!";
                    g.text(font, Component.literal(msg).withStyle(ChatFormatting.GREEN), x + 6, ry + 11, 0xFFFFFFFF);
                } else {
                    String prices = FlipChat.fmt(e.buyPrice) + (rec > 0L ? " -> " + FlipChat.fmt(rec) : "");
                    g.text(font, Component.literal(prices).withStyle(ChatFormatting.WHITE), x + 6, ry + 11, 0xFFFFFFFF);
                    if (rec > 0L && e.buyPrice > 0L) {
                        long net = HypixelFees.netProfit(e.buyPrice, rec);
                        String netStr = FlipChat.signed(net);
                        g.text(font, Component.literal(netStr)
                                        .withStyle(net >= 0L ? ChatFormatting.GREEN : ChatFormatting.RED),
                                x + W - 6 - font.width(netStr), ry + 11, 0xFFFFFFFF);
                    }
                }
                if (rec > 0L) {
                    hits.add(new QueueHit(e, rec,
                            (int) Math.floor((x + 4) * sc),
                            (int) Math.floor(ry * sc),
                            (int) Math.ceil((W - 8) * sc),
                            (int) Math.ceil((rowH - 2) * sc)));
                }
                ry += rowH;
            }

            int by = ry + 2;
            drawActionBtn(g, font, x + 6, by, W - 12, 13, "All buys (" + total + ")...", false);
            listBtnX = (int) Math.floor((x + 6) * sc);
            listBtnY = (int) Math.floor(by * sc);
            listBtnW = (int) Math.ceil((W - 12) * sc);
            listBtnH = (int) Math.ceil(13 * sc);
        } finally {
            McCompat.popScale(g);
        }
        queueHits = hits;
        drawHoverFrame(cs, g, font, x, y, h, sc, mouseX, mouseY);
    }

    static Layout paint(GuiGraphicsExtractor g, Font font, View v, int x, int y, boolean interactive) {
        int h = v.h();
        g.fill(x, y, x + W, y + h, 0xC8101216);
        g.fill(x, y, x + W, y + 1, 0x80FFAA00);
        g.fill(x, y + h - 1, x + W, y + h, 0x60FFFFFF);

        g.text(font, Component.literal("SkyAH Relist").withStyle(ChatFormatting.AQUA), x + 6, y + 6, 0xFFFFFFFF);
        int pX = 0, pW = 0, nX = 0, nW = 0;
        if (v.match() != null) {
            if (!v.match().byUuid() && v.match().sameItemCount() > 1) {
                String countStr = (v.matchIndex() + 1) + "/" + v.match().sameItemCount();
                String prevStr = "< ";
                String nextStr = " >";
                int cw = font.width(countStr);
                int pw = font.width(prevStr);
                int nw = font.width(nextStr);
                nX = x + W - 6 - nw;
                nW = nw + 2;
                int cx = nX - cw;
                pX = cx - pw;
                pW = pw + 2;
                g.text(font, Component.literal(prevStr).withStyle(ChatFormatting.GOLD), pX, y + 6, 0xFFFFFFFF);
                g.text(font, Component.literal(countStr).withStyle(ChatFormatting.YELLOW), cx, y + 6, 0xFFFFFFFF);
                g.text(font, Component.literal(nextStr).withStyle(ChatFormatting.GOLD), nX, y + 6, 0xFFFFFFFF);
            } else {
                String tag = v.match().fromListed() ? "RELIST" : (v.match().byUuid() ? "UUID" : "MATCH");
                ChatFormatting tc = v.match().fromListed() ? ChatFormatting.GOLD
                        : (v.match().byUuid() ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
                g.text(font, Component.literal(tag).withStyle(tc), x + W - 6 - font.width(tag), y + 6, 0xFFFFFFFF);
            }
        }

        int ly = y + 18;
        for (int i = 0; i < v.nameDraw(); i++) {
            g.text(font, v.nameLines().get(i), x + 6, ly, 0xFFFFFFFF);
            ly += 11;
        }
        ly += 2;

        if (v.match() != null) {
            ly = row(g, font, x, ly, "Bought", FlipChat.fmt(v.match().entry().buyPrice), ChatFormatting.WHITE);
            if (v.match().entry().targetSell != null && v.match().entry().targetSell > 0L) {
                ly = row(g, font, x, ly, "Target", FlipChat.fmt(v.match().entry().targetSell), ChatFormatting.AQUA);
            }
        } else {
            ly = row(g, font, x, ly, "Bought", "not tracked", ChatFormatting.DARK_GRAY);
        }
        if (v.baseLbinMismatch() && v.localEst() != null && v.localEst() > 0L) {
            ly = row(g, font, x, ly, "SkyAH Est", FlipChat.fmt(v.localEst()), ChatFormatting.AQUA);
        }
        if (v.liveLbin() != null && v.liveLbin() > 0L) {
            ly = row(g, font, x, ly, v.baseLbinMismatch() ? "Base LBIN" : "LBIN",
                    FlipChat.fmt(v.liveLbin()), v.baseLbinMismatch() ? ChatFormatting.DARK_GRAY : ChatFormatting.WHITE);
        }
        if (v.median() != null && v.median() > 0L) {
            ly = row(g, font, x, ly, v.baseLbinMismatch() ? "Base 24h" : "24h Med",
                    FlipChat.fmt(v.median()), v.baseLbinMismatch() ? ChatFormatting.DARK_GRAY : ChatFormatting.GRAY);
        }
        if (v.evalPrice() > 0L) {
            String priceLbl = v.usingEntered() ? "Your price" : "List at";
            ChatFormatting priceCol = v.lowPriceWarn() ? ChatFormatting.RED : ChatFormatting.GOLD;
            String priceVal = FlipChat.fmt(v.evalPrice()) + (v.lowPriceWarn() ? " !" : "");
            ly = row(g, font, x, ly, priceLbl, priceVal, priceCol);
            String feeLbl = v.hasClaimTax() ? "Fee (list+tax)" : "AH fee (list)";
            ly = row(g, font, x, ly, feeLbl, "-" + FlipChat.fmt(v.fee()), ChatFormatting.GRAY);
        }
        if (v.netProfit() != null && v.netPct() != null) {
            g.fill(x + 6, ly + 1, x + W - 6, ly + 2, 0x50FFFFFF);
            ly += 5;
            ChatFormatting pc = v.netProfit() >= 0L ? ChatFormatting.GREEN : ChatFormatting.RED;
            ly = row(g, font, x, ly, "Net", FlipChat.signed(v.netProfit()) + " (" + FlipChat.pctText(v.netPct()) + ")", pc);
        }
        int btnY = -1;
        int compsY = -1;
        if (v.recommended() > 0L) {
            btnY = ly + 2;
            long now = System.currentTimeMillis();
            if (v.dualCopy()) {
                int halfW = (W - 12 - 4) / 2;
                int rightW = W - 12 - halfW - 4;
                boolean c1 = interactive && now < copied1Until;
                boolean c2 = interactive && now < copied2Until;
                drawActionBtn(g, font, x + 6, btnY, halfW, 14,
                        c1 ? "Copied!" : "LBIN " + FlipChat.fmt(v.lbinCopy()), c1);
                drawActionBtn(g, font, x + 6 + halfW + 4, btnY, rightW, 14,
                        c2 ? "Copied!" : "Tgt " + FlipChat.fmt(v.targetCopy()), c2);
            } else {
                boolean c1 = interactive && now < copied1Until;
                drawActionBtn(g, font, x + 6, btnY, W - 12, 14,
                        c1 ? "Copied!" : "Copy " + FlipChat.fmt(v.recommended()), c1);
            }
            ly = btnY + 16;
        } else if (v.showCompsBtn()) {
            compsY = ly + 2;
            drawActionBtn(g, font, x + 6, compsY, W - 12, 14, "Check Comps [G]", false);
            ly = compsY + 16;
        }
        int listY = -1;
        if (v.totalTracked() > 0) {
            listY = ly + 2;
            drawActionBtn(g, font, x + 6, listY, W - 12, 13, "Recent buys (" + v.totalTracked() + ")", false);
        }
        return new Layout(btnY, compsY, listY, pX, pW, nX, nW, y + 5);
    }

    private static void drawActionBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                      String label, boolean copied) {
        g.fill(x, y, x + w, y + h, copied ? 0xFF1F6F3D : 0xFF28303D);
        g.fill(x, y, x + w, y + 1, 0x80FFFFFF);
        String text = font.width(label) <= w - 4 ? label : font.plainSubstrByWidth(label, Math.max(8, w - 4));
        g.text(font, Component.literal(text).withStyle(copied ? ChatFormatting.GREEN : ChatFormatting.YELLOW),
                x + (w - font.width(text)) / 2, y + (h - 8) / 2, 0xFFFFFFFF);
    }

    static String resolveListingName(String hoverName, List<String> slotLore, String menuItemName,
                                     PurchaseBook.Match match) {
        String plain = hoverName == null ? "" : AhSensor.plain(hoverName).trim();
        String up = plain.toUpperCase(Locale.ROOT);
        boolean wrapper = plain.isEmpty() || up.startsWith("AUCTION FOR") || up.startsWith("BUYING ITEM");
        if (!wrapper) {
            return plain;
        }
        if (menuItemName != null && !menuItemName.isBlank()) {
            return AhSensor.plain(menuItemName).trim();
        }
        if (slotLore != null) {
            for (String line : slotLore) {
                String p = line == null ? "" : AhSensor.plain(line).trim();
                if (p.isEmpty() || p.startsWith("---") || p.startsWith("Click ") || p.startsWith("This item")) {
                    continue;
                }
                return p;
            }
        }
        if (match != null && match.entry().name != null && !match.entry().name.isBlank()) {
            return AhSensor.plain(match.entry().name).trim();
        }
        return plain.isEmpty() ? "Item" : plain;
    }

    static MenuPricing parseMenuPricing(List<String> confirmLore) {
        if (confirmLore == null || confirmLore.isEmpty()) {
            return MenuPricing.EMPTY;
        }
        String itemName = null;
        Long enteredPrice = null;
        Long creationFee = null;
        int durationHours = 6;
        for (String line : confirmLore) {
            if (line == null || line.isBlank()) {
                continue;
            }
            String p = AhSensor.plain(line).trim();
            if (itemName == null) {
                Matcher mi = MENU_ITEM_RE.matcher(p);
                if (mi.find()) {
                    itemName = mi.group(1).trim();
                    continue;
                }
            }
            if (enteredPrice == null) {
                Matcher mp = MENU_PRICE_RE.matcher(p);
                if (mp.find()) {
                    enteredPrice = parseCoins(mp.group(1));
                    continue;
                }
            }
            if (creationFee == null) {
                Matcher mf = MENU_FEE_RE.matcher(p);
                if (mf.find()) {
                    creationFee = parseCoins(mf.group(1));
                    continue;
                }
            }
            Matcher md = MENU_DUR_RE.matcher(p);
            if (md.find()) {
                try {
                    int n = Integer.parseInt(md.group(1));
                    String unit = md.group(2).toLowerCase(Locale.ROOT);
                    durationHours = unit.startsWith("day") ? n * 24 : n;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return new MenuPricing(itemName, enteredPrice, creationFee, durationHours);
    }

    private static Long parseCoins(String digits) {
        if (digits == null) {
            return null;
        }
        try {
            long v = Long.parseLong(digits.replace(",", ""));
            return v > 0L ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static MenuPricing readMenuPricing(AbstractContainerScreen<?> cs) {
        List<Slot> slots = cs.getMenu().slots;
        int limit = Math.min(slots.size(), 54);
        for (int i = 18; i < limit; i++) {
            ItemStack st = slots.get(i).getItem();
            if (st == null || st.isEmpty()) {
                continue;
            }
            String title = AhSensor.plain(st.getHoverName().getString()).trim();
            if (title.equalsIgnoreCase("Create BIN Auction") || title.equalsIgnoreCase("Create Auction")) {
                return parseMenuPricing(McCompat.lore(st));
            }
        }
        return MenuPricing.EMPTY;
    }

    private static ItemStack listingItem(AbstractContainerScreen<?> cs) {
        List<Slot> slots = cs.getMenu().slots;
        if (slots.size() <= LISTING_SLOT) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slots.get(LISTING_SLOT).getItem();
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        String name = AhSensor.plain(stack.getHoverName().getString()).trim();
        if (name.isEmpty() || name.contains("Click an item") || name.contains("Auction Item")) {
            return ItemStack.EMPTY;
        }
        return stack;
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static int row(GuiGraphicsExtractor g, Font font, int x, int y, String label, String val, ChatFormatting col) {
        g.text(font, Component.literal(label).withStyle(ChatFormatting.GRAY), x + 6, y, 0xFFFFFFFF);
        g.text(font, Component.literal(val).withStyle(col), x + W - 6 - font.width(val), y, 0xFFFFFFFF);
        return y + 12;
    }
}
