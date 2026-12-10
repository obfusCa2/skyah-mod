package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class SkyAhMarketOverlay {
    private static final int GREEN_RGB = 0x44CC77;
    private static final int GREEN_BORDER = 0x8833CC66;
    private static final int RED_RGB = 0xFF5555;
    private static final int RED_BORDER = 0xBBFF5555;
    private static final int AQUA_RGB = 0x55CCFF;
    private static final int AQUA_BORDER = 0x8844CCFF;
    private static final int BG_PILL = 0xD812151B;

    private record AhSlotCache(ItemStack stack, int count, CustomData data, ItemLore lore,
                               MarketCheckLogic.AhCheck result) {
    }

    private record BzSlotCache(ItemStack stack, int count, ItemLore lore,
                               MarketCheckLogic.BazaarCheck result) {
    }

    private static Screen cachedScreen;
    private static long cachedPriceGen = -1L;
    private static ValueBundle cachedBundle;
    private static final Map<Integer, AhSlotCache> AH_CACHE = new HashMap<>();
    private static final Map<Integer, BzSlotCache> BZ_CACHE = new HashMap<>();

    private SkyAhMarketOverlay() {
    }

    private static void syncCache(Screen screen) {
        long gen = PriceCache.generation();
        ValueBundle bundle = ValueTooltip.peekBundle();
        if (screen != cachedScreen || gen != cachedPriceGen || bundle != cachedBundle) {
            cachedScreen = screen;
            cachedPriceGen = gen;
            cachedBundle = bundle;
            AH_CACHE.clear();
            BZ_CACHE.clear();
        }
    }

    private static MarketCheckLogic.AhCheck cachedAhSlot(int slotIdx, ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        ItemLore lore = stack.get(DataComponents.LORE);
        AhSlotCache prev = AH_CACHE.get(slotIdx);
        if (prev != null && prev.stack() == stack && prev.count() == stack.getCount()
                && Objects.equals(prev.data(), data) && Objects.equals(prev.lore(), lore)) {
            return prev.result();
        }
        MarketCheckLogic.AhCheck res = checkAhSlot(stack);
        AH_CACHE.put(slotIdx, new AhSlotCache(stack, stack.getCount(), data, lore, res));
        return res;
    }

    private static MarketCheckLogic.BazaarCheck cachedBazaarSlot(int slotIdx, ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        BzSlotCache prev = BZ_CACHE.get(slotIdx);
        if (prev != null && prev.stack() == stack && prev.count() == stack.getCount()
                && Objects.equals(prev.lore(), lore)) {
            return prev.result();
        }
        MarketCheckLogic.BazaarCheck res = checkBazaarSlot(stack);
        BZ_CACHE.put(slotIdx, new BzSlotCache(stack, stack.getCount(), lore, res));
        return res;
    }

    static void screenOpened(Screen screen) {
        cachedScreen = null;
        AH_CACHE.clear();
        BZ_CACHE.clear();
        if (SkyAhMod.CONFIG == null || !SkyAhMod.CONFIG.undercutCheck) {
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> cs) || cs.getTitle() == null) {
            return;
        }
        String title = cs.getTitle().getString();
        if (MarketCheckLogic.isManageAuctions(title)) {
            PriceCache.ensureAhPrices();
        } else if (MarketCheckLogic.isBazaarOrders(title)) {
            PriceCache.ensureBazaarCatalog();
        }
    }

    static void draw(Screen screen, GuiGraphicsExtractor g) {
        if (SkyAhMod.CONFIG == null || !SkyAhMod.CONFIG.undercutCheck) {
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> cs) || cs.getTitle() == null) {
            return;
        }
        String title = cs.getTitle().getString();
        boolean isAh = MarketCheckLogic.isManageAuctions(title);
        boolean isBz = !isAh && MarketCheckLogic.isBazaarOrders(title);
        if (!isAh && !isBz) {
            return;
        }
        syncCache(screen);

        int imageW = 176;
        int[] origin = McCompat.containerOrigin(cs);
        int left = origin[0];
        int top = origin[1];

        List<Slot> slots = cs.getMenu().slots;
        int containerSlots = slots.size() > 36 ? slots.size() - 36 : slots.size();

        int gs = McCompat.guiScale(Minecraft.getInstance());
        for (int i = 0; i < containerSlots; i++) {
            Slot s = slots.get(i);
            if (!s.isActive() || !s.hasItem()) {
                continue;
            }
            ItemStack stack = s.getItem();
            MarketCheckLogic.State state;
            if (isAh) {
                MarketCheckLogic.AhCheck chk = cachedAhSlot(i, stack);
                state = chk == null ? MarketCheckLogic.State.UNKNOWN : chk.state();
            } else {
                MarketCheckLogic.BazaarCheck chk = cachedBazaarSlot(i, stack);
                state = chk == null ? MarketCheckLogic.State.UNKNOWN : chk.state();
            }
            if (state == MarketCheckLogic.State.UNKNOWN) {
                continue;
            }
            boolean bad = state == MarketCheckLogic.State.UNDERCUT;
            boolean upg = state == MarketCheckLogic.State.UPGRADED;
            int sx = left + s.x;
            int sy = top + s.y;
            int rgb = bad ? RED_RGB : (upg ? AQUA_RGB : GREEN_RGB);

            NativeChartGfx.runNative(g, gs, () -> {
                int cx = Math.round((sx + 13.5f) * gs);
                int cy = Math.round((sy + 2.5f) * gs);
                int r = Math.max(2, Math.round(gs * 0.8f));
                NativeChartGfx.drawSquare(g, cx, cy, r, rgb, bad ? 0.95f : 0.82f, 0xCC0E1014);
                if (bad) {
                    int barH = Math.max(2, Math.round(gs * 0.75f));
                    int bx1 = (sx + 2) * gs;
                    int bx2 = (sx + 14) * gs;
                    int by2 = (sy + 16) * gs;
                    g.fill(bx1, by2 - barH, bx2, by2, 0xCCFF5555);
                }
            });
        }
    }

    static void appendTooltip(ItemStack stack, List<Component> lines) {
        if (SkyAhMod.CONFIG == null || !SkyAhMod.CONFIG.undercutCheck || stack == null || stack.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc == null ? null : McCompat.screen(mc);
        if (!(screen instanceof AbstractContainerScreen<?> cs) || cs.getTitle() == null) {
            return;
        }
        String title = cs.getTitle().getString();
        if (MarketCheckLogic.isManageAuctions(title)) {
            MarketCheckLogic.AhCheck chk = checkAhSlot(stack);
            if (chk == null) {
                return;
            }
            if (chk.state() == MarketCheckLogic.State.TOP) {
                lines.add(Component.literal("SkyAH: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal("Lowest BIN").withStyle(ChatFormatting.GREEN))
                        .append(Component.literal(" (LBIN " + FlipChat.fmt(chk.liveLbin()) + ")")
                                .withStyle(ChatFormatting.GRAY)));
            } else if (chk.state() == MarketCheckLogic.State.UNDERCUT) {
                lines.add(Component.literal("SkyAH: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal("Undercut by " + FlipChat.fmt(chk.diff())).withStyle(ChatFormatting.RED))
                        .append(Component.literal(" (Base LBIN " + FlipChat.fmt(chk.liveLbin()) + ")")
                                .withStyle(ChatFormatting.GRAY)));
            } else if (chk.state() == MarketCheckLogic.State.UPGRADED) {
                long delta = chk.diff();
                ChatFormatting dc = delta <= 0L ? ChatFormatting.GREEN : ChatFormatting.GOLD;
                lines.add(Component.literal("SkyAH: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal("Est. " + FlipChat.fmt(chk.suggested())).withStyle(ChatFormatting.WHITE))
                        .append(Component.literal(" (listed " + FlipChat.signed(delta) + ")").withStyle(dc)));
                if (chk.liveLbin() > 0L && !"PET".equalsIgnoreCase(McCompat.skyblockId(stack))) {
                    lines.add(Component.literal("  Base LBIN: ").withStyle(ChatFormatting.GRAY)
                            .append(Component.literal(FlipChat.fmt(chk.liveLbin())).withStyle(ChatFormatting.DARK_GRAY)));
                }
            }

            String rawId = McCompat.skyblockId(stack);
            String key = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
            PurchaseBook.Match m = SkyAhMod.BUYS.matchIncludingListed(McCompat.skyblockUuid(stack),
                    key != null ? key : rawId, stack.getHoverName().getString());
            if (m != null && m.entry().buyPrice > 0L) {
                long net = HypixelFees.netProfit(m.entry().buyPrice, chk.listedPrice());
                lines.add(Component.literal("  Bought: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(FlipChat.fmt(m.entry().buyPrice)).withStyle(ChatFormatting.WHITE))
                        .append(Component.literal(" | Net: ").withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.literal(FlipChat.signed(net))
                                .withStyle(net >= 0L ? ChatFormatting.GREEN : ChatFormatting.RED)));
            }
        } else if (MarketCheckLogic.isBazaarOrders(title)) {
            MarketCheckLogic.BazaarCheck chk = checkBazaarSlot(stack);
            if (chk == null || chk.state() == MarketCheckLogic.State.UNKNOWN) {
                return;
            }
            if (chk.state() == MarketCheckLogic.State.TOP) {
                lines.add(Component.literal("SkyAH: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(chk.side() == MarketCheckLogic.Side.BUY ? "Top buy order" : "Top sell offer")
                                .withStyle(ChatFormatting.GREEN)));
            } else {
                String verb = chk.side() == MarketCheckLogic.Side.BUY ? "Outbid" : "Undercut";
                lines.add(Component.literal("SkyAH: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(verb + " by " + BazaarHistoryModel.shortNum(chk.diff()))
                                .withStyle(ChatFormatting.RED))
                        .append(Component.literal(" (Top " + BazaarHistoryModel.shortNum(chk.marketPrice())
                                + " -> " + BazaarHistoryModel.shortNum(chk.suggested()) + ")")
                                .withStyle(ChatFormatting.GRAY)));
            }
        }
    }

    private static MarketCheckLogic.AhCheck checkAhSlot(ItemStack stack) {
        Long listed = MarketCheckLogic.parseManageBin(McCompat.lore(stack));
        if (listed == null) {
            return null;
        }
        String rawId = McCompat.skyblockId(stack);
        String key = PriceCache.normalizeItemKey(
                rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
        PriceCache.Lbin lb = PriceCache.lbin(key);
        PriceCache.AhStats ah = PriceCache.ah(key);
        Long live = PriceCache.resolveLowestBin(lb, ah);

        LocalValueCalc.Result val = ValueTooltip.peekEstimate(stack);
        boolean isPet = "PET".equalsIgnoreCase(rawId);
        boolean upgraded = val != null && val.estimate() != null && val.estimate() > 0L
                && (isPet || (val.base() != null
                        && val.estimate() - val.base() > Math.max(500_000L, Math.round(val.base() * 0.08))));
        if (upgraded) {
            return MarketCheckLogic.checkUpgradedAh(listed, val.estimate(), live == null ? 0L : live);
        }
        return MarketCheckLogic.checkAhListing(listed, live);
    }

    private static MarketCheckLogic.BazaarCheck checkBazaarSlot(ItemStack stack) {
        MarketCheckLogic.BazaarOrder order = MarketCheckLogic.parseBazaarOrder(
                stack.getHoverName().getString(), McCompat.lore(stack));
        if (order == null) {
            return null;
        }
        String bzId = PriceCache.resolveBazaarId(
                McCompat.skyblockId(stack), order.productName(), McCompat.enchantments(stack));
        return MarketCheckLogic.checkBazaarOrder(order, PriceCache.bazaar(bzId));
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int col) {
        g.fill(l, t, r, t + 1, col);
        g.fill(l, b - 1, r, b, col);
        g.fill(l, t, l + 1, b, col);
        g.fill(r - 1, t, r, b, col);
    }
}
