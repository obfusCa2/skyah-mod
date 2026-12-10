package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.ArrayList;
import java.util.List;

public class SkyAhBuysScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BG = 0xEE10151E;
    private static final int CARD = 0xFF171D28;
    private static final int CARD_HOVER = 0xFF1E2636;
    private static final int BORDER = 0xFF2F3B4F;
    private static final int BORDER_OPEN = 0xFF2B6B46;
    private static final int BORDER_LISTED = 0xFF5A4E28;
    private static final int ROW_H = 30;
    private static final int ROW_GAP = 4;

    private enum Filter {
        ALL,
        OPEN,
        LISTED
    }

    private record RowBox(PurchaseBook.Entry entry, long copyPrice, String baseId,
                          int x, int y, int w, int h,
                          int copyX, int copyY, int copyW, int copyH,
                          int chartX, int chartY, int chartW, int chartH,
                          int toggleX, int toggleY, int toggleW, int toggleH,
                          int delX, int delY, int delW, int delH) {
    }

    private final Screen parent;
    private final AbstractContainerMenu parentMenu;
    private Filter filter = Filter.ALL;
    private int scroll = 0;
    private final List<RowBox> rowBoxes = new ArrayList<>();
    private PurchaseBook.Entry copiedEntry = null;
    private long copiedUntil = 0L;

    public SkyAhBuysScreen(Screen parent) {
        this(parent, parent instanceof AbstractContainerScreen<?> cs ? cs.getMenu() : null);
    }

    public SkyAhBuysScreen(Screen parent, AbstractContainerMenu parentMenu) {
        super(Component.literal("Recent Buys"));
        this.parent = parent;
        this.parentMenu = parentMenu;
    }

    @Override
    protected void init() {
        PriceCache.ensureAhPrices();
        requestBuysSync();

        int pad = 16;
        int topY = 28;
        int openN = SkyAhMod.BUYS.size();
        int listedN = SkyAhMod.BUYS.listedCount();
        int allN = openN + listedN;

        int x = pad;
        x = addTab(x, topY, "All (" + allN + ")", Filter.ALL);
        x = addTab(x, topY, "Unsold (" + openN + ")", Filter.OPEN);
        addTab(x, topY, "Listed (" + listedN + ")", Filter.LISTED);

        addRenderableWidget(Button.builder(Component.literal("Refresh"), btn -> {
            PriceCache.ensureAhPrices();
            requestBuysSyncForce();
            rebuildWidgets();
        }).bounds(this.width - pad - 118, topY, 56, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Done"), btn -> onClose())
                .bounds(this.width - pad - 58, topY, 58, 18).build());
    }

    private int addTab(int x, int y, String label, Filter f) {
        int w = Math.max(58, this.font.width(label) + 14);
        Button b = addRenderableWidget(Button.builder(Component.literal(label), btn -> {
            filter = f;
            scroll = 0;
            rebuildWidgets();
        }).bounds(x, y, w, 18).build());
        b.active = filter != f;
        return x + w + 4;
    }

    private static final long BUYS_REFRESH_COOLDOWN_MS = 30_000L;
    private static volatile long lastBuysReqAt = 0L;

    private static void requestBuysSync() {
        requestBuysSync(false);
    }

    private static void requestBuysSyncForce() {
        requestBuysSync(true);
    }

    static void requestBuysSync(boolean force) {
        long now = System.currentTimeMillis();
        if ((force || now - lastBuysReqAt >= BUYS_REFRESH_COOLDOWN_MS)
                && SkyAhMod.SOCKET != null && SkyAhMod.SOCKET.isOpen()) {
            lastBuysReqAt = now;
            SkyAhMod.SOCKET.send("{\"type\":\"buys_req\"}");
        }
    }

    private List<PurchaseBook.Entry> currentList() {
        return switch (filter) {
            case OPEN -> SkyAhMod.BUYS.recentOpen(0);
            case LISTED -> SkyAhMod.BUYS.recentListed(0);
            case ALL -> SkyAhMod.BUYS.recentAll(0);
        };
    }

    static long recommendedFor(PurchaseBook.Entry e, Long liveLbin, Long median) {
        if (e == null) {
            return 0L;
        }
        long rec = HypixelFees.recommendedPrice(e.eaId, e.targetSell, liveLbin, median);
        if (rec > 0L) {
            return rec;
        }
        if (e.targetSell != null && e.targetSell > 0L) {
            return e.targetSell;
        }
        if (liveLbin != null && liveLbin > 0L) {
            return HypixelFees.undercut(liveLbin);
        }
        return 0L;
    }

    static String formatAge(long ageMs) {
        if (ageMs < 60_000L) {
            return "now";
        }
        long mins = ageMs / 60_000L;
        if (mins < 60L) {
            return mins + "m";
        }
        long hrs = mins / 60L;
        if (hrs < 48L) {
            return hrs + "h";
        }
        return (hrs / 24L) + "d";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, BG);
        super.extractRenderState(g, mouseX, mouseY, delta);

        int pad = 16;
        g.text(this.font, Component.literal("SkyAH Recent Buys & Relist Prices").withStyle(ChatFormatting.AQUA),
                pad, 10, WHITE);
        String hint = "Click Copy to put the sell price on your clipboard";
        int hw = this.font.width(hint);
        if (pad + 220 + hw < this.width - pad) {
            g.text(this.font, Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY),
                    this.width - pad - hw, 10, WHITE);
        }

        List<PurchaseBook.Entry> items = currentList();
        rowBoxes.clear();
        int listTop = 54;
        int listBottom = this.height - 20;
        int availH = Math.max(ROW_H, listBottom - listTop);
        int perPage = Math.max(1, (availH + ROW_GAP) / (ROW_H + ROW_GAP));
        int maxScroll = Math.max(0, items.size() - perPage);
        if (scroll > maxScroll) {
            scroll = maxScroll;
        }
        if (scroll < 0) {
            scroll = 0;
        }

        if (items.isEmpty()) {
            String msg = filter == Filter.OPEN
                    ? "No unsold buys tracked yet. Purchases from AH appear here automatically."
                    : filter == Filter.LISTED
                    ? "No recently listed items yet."
                    : "No AH purchases tracked yet. Buy an item in AH to track its buy & target prices.";
            g.centeredText(this.font, Component.literal(msg).withStyle(ChatFormatting.GRAY),
                    this.width / 2, listTop + 28, WHITE);
            return;
        }

        long now = System.currentTimeMillis();
        int rowW = Math.min(540, this.width - pad * 2);
        int rx = (this.width - rowW) / 2;
        int ry = listTop;
        int end = Math.min(items.size(), scroll + perPage);

        for (int i = scroll; i < end; i++) {
            PurchaseBook.Entry e = items.get(i);
            String key = e.eaId;
            PriceCache.Lbin lb = key == null ? null : PriceCache.lbin(key);
            PriceCache.AhStats ah = key == null ? null : PriceCache.ah(key);
            Long liveLbin = PriceCache.resolveLowestBin(lb, ah);
            Long median = ah != null ? ah.dayMedian() : null;
            long rec = recommendedFor(e, liveLbin, median);
            String baseId = key != null ? ModReportLogic.cleanEaId(key) : null;

            boolean hovered = hit(mouseX, mouseY, rx, ry, rowW, ROW_H);
            g.fill(rx, ry, rx + rowW, ry + ROW_H, hovered ? CARD_HOVER : CARD);
            frame(g, rx, ry, rx + rowW, ry + ROW_H, e.listed ? BORDER_LISTED : BORDER_OPEN);

            int btnY = ry + 7;
            int btnH = 16;
            int delW = 16;
            int delX = rx + rowW - 6 - delW;
            int togW = 18;
            int togX = delX - 3 - togW;
            int chartW = baseId != null ? 36 : 0;
            int chartX = chartW > 0 ? togX - 3 - chartW : togX;
            boolean copied = e == copiedEntry && now < copiedUntil;
            String copyLbl = rec > 0L ? (copied ? "Copied!" : "Copy " + FlipChat.fmt(rec)) : "";
            int copyW = rec > 0L ? Math.max(54, this.font.width(copyLbl) + 10) : 0;
            int copyX = copyW > 0 ? (chartW > 0 ? chartX : togX) - 3 - copyW : (chartW > 0 ? chartX : togX);
            int textMaxW = Math.max(60, copyX - (rx + 8) - 6);

            String badge = e.listed ? "[LISTED] " : "[OPEN] ";
            ChatFormatting badgeCol = e.listed ? ChatFormatting.GOLD : ChatFormatting.GREEN;
            String age = " " + formatAge(Math.max(0L, now - e.boughtAt));
            int badgeW = this.font.width(badge);
            int ageW = this.font.width(age);
            String plainName = e.name == null || e.name.isBlank() ? (e.eaId != null ? e.eaId : "Item") : e.name;
            int nameMaxW = Math.max(24, textMaxW - badgeW - ageW);
            String clippedName = this.font.width(plainName) <= nameMaxW
                    ? plainName : this.font.plainSubstrByWidth(plainName, Math.max(12, nameMaxW - 6)) + "..";
            g.text(this.font, Component.literal(badge).withStyle(badgeCol), rx + 6, ry + 5, WHITE);
            g.text(this.font, Component.literal(clippedName).withStyle(e.listed ? ChatFormatting.GRAY : ChatFormatting.WHITE),
                    rx + 6 + badgeW, ry + 5, WHITE);
            g.text(this.font, Component.literal(age).withStyle(ChatFormatting.DARK_GRAY),
                    rx + 6 + badgeW + this.font.width(clippedName), ry + 5, WHITE);

            Component meta = buildMetaLine(e, liveLbin, rec);
            String metaPlain = meta.getString();
            if (this.font.width(metaPlain) > textMaxW) {
                meta = Component.literal(this.font.plainSubstrByWidth(metaPlain, Math.max(20, textMaxW - 6)) + "..")
                        .withStyle(ChatFormatting.GRAY);
            }
            g.text(this.font, meta, rx + 6, ry + 17, WHITE);

            if (copyW > 0) {
                boolean over = hit(mouseX, mouseY, copyX, btnY, copyW, btnH);
                drawSmallBtn(g, copyX, btnY, copyW, btnH, copyLbl,
                        copied ? 0xFF1F6F3D : (over ? 0xFF344359 : 0xFF253040),
                        copied ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
            }
            if (chartW > 0) {
                boolean over = hit(mouseX, mouseY, chartX, btnY, chartW, btnH);
                drawSmallBtn(g, chartX, btnY, chartW, btnH, "Chart",
                        over ? 0xFF2B496B : 0xFF1E3249, ChatFormatting.AQUA);
            }
            boolean overTog = hit(mouseX, mouseY, togX, btnY, togW, btnH);
            drawSmallBtn(g, togX, btnY, togW, btnH, e.listed ? "R" : "L",
                    overTog ? 0xFF3E4654 : 0xFF2A303B, e.listed ? ChatFormatting.GREEN : ChatFormatting.GOLD);

            boolean overDel = hit(mouseX, mouseY, delX, btnY, delW, btnH);
            drawSmallBtn(g, delX, btnY, delW, btnH, "x",
                    overDel ? 0xFF6A2B2B : 0xFF3E2222, ChatFormatting.RED);

            rowBoxes.add(new RowBox(e, rec, baseId, rx, ry, rowW, ROW_H,
                    copyX, btnY, copyW, btnH,
                    chartX, btnY, chartW, btnH,
                    togX, btnY, togW, btnH,
                    delX, btnY, delW, btnH));
            ry += ROW_H + ROW_GAP;
        }

        String foot = "Showing " + (scroll + 1) + "-" + end + " of " + items.size()
                + (maxScroll > 0 ? " (scroll wheel for more)" : "")
                + "  |  L = mark listed, R = restore unsold";
        g.centeredText(this.font, Component.literal(foot).withStyle(ChatFormatting.DARK_GRAY),
                this.width / 2, this.height - 13, WHITE);
    }

    private Component buildMetaLine(PurchaseBook.Entry e, Long liveLbin, long rec) {
        var line = Component.literal("Buy ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(FlipChat.fmt(e.buyPrice)).withStyle(ChatFormatting.WHITE));
        if (e.targetSell != null && e.targetSell > 0L) {
            line.append(Component.literal("  Tgt ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(FlipChat.fmt(e.targetSell)).withStyle(ChatFormatting.AQUA));
        }
        if (liveLbin != null && liveLbin > 0L) {
            line.append(Component.literal("  LBIN ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(FlipChat.fmt(liveLbin)).withStyle(ChatFormatting.WHITE));
        }
        if (rec > 0L && e.buyPrice > 0L) {
            long net = HypixelFees.netProfit(e.buyPrice, rec);
            double pct = net * 100.0 / e.buyPrice;
            ChatFormatting pc = net >= 0L ? ChatFormatting.GREEN : ChatFormatting.RED;
            line.append(Component.literal("  Net ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(FlipChat.signed(net) + " (" + FlipChat.pctText(pct) + ")").withStyle(pc));
        }
        return line;
    }

    private void drawSmallBtn(GuiGraphicsExtractor g, int x, int y, int w, int h,
                              String label, int bg, ChatFormatting col) {
        g.fill(x, y, x + w, y + h, bg);
        frame(g, x, y, x + w, y + h, BORDER);
        g.centeredText(this.font, Component.literal(label).withStyle(col), x + w / 2, y + 4, WHITE);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (super.mouseClicked(e, doubleClick)) {
            return true;
        }
        if (e.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            onClose();
            return true;
        }
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        for (RowBox r : rowBoxes) {
            if (r.copyW() > 0 && hit(e.x(), e.y(), r.copyX(), r.copyY(), r.copyW(), r.copyH())) {
                if (mc != null && mc.keyboardHandler != null) {
                    mc.keyboardHandler.setClipboard(Long.toString(r.copyPrice()));
                    copiedEntry = r.entry();
                    copiedUntil = System.currentTimeMillis() + 1_500L;
                    SkyAhLog.add("buys: copied sell price " + r.copyPrice() + " for " + r.entry().name);
                }
                return true;
            }
            if (r.chartW() > 0 && hit(e.x(), e.y(), r.chartX(), r.chartY(), r.chartW(), r.chartH())) {
                if (mc != null) {
                    mc.setScreenAndShow(new AhHistoryScreen(this, parentMenu, r.baseId(), r.entry().name));
                }
                return true;
            }
            if (hit(e.x(), e.y(), r.toggleX(), r.toggleY(), r.toggleW(), r.toggleH())) {
                if (r.entry().listed) {
                    SkyAhMod.BUYS.restoreOpen(r.entry());
                } else {
                    SkyAhMod.BUYS.consume(r.entry());
                }
                rebuildWidgets();
                return true;
            }
            if (hit(e.x(), e.y(), r.delX(), r.delY(), r.delW(), r.delH())) {
                SkyAhMod.BUYS.remove(r.entry());
                rebuildWidgets();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0) {
            scroll += scrollY < 0 ? 1 : -1;
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && parent != null
                && (parentMenu == null || (mc.player != null && mc.player.containerMenu == parentMenu))) {
            mc.setScreenAndShow(parent);
        } else {
            super.onClose();
        }
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int col) {
        g.fill(l, t, r, t + 1, col);
        g.fill(l, b - 1, r, b, col);
        g.fill(l, t, l + 1, b, col);
        g.fill(r - 1, t, r, b, col);
    }
}
