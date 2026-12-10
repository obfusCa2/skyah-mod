package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

final class PriceTooltips {
    private static boolean failed;

    private PriceTooltips() {
    }

    static void append(ItemStack stack, List<Component> lines, boolean valueShown) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg == null || !cfg.priceTooltips || stack == null || stack.isEmpty()) {
            return;
        }
        try {
            appendInner(stack, lines, valueShown);
        } catch (RuntimeException e) {
            if (!failed) {
                failed = true;
                SkyAhLog.add("price tooltip failed: " + e);
            }
        }
    }

    private static void appendInner(ItemStack stack, List<Component> lines, boolean valueShown) {
        String rawId = McCompat.skyblockId(stack);
        if (rawId == null || rawId.isEmpty() || "SKYBLOCK_MENU".equals(rawId)) {
            return;
        }
        String key = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
        if (key == null) {
            return;
        }

        PriceCache.BazaarItem bz = PriceCache.bazaar(key);
        if (bz != null && (bz.buy() > 0.0 || bz.sell() > 0.0)) {
            int count = Math.max(1, stack.getCount());
            Component line = Component.literal("SkyAH BZ: ").withStyle(ChatFormatting.AQUA)
                    .append(Component.literal("Buy " + BazaarHistoryModel.shortNum(bz.buy())).withStyle(ChatFormatting.GREEN))
                    .append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal("Sell " + BazaarHistoryModel.shortNum(bz.sell())).withStyle(ChatFormatting.YELLOW));
            lines.add(line);
            if (count > 1 && bz.sell() > 0.0) {
                lines.add(Component.literal("  Stack (" + count + "x): ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(BazaarHistoryModel.shortNum(bz.sell() * count)).withStyle(ChatFormatting.GOLD)));
            }
            if (bz.npcSell() > 0.0 && bz.sell() > 0.0 && bz.npcSell() > bz.sell() * 1.01) {
                lines.add(Component.literal("  NPC sell: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(BazaarHistoryModel.shortNum(bz.npcSell()) + " (beats BZ)")
                                .withStyle(ChatFormatting.GREEN)));
            }
            return;
        }

        PriceCache.Lbin lb = PriceCache.lbin(key);
        PriceCache.AhStats ah = PriceCache.ah(key);
        Long lowest = PriceCache.resolveLowestBin(lb, ah);
        int listings = lb != null ? lb.listings() : (ah != null ? ah.listings() : 0);
        Long dayMed = ah != null ? ah.dayMedian() : null;
        int daySales = ah != null ? ah.daySales() : 0;
        if (lowest == null && dayMed == null && listings <= 0 && daySales <= 0) {
            return;
        }

        boolean isPet = "PET".equalsIgnoreCase(rawId);
        if (valueShown) {
            if (!McCompat.isShiftDown(Minecraft.getInstance())) {
                return;
            }
            MutableComponent ctx = Component.literal("  ").withStyle(ChatFormatting.DARK_GRAY);
            boolean added = false;
            if (!isPet && lowest != null && lowest > 0L) {
                ctx.append(Component.literal("Base LBIN ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(FlipChat.fmt(lowest)).withStyle(ChatFormatting.WHITE));
                added = true;
            }
            if (!isPet && dayMed != null && dayMed > 0L) {
                if (added) {
                    ctx.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY));
                }
                ctx.append(Component.literal("24h ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(FlipChat.fmt(dayMed)).withStyle(ChatFormatting.WHITE));
                added = true;
            }
            if (daySales > 0) {
                if (added) {
                    ctx.append(Component.literal(" (" + daySales + "/d)").withStyle(ChatFormatting.DARK_GRAY));
                } else {
                    ctx.append(Component.literal(daySales + " sales/d").withStyle(ChatFormatting.GRAY));
                    added = true;
                }
            }
            if (listings > 0 && (!added || isPet)) {
                if (added) {
                    ctx.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY));
                }
                ctx.append(Component.literal(listings + " live").withStyle(ChatFormatting.GRAY));
                added = true;
            }
            if (added) {
                lines.add(ctx);
            }
            return;
        }

        MutableComponent line = Component.literal(isPet ? "SkyAH Base Pet: " : "SkyAH: ").withStyle(ChatFormatting.AQUA);
        boolean any = false;
        if (lowest != null && lowest > 0L) {
            line.append(Component.literal(FlipChat.fmt(lowest) + " LBIN").withStyle(ChatFormatting.GOLD));
            any = true;
        }
        if (dayMed != null && dayMed > 0L) {
            if (any) {
                line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY));
            }
            line.append(Component.literal(FlipChat.fmt(dayMed) + " 24h").withStyle(ChatFormatting.WHITE));
            any = true;
        }
        if (daySales > 0) {
            line.append(Component.literal(" (" + daySales + "/d)").withStyle(ChatFormatting.DARK_GRAY));
        } else if (listings > 0 && any) {
            line.append(Component.literal(" (" + listings + " live)").withStyle(ChatFormatting.DARK_GRAY));
        }
        if (any) {
            lines.add(line);
        }
    }
}
