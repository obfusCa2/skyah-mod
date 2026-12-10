package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SkyAhPanel {
    private static volatile Flip pending = null;
    private static volatile long pendingAt = 0L;
    private static volatile String pendingUuid = null;
    private static final long MAX_AGE_MS = 3 * 60_000L;
    static final int MAX_OPENED = 24;
    static final long OPENED_TTL_MS = 30 * 60_000L;

    static final class OpenedDeal {
        final Flip flip;
        String itemUuid;
        final long openedAt;

        OpenedDeal(Flip flip, String itemUuid, long openedAt) {
            this.flip = flip;
            this.itemUuid = itemUuid;
            this.openedAt = openedAt;
        }
    }

    private static final List<OpenedDeal> RECENT_OPENED = new ArrayList<>();

    private static Screen activeScreen;
    private static Flip activeFlip;
    private static String activeBaseId;
    private static String activeBaseName;
    private static int sparkX, sparkY, sparkW, sparkH;
    private static int chartX, chartY, chartW, chartH;
    private static int reportX, reportY, reportW, reportH;

    private static AhHistoryModel.History cachedSparkHist;
    private static long cachedSparkBuy;
    private static long cachedSparkSell;
    private static AhHistoryModel.Sparkline cachedSpark;
    private static List<FormattedCharSequence> cachedSparkTip = List.of();

    private record Box(Screen screen, int x, int y, int w, int h, int left, int top, int right, int bottom,
                       float sc, int screenW, int screenH) {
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

    private SkyAhPanel() {
    }

    static void screenOpened(Screen screen) {
        clearHitboxes();
    }

    private static void clearHitboxes() {
        activeScreen = null;
        activeFlip = null;
        activeBaseId = null;
        activeBaseName = null;
        sparkW = 0;
        chartW = 0;
        reportW = 0;
        lastBox = null;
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

    private static void applyDrag(Screen screen, double mx, double my) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        Box b = lastBox;
        if (cfg == null || b == null || b.screen() != screen) {
            return;
        }
        int guiScale = McCompat.guiScale(Minecraft.getInstance());
        PanelLayout.Place edit = PanelLayout.edit(cfg.panels, PanelLayout.DEAL);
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
        if (activeScreen == screen) {
            clearHitboxes();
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
            SkyAhLog.add("panel " + (ended == DragMode.RESIZE ? "resized" : "moved") + ": "
                    + PanelLayout.describe(cfg.panels));
        }
    }

    static boolean handleClick(Minecraft mc, Screen screen, MouseButtonEvent e) {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || screen == null || screen != activeScreen || activeBaseId == null) {
            return false;
        }
        AbstractContainerMenu menu = screen instanceof AbstractContainerScreen<?> cs ? cs.getMenu() : null;
        if ((chartW > 0 && hit(e.x(), e.y(), chartX, chartY, chartW, chartH))
                || (sparkW > 0 && hit(e.x(), e.y(), sparkX, sparkY, sparkW, sparkH))) {
            if (mc != null) {
                ItemStack slotStack = menu != null && menu.slots.size() > BinOverlayLogic.ITEM_SLOT
                        ? menu.slots.get(BinOverlayLogic.ITEM_SLOT).getItem() : null;
                ItemDetailClient.ItemQuery q = ItemDetailClient.fromFlip(activeFlip, slotStack, activeBaseId, activeBaseName);
                mc.setScreenAndShow(new AhHistoryScreen(screen, menu, q));
            }
            return true;
        }
        if (reportW > 0 && hit(e.x(), e.y(), reportX, reportY, reportW, reportH)) {
            if (mc != null) {
                mc.setScreenAndShow(new SkyAhReportScreen(screen, menu, activeBaseId, activeBaseName, activeFlip));
            }
            return true;
        }
        return false;
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static final Pattern PET_NAME_RE = Pattern.compile("\\[Lvl\\s+\\d{1,3}\\]\\s*(.+)");

    static boolean isGenericEaId(String id) {
        if (id == null) {
            return true;
        }
        return switch (id.toUpperCase(Locale.ROOT)) {
            case "PET", "ENCHANTED_BOOK", "RUNE", "POTION", "ATTRIBUTE_SHARD" -> true;
            default -> false;
        };
    }

    static String petIdFromDisplayName(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            return null;
        }
        String plain = AhSensor.plain(displayName).trim();
        Matcher m = PET_NAME_RE.matcher(plain);
        if (!m.find()) {
            return null;
        }
        String tail = m.group(1).trim();

        StringBuilder sb = new StringBuilder();
        boolean prevUs = false;
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(Character.toUpperCase(c));
                prevUs = false;
            } else if ((c == ' ' || c == '_' || c == '-') && !sb.isEmpty() && !prevUs) {
                sb.append('_');
                prevUs = true;
            }
        }
        while (!sb.isEmpty() && sb.charAt(sb.length() - 1) == '_') {
            sb.setLength(sb.length() - 1);
        }
        if (sb.isEmpty()) {
            return null;
        }
        return ModReportLogic.cleanEaId("PET_" + sb);
    }

    static String resolveBaseId(Flip f, AbstractContainerMenu menu) {
        ItemStack slotStack = menu != null && menu.slots.size() > BinOverlayLogic.ITEM_SLOT
                ? menu.slots.get(BinOverlayLogic.ITEM_SLOT).getItem() : null;
        return resolveBaseId(f, slotStack);
    }

    static String resolveBaseId(Flip f, ItemStack slotStack) {
        if (f != null && f.eaId != null) {
            String clean = ModReportLogic.cleanEaId(f.eaId);
            if (clean != null && !isGenericEaId(clean)) {
                return clean;
            }
        }
        if (slotStack != null && !slotStack.isEmpty()) {
            String key = PriceCache.normalizeItemKey(
                    McCompat.skyblockId(slotStack), McCompat.enchantments(slotStack), McCompat.petInfo(slotStack));
            String clean = ModReportLogic.cleanEaId(key);
            if (clean != null && !isGenericEaId(clean)) {
                return clean;
            }
        }
        if (f != null && f.name != null) {
            String petId = petIdFromDisplayName(f.name);
            if (petId != null) {
                return petId;
            }
        }
        if (slotStack != null && !slotStack.isEmpty()) {
            String petId = petIdFromDisplayName(slotStack.getHoverName().getString());
            if (petId != null) {
                return petId;
            }
        }
        return null;
    }

    static String resolveBaseName(String baseId, Flip f) {
        if (f != null && f.name != null && !f.name.isBlank()) {
            String clean = PriceCache.cleanDisplayName(f.name);
            if (clean.contains("[Lvl ")) {
                return clean;
            }
        }
        PriceCache.AhStats meta = baseId == null ? null : PriceCache.ah(baseId);
        if (meta != null && meta.name() != null && !meta.name().isBlank()) {
            return meta.name();
        }
        if (f != null && f.name != null && !f.name.isBlank()) {
            return PriceCache.cleanDisplayName(f.name);
        }
        return baseId == null ? "Item" : baseId;
    }

    public static void setPending(Flip flip) {
        long now = System.currentTimeMillis();
        pending = flip;
        pendingAt = now;
        pendingUuid = null;
        if (flip != null) {
            recordOpened(flip, now);
        }
    }

    public static void clear() {
        pending = null;
        pendingUuid = null;
        synchronized (RECENT_OPENED) {
            RECENT_OPENED.clear();
        }
    }

    static void recordOpened(Flip flip, long now) {
        if (flip == null) {
            return;
        }
        synchronized (RECENT_OPENED) {
            String keptUuid = null;
            Iterator<OpenedDeal> it = RECENT_OPENED.iterator();
            while (it.hasNext()) {
                OpenedDeal d = it.next();
                if (now - d.openedAt > OPENED_TTL_MS) {
                    it.remove();
                } else if (flip.auctionId != null && flip.auctionId.equals(d.flip.auctionId)) {
                    if (d.itemUuid != null) {
                        keptUuid = d.itemUuid;
                    }
                    it.remove();
                }
            }
            RECENT_OPENED.add(0, new OpenedDeal(flip, keptUuid, now));
            while (RECENT_OPENED.size() > MAX_OPENED) {
                RECENT_OPENED.remove(RECENT_OPENED.size() - 1);
            }
        }
    }

    static Flip matchOpened(String slotUuid, String slotName, long slotPrice, long now) {
        String u = PurchaseBook.normUuid(slotUuid);
        String want = normalized(slotName);
        synchronized (RECENT_OPENED) {
            RECENT_OPENED.removeIf(d -> now - d.openedAt > OPENED_TTL_MS);
            if (u != null) {
                for (OpenedDeal d : RECENT_OPENED) {
                    if (u.equals(d.itemUuid)) {
                        return d.flip;
                    }
                }
            }
            if (want.isEmpty()) {
                return null;
            }
            OpenedDeal priceHit = null;
            OpenedDeal nameHit = null;
            for (OpenedDeal d : RECENT_OPENED) {
                if (u != null && d.itemUuid != null && !u.equals(d.itemUuid)) {
                    continue;
                }
                String got = normalized(d.flip.name);
                boolean nameMatch = !got.isEmpty() && (want.equals(got)
                        || (want.length() >= 6 && got.length() >= 6 && (want.contains(got) || got.contains(want))));
                if (!nameMatch) {
                    continue;
                }
                if (slotPrice > 0L && d.flip.price == slotPrice) {
                    priceHit = d;
                    break;
                }
                if (nameHit == null) {
                    nameHit = d;
                }
            }
            OpenedDeal chosen = priceHit != null ? priceHit : nameHit;
            if (chosen != null && u != null && chosen.itemUuid == null) {
                chosen.itemUuid = u;
            }
            return chosen != null ? chosen.flip : null;
        }
    }

    static Flip findOpenedByNameAndPrice(String name, long price, long now) {
        return matchOpened(null, name, price, now);
    }

    static Flip flipFromPurchase(PurchaseBook.Entry e) {
        if (e == null || e.buyPrice <= 0L || e.targetSell == null || e.targetSell <= 0L) {
            return null;
        }
        Flip f = new Flip();
        f.auctionId = e.auctionId;
        f.eaId = e.eaId;
        f.name = e.name;
        f.nameFormatted = e.nameFormatted;
        f.price = e.buyPrice;
        f.targetSellPrice = e.targetSell;
        f.floor = e.floor;
        long net = HypixelFees.netProfit(e.buyPrice, e.targetSell);
        f.expectedProfit = net;
        f.profitPct = e.buyPrice > 0L ? (net * 100.0 / e.buyPrice) : 0.0;
        if (e.floor != null && e.floor > 0L) {
            f.floorVsTarget = e.floor < e.targetSell ? "below" : "above";
            long realTarget = Math.min(e.targetSell, e.floor);
            f.realSell = realTarget;
            f.realProfit = HypixelFees.netProfit(e.buyPrice, realTarget);
        }
        return f;
    }

    public static Flip pendingFlip() {
        Flip f = pending;
        if (f == null || System.currentTimeMillis() - pendingAt > MAX_AGE_MS) {
            return null;
        }
        return f;
    }

    static Flip recentPendingFlip(long maxAgeMs) {
        Flip f = pending;
        if (f == null || System.currentTimeMillis() - pendingAt > maxAgeMs) {
            return null;
        }
        return f;
    }

    static Flip matchForScreen(net.minecraft.world.inventory.AbstractContainerMenu menu, String slot13Uuid) {
        if (menu == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        String slotName = null;
        long slotPrice = 0L;
        if (menu.slots.size() > BinOverlayLogic.ITEM_SLOT) {
            ItemStack stack = menu.slots.get(BinOverlayLogic.ITEM_SLOT).getItem();
            if (stack != null && !stack.isEmpty()) {
                slotName = stack.getHoverName().getString();
                AhSensor.Item parsed = AhSensor.read(McCompat.lore(stack), null, slot13Uuid, stack.getCount());
                if (parsed != null) {
                    slotPrice = parsed.price();
                }
            }
        }
        Flip hit = matchOpened(slot13Uuid, slotName, slotPrice, now);
        if (hit != null) {
            String u = PurchaseBook.normUuid(slot13Uuid);
            if (hit == pending && u != null && pendingUuid == null) {
                pendingUuid = u;
            }
            return hit;
        }

        Flip f = pendingFlip();
        if (f == null) {
            return null;
        }
        String u = PurchaseBook.normUuid(slot13Uuid);
        if (u != null && pendingUuid != null) {
            return u.equals(pendingUuid) ? f : null;
        }
        if (showsItem(menu, f.name)) {
            if (u != null && pendingUuid == null) {
                pendingUuid = u;
            }
            return f;
        }
        return null;
    }

    static void observeBinSlot(AbstractContainerScreen<?> cs) {
        if (cs == null || cs.getTitle() == null || !cs.getTitle().getString().contains("BIN Auction View")) {
            return;
        }
        var slots = cs.getMenu().slots;
        if (slots.size() <= BinOverlayLogic.ITEM_SLOT) {
            return;
        }
        net.minecraft.world.item.ItemStack stack = slots.get(BinOverlayLogic.ITEM_SLOT).getItem();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        String uuid = McCompat.skyblockUuid(stack);
        String rawId = McCompat.skyblockId(stack);
        String normId = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
        String eaId = normId != null ? normId : rawId;
        String name = stack.getHoverName().getString();
        AhSensor.Item parsed = AhSensor.read(McCompat.lore(stack), eaId, uuid, stack.getCount());
        long price = parsed != null ? parsed.price() : 0L;
        Flip f = matchForScreen(cs.getMenu(), uuid);
        if (price <= 0L && f != null) {
            price = f.price;
        }
        SkyAhMod.BUYS.rememberViewed(uuid, eaId, name, price, f, System.currentTimeMillis());
    }

    public static void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        try {
            draw0(screen, g, mouseX, mouseY);
        } catch (Exception e) {
            SkyAhLog.add("panel error: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()));
        }
    }

    private static void draw0(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (screen instanceof AbstractContainerScreen<?> container) {
            observeBinSlot(container);
        }
        if (!(screen instanceof AbstractContainerScreen<?> cs) || !place().shown) {
            if (screen == activeScreen) {
                clearHitboxes();
            }
            return;
        }
        String title = screen.getTitle() == null ? "" : screen.getTitle().getString();

        if (SkyAhRelistPanel.isCreateAuctionTitle(title)
                && SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.relistPanel) {
            if (screen == activeScreen) {
                clearHitboxes();
            }
            return;
        }
        ItemStack slotStack = cs.getMenu().slots.size() > BinOverlayLogic.ITEM_SLOT
                ? cs.getMenu().slots.get(BinOverlayLogic.ITEM_SLOT).getItem()
                : ItemStack.EMPTY;
        String slotUuid = slotStack != null && !slotStack.isEmpty() ? McCompat.skyblockUuid(slotStack) : null;
        Flip f = matchForScreen(cs.getMenu(), slotUuid);
        if (f == null && AhSensor.auctionConfirmTitle(title)) {
            f = pendingFlip();
        }
        if (f == null && slotStack != null && !slotStack.isEmpty()
                && (title.contains("Auction View") || isCreateAuctionTitle(title))) {
            String rawId = McCompat.skyblockId(slotStack);
            String key = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(slotStack), McCompat.petInfo(slotStack));
            PurchaseBook.Match bought = SkyAhMod.BUYS.matchIncludingListed(
                    slotUuid, key != null ? key : rawId, slotStack.getHoverName().getString());
            if (bought != null) {
                f = flipFromPurchase(bought.entry());
            }
        }
        if (f == null) {
            Flip p = pendingFlip();
            if (screen == activeScreen) {
                clearHitboxes();
            }
            if (p != null) {
                logMiss(screen, normalized(p.name), firstItemName(cs.getMenu()));
            }
            return;
        }
        logShown(screen, f);

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int guiScale = McCompat.guiScale(mc);
        int rows = cs.getMenu().slots.size() / 9;
        String baseId = resolveBaseId(f, cs.getMenu());
        String baseName = resolveBaseName(baseId, f);
        Content c = content(font, f, System.currentTimeMillis(), baseId, true);

        if (dragMode != DragMode.NONE && dragScreen == screen) {
            if (!McCompat.isMouseButtonDown(mc, dragButton)) {
                finishDrag();
            } else {
                applyDrag(screen, mouseX, mouseY);
            }
        }

        PanelLayout.Place place = place();
        float sc = PanelScale.effective(place.scale, guiScale);
        int[] def = PanelLayout.dealDefault(screen.width, screen.height, rows, sc, W);
        int[] at = PanelLayout.place(place, PanelLayout.units(screen.width, sc), PanelLayout.units(screen.height, sc),
                W, c.h(), def[0], def[1]);
        McCompat.pushScale(g, sc);
        BoxLayout boxes;
        try {
            boxes = paint(g, font, f, c, at[0], at[1], true);
        } finally {
            McCompat.popScale(g);
        }
        int l = (int) Math.floor(at[0] * sc);
        int t = (int) Math.floor(at[1] * sc);
        int r = (int) Math.ceil((at[0] + W) * sc);
        int b = (int) Math.ceil((at[1] + c.h()) * sc);
        Box box = new Box(screen, at[0], at[1], W, c.h(), l, t, r, b, sc, screen.width, screen.height);
        lastBox = box;

        if (boxes.sparkY() >= 0) {
            sparkX = (int) Math.floor((at[0] + 6) * sc);
            sparkY = (int) Math.floor(boxes.sparkY() * sc);
            sparkW = (int) Math.ceil((W - 12) * sc);
            sparkH = (int) Math.ceil(boxes.sparkH() * sc);
            boolean sparkHovered = dragMode == DragMode.NONE && hit(mouseX, mouseY, sparkX, sparkY, sparkW, sparkH);
            NativeChartGfx.drawSparklineBox(g, guiScale,
                    (at[0] + 6) * sc, boxes.sparkY() * sc, (W - 12) * sc, boxes.sparkH() * sc,
                    c.sparkline(), sparkHovered);
            if (c.sparkline() == null) {
                String emptyMsg = AhHistoryFetcher.isDone(c.baseId(), "hour") ? "no 7d data" : "loading chart";
                NativeChartGfx.drawTextScaled(g, font,
                        Component.literal(emptyMsg).withStyle(ChatFormatting.DARK_GRAY),
                        (at[0] + 6 + (W - 12) / 2.0f) * sc - font.width(emptyMsg) * sc * 0.5f,
                        (boxes.sparkY() + (boxes.sparkH() - 8) / 2.0f) * sc, sc, 0xFFFFFFFF);
            } else if (sparkHovered && !cachedSparkTip.isEmpty()) {
                g.setTooltipForNextFrame(cachedSparkTip, mouseX, mouseY);
            }
        } else {
            sparkW = 0;
        }

        boolean active = dragMode != DragMode.NONE && dragScreen == screen;
        boolean hovered = box.hitOrCorner(mouseX, mouseY);
        if (active || hovered) {
            PanelLayout.Corner corner = active && dragMode == DragMode.RESIZE
                    ? resizeCorner
                    : PanelLayout.cornerAt(mouseX, mouseY, l, t, r, b);
            int border = active ? 0xFFFFAA00 : 0x60FFFFFF;
            drawBorder(g, l - 1, t - 1, r + 1, b + 1, border);
            drawCornerGrips(g, l, t, r, b, corner, active);
            if (active && dragMode == DragMode.RESIZE) {
                String pct = PanelScale.percent(sc);
                int pw = font.width(pct) + 6;
                int px = Math.min(screen.width - pw - 2, Math.max(2, l));
                int py = t >= 14 ? t - 13 : b + 3;
                g.fill(px, py, px + pw, py + 11, 0xD0101010);
                g.text(font, Component.literal(pct).withStyle(ChatFormatting.GOLD), px + 3, py + 2, 0xFFFFFFFF);
            }
        }

        activeScreen = screen;
        activeFlip = f;
        activeBaseId = baseId;
        activeBaseName = baseName;
        if (boxes.btnY() >= 0 && baseId != null) {
            int halfW = (W - 12 - 4) / 2;
            chartX = (int) Math.floor((at[0] + 6) * sc);
            chartY = (int) Math.floor(boxes.btnY() * sc);
            chartW = (int) Math.ceil(halfW * sc);
            chartH = (int) Math.ceil(14 * sc);
            reportX = (int) Math.floor((at[0] + 6 + halfW + 4) * sc);
            reportY = chartY;
            reportW = chartW;
            reportH = chartH;
        } else {
            chartW = 0;
            reportW = 0;
        }
    }

    static void drawBorder(GuiGraphicsExtractor g, int l, int t, int r, int b, int color) {
        g.fill(l, t, r, t + 1, color);
        g.fill(l, b - 1, r, b, color);
        g.fill(l, t, l + 1, b, color);
        g.fill(r - 1, t, r, b, color);
    }

    static void drawCornerGrips(GuiGraphicsExtractor g, int l, int t, int r, int b,
                                PanelLayout.Corner highlight, boolean active) {
        int arm = Math.max(4, Math.min(7, Math.min(r - l, b - t) / 4));
        int idle = active ? 0xCCFFAA00 : 0x99CCCCCC;
        int hot = 0xFFFFDD33;
        int cTL = highlight == PanelLayout.Corner.TOP_LEFT ? hot : idle;
        g.fill(l - 1, t - 1, l - 1 + arm, t + 1, cTL);
        g.fill(l - 1, t - 1, l + 1, t - 1 + arm, cTL);
        int cTR = highlight == PanelLayout.Corner.TOP_RIGHT ? hot : idle;
        g.fill(r + 1 - arm, t - 1, r + 1, t + 1, cTR);
        g.fill(r - 1, t - 1, r + 1, t - 1 + arm, cTR);
        int cBL = highlight == PanelLayout.Corner.BOTTOM_LEFT ? hot : idle;
        g.fill(l - 1, b - 1, l - 1 + arm, b + 1, cBL);
        g.fill(l - 1, b + 1 - arm, l + 1, b + 1, cBL);
        int cBR = highlight == PanelLayout.Corner.BOTTOM_RIGHT ? hot : idle;
        g.fill(r + 1 - arm, b - 1, r + 1, b + 1, cBR);
        g.fill(r - 1, b + 1 - arm, r + 1, b + 1, cBR);
    }

    static final int W = 150;

    static PanelLayout.Place place() {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        return PanelLayout.get(cfg == null ? null : cfg.panels, PanelLayout.DEAL);
    }

    record BoxLayout(int sparkY, int sparkH, int btnY) {
    }

    record Content(List<FormattedCharSequence> nameLines, int nameDraw, long lockLeft, boolean lockRow,
                   boolean holdRow, boolean chartRow, String baseId, AhHistoryModel.Sparkline sparkline,
                   boolean debugRow, boolean actionRow, int h) {
    }

    static Content content(Font font, Flip f, long now) {
        return content(font, f, now, resolveBaseId(f, (ItemStack) null), false);
    }

    static Content content(Font font, Flip f, long now, String baseId, boolean interactive) {
        Component name = f.nameFormatted != null && !f.nameFormatted.isBlank()
                ? FlipChat.parseLegacy(f.nameFormatted)
                : Component.literal(f.name != null ? f.name : "?");
        List<FormattedCharSequence> nameLines = font.split(name, W - 12);
        int nameDraw = Math.min(nameLines.size(), 2);

        long lockLeft = SkyAhOpenTracker.lockLeftMs(f, now);
        boolean bed = SkyAhOpenTracker.onBed(f);
        boolean lockRow = bed || lockLeft > 0L;
        boolean holdRow = lockRow && SkyAhHold.holding(f);
        boolean chartRow = baseId != null && (SkyAhMod.CONFIG == null || SkyAhMod.CONFIG.dealChart);
        AhHistoryModel.Sparkline spark = chartRow ? cachedSparkline(baseId, f) : null;
        boolean debugRow = SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.debugMode;
        boolean actionRow = interactive && baseId != null;
        int sparkBoxH = 26;
        int h = 26 + nameDraw * 12 + (lockRow ? 12 : 0) + (holdRow ? 10 : 0)
                + 3 * 12 + 8 + 12
                + (chartRow ? 8 + 10 + sparkBoxH + 2 : 0)
                + (debugRow ? 8 + 12 + 10 : 0)
                + (actionRow ? 6 + 14 : 0)
                + 8;
        return new Content(nameLines, nameDraw, lockLeft, lockRow, holdRow,
                chartRow, baseId, spark, debugRow, actionRow, h);
    }

    private static AhHistoryModel.Sparkline cachedSparkline(String baseId, Flip f) {
        AhHistoryModel.History hist = AhHistoryFetcher.peekOrLoad(baseId, "hour");
        if (hist == null) {
            return null;
        }
        long buy = f != null ? f.price : 0L;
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

    static BoxLayout paint(GuiGraphicsExtractor g, Font font, Flip f, Content c, int x, int y) {
        return paint(g, font, f, c, x, y, false);
    }

    private static BoxLayout paint(GuiGraphicsExtractor g, Font font, Flip f, Content c, int x, int y,
                                   boolean deferSparkline) {
        int w = W;
        int h = c.h();
        String id = f.auctionId == null ? "" : f.auctionId;

        g.fill(x, y, x + w, y + h, 0xC0101010);

        if (!id.isEmpty()) {
            float sc = 0.4f;
            g.pose().pushMatrix();
            g.pose().scale(sc, sc);
            g.text(font, Component.literal("ID " + id),
                    (int) ((x + 5) / sc), (int) ((y + 4) / sc), 0xFFAAAAAA);
            g.pose().popMatrix();
        }
        g.text(font, Component.literal("SkyAH").withStyle(ChatFormatting.AQUA), x + 6, y + 12, 0xFFFFFFFF);
        if (f.preApi) {
            String tag = "PRE-API";
            g.text(font, Component.literal(tag).withStyle(ChatFormatting.LIGHT_PURPLE),
                    x + w - 6 - font.width(tag), y + 12, 0xFFFFFFFF);
        }

        int ly = y + 26;
        for (int i = 0; i < c.nameDraw(); i++) {
            g.text(font, c.nameLines().get(i), x + 6, ly, 0xFFFFFFFF);
            ly += 12;
        }

        if (c.lockRow()) {
            ly = row(g, font, x, ly, w, "Buy in", lockText(c.lockLeft()), ChatFormatting.YELLOW);
            if (c.holdRow()) {
                g.text(font, Component.literal("Hold mode waits for it").withStyle(ChatFormatting.GRAY),
                        x + 6, ly, 0xFFFFFFFF);
                ly += 10;
            }
        }

        long profit = FlipChat.profitOf(f, SkyAhMod.CONFIG);
        double pct = FlipChat.pctOf(f, profit);
        ChatFormatting pc = FlipChat.ruleColor(SkyAhMod.CONFIG, profit, pct);

        ly = row(g, font, x, ly, w, "Buy", FlipChat.fmt(f.price), ChatFormatting.WHITE);
        ly = row(g, font, x, ly, w, "Sell", f.targetSellPrice != null ? FlipChat.fmt(f.targetSellPrice) : "-", ChatFormatting.WHITE);
        ly = row(g, font, x, ly, w, "Floor", f.floor != null ? FlipChat.fmt(f.floor) : "-",
                "below".equals(f.floorVsTarget) ? ChatFormatting.RED : ChatFormatting.GREEN);
        g.fill(x + 6, ly + 3, x + w - 6, ly + 4, 0x50FFFFFF);
        ly += 8;
        ly = row(g, font, x, ly, w, "Profit",
                FlipChat.signed(profit) + " (" + FlipChat.pctText(pct) + ")", pc);

        int sparkBoxY = -1;
        int sparkBoxH = 26;
        if (c.chartRow()) {
            g.fill(x + 6, ly + 3, x + w - 6, ly + 4, 0x50FFFFFF);
            ly += 8;
            if (c.sparkline() != null) {
                AhHistoryModel.Sparkline sp = c.sparkline();
                String vol = NativeChartGfx.formatVolume(sp.salesPerDay());
                var leftLbl = Component.literal("7d ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(FlipChat.fmt(Math.round(sp.medianVal()))).withStyle(ChatFormatting.WHITE));
                if (!vol.isEmpty()) {
                    leftLbl.append(Component.literal(" " + vol).withStyle(ChatFormatting.DARK_GRAY));
                }
                g.text(font, leftLbl, x + 6, ly, 0xFFFFFFFF);
                double chg = sp.pctChange();
                String trend = NativeChartGfx.formatSignedPct(chg);
                ChatFormatting tc = chg > 2.5 ? ChatFormatting.GREEN
                        : (chg < -2.5 ? ChatFormatting.RED : ChatFormatting.GOLD);
                g.text(font, Component.literal(trend).withStyle(tc),
                        x + w - 6 - font.width(trend), ly, 0xFFFFFFFF);
            } else {
                g.text(font, Component.literal("7d base").withStyle(ChatFormatting.GRAY), x + 6, ly, 0xFFFFFFFF);
                String wait = "...";
                g.text(font, Component.literal(wait).withStyle(ChatFormatting.DARK_GRAY),
                        x + w - 6 - font.width(wait), ly, 0xFFFFFFFF);
            }
            ly += 10;
            sparkBoxY = ly;
            if (!deferSparkline) {
                int bx = x + 6;
                int bw = w - 12;
                g.fill(bx, ly, bx + bw, ly + sparkBoxH, 0x6E08090C);
                drawBorder(g, bx, ly, bx + bw, ly + sparkBoxH, 0x30FFFFFF);
                if (c.sparkline() != null) {
                    AhHistoryScreen.drawSparkline(g, bx + 2, ly + 2, bw - 4, sparkBoxH - 4, c.sparkline());
                } else {
                    String emptyMsg = AhHistoryFetcher.isDone(c.baseId(), "hour") ? "no 7d data" : "loading chart";
                    g.centeredText(font, Component.literal(emptyMsg).withStyle(ChatFormatting.DARK_GRAY),
                            bx + bw / 2, ly + (sparkBoxH - 8) / 2, 0xFFFFFFFF);
                }
            }
            ly += sparkBoxH + 2;
        }

        if (c.debugRow()) {
            g.fill(x + 6, ly + 3, x + w - 6, ly + 4, 0x50FFFFFF);
            ly += 8;
            ly = row(g, font, x, ly, w, "Latency", SkyAhLatency.debugTotalText(f), ChatFormatting.AQUA);
            String detail = font.plainSubstrByWidth(SkyAhLatency.debugBreakdownText(f), w - 12);
            g.text(font, Component.literal(detail).withStyle(ChatFormatting.DARK_GRAY), x + 6, ly, 0xFFFFFFFF);
            ly += 10;
        }

        int btnY = -1;
        if (c.actionRow()) {
            ly += 6;
            btnY = ly;
            int halfW = (w - 12 - 4) / 2;
            drawMiniBtn(g, font, x + 6, ly, halfW, 14, "Chart", 0xFF20344C, 0xFF3E628A, ChatFormatting.AQUA);
            drawMiniBtn(g, font, x + 6 + halfW + 4, ly, halfW, 14, "Report", 0xFF442424, 0xFF7A3E3E, ChatFormatting.RED);
        }
        return new BoxLayout(sparkBoxY, sparkBoxH, btnY);
    }

    private static void drawMiniBtn(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                    String label, int bg, int border, ChatFormatting col) {
        g.fill(x, y, x + w, y + h, bg);
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);
        g.centeredText(font, Component.literal(label).withStyle(col), x + w / 2, y + 3, 0xFFFFFFFF);
    }

    static String lockText(long leftMs) {
        return leftMs >= 1_000L ? (leftMs + 999L) / 1_000L + "s" : "soon";
    }

    static boolean showsItem(net.minecraft.world.inventory.AbstractContainerMenu menu, String flipName) {
        String want = normalized(flipName);
        for (net.minecraft.world.inventory.Slot slot : menu.slots) {
            net.minecraft.world.item.ItemStack stack = slot.getItem();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            String got = normalized(stack.getHoverName().getString());
            if (want.equals(got) || (want.length() >= 6 && got.length() >= 6
                    && (want.contains(got) || got.contains(want)))) {
                return true;
            }
        }
        return false;
    }

    private static String firstItemName(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        for (net.minecraft.world.inventory.Slot slot : menu.slots) {
            net.minecraft.world.item.ItemStack stack = slot.getItem();
            if (stack != null && !stack.isEmpty()) {
                String got = normalized(stack.getHoverName().getString());
                if (!got.isEmpty()) {
                    return got;
                }
            }
        }
        return "";
    }

    private static volatile Object lastMissScreen = null;
    private static volatile Object lastShownScreen = null;

    private static void logMiss(Screen screen, String want, String seen) {
        if (lastMissScreen == screen) {
            return;
        }
        lastMissScreen = screen;
        SkyAhLog.add("panel hidden: want '" + want + "' but first item is '" + seen + "'");
    }

    private static void logShown(Screen screen, Flip f) {
        if (lastShownScreen == screen) {
            return;
        }
        lastShownScreen = screen;
        SkyAhLog.add("panel shown: " + f.name);
    }

    static boolean isCreateAuctionTitle(String title) {
        if (title == null) {
            return false;
        }
        String plain = AhSensor.plain(title).trim();
        return plain.equals("Create BIN Auction") || plain.equals("Create Auction");
    }

    static String normalized(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (char c : value.toLowerCase().toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int row(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                           String label, String value, ChatFormatting valueColor) {
        g.text(font, Component.literal(label).withStyle(ChatFormatting.GRAY), x + 6, y, 0xFFFFFFFF);
        g.text(font, Component.literal(value).withStyle(valueColor), x + w - 6 - font.width(value), y, 0xFFFFFFFF);
        return y + 12;
    }
}
