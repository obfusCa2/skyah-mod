package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CollectionTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;

import java.util.ArrayList;
import java.util.List;

final class ValueTooltip {
    private static ValueBundleClient client;

    private static ItemStack lastStack;
    private static int lastCount;
    private static CustomData lastData;
    private static ValueBundle lastBundle;
    private static boolean lastBreakdown = true;
    private static boolean lastSkipBazaar = false;
    private static List<Component> lastLines = List.of();
    private static boolean lastAdded = false;
    private static boolean failed;

    private ValueTooltip() {
    }

    static ValueBundleClient peekClient() {
        return client;
    }

    static ValueBundle peekBundle() {
        ValueBundleClient c = client;
        return c == null ? null : c.peek();
    }

    static ValueBundleClient client() {
        if (client == null) {
            client = ValueBundleClient.create(
                    FabricLoader.getInstance().getConfigDir().resolve("skyah-value-bundle.json.gz"),
                    "skyah-mod/" + SkyAhMod.VERSION, SkyAhLog::add);
        }
        return client;
    }

    static LocalValueCalc.Result peekEstimate(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ValueBundleClient c = client;
        ValueBundle bundle = c == null ? null : c.peek();
        if (bundle == null) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) {
            return null;
        }
        try {
            return result(bundle, stack, data);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean append(ItemStack stack, List<Component> lines, boolean skipBazaar) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg == null || !cfg.valueTooltip || stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null || data.isEmpty()) {
                return false;
            }
            if (skipBazaar && isBazaarHandled(stack)) {
                return false;
            }
            ValueBundle bundle = client().current();
            if (bundle == null) {
                return false;
            }
            boolean breakdown = cfg.valueBreakdown || McCompat.isShiftDown(Minecraft.getInstance());
            if (stack != lastStack || stack.getCount() != lastCount || data != lastData
                    || bundle != lastBundle || breakdown != lastBreakdown || skipBazaar != lastSkipBazaar) {
                lastLines = compute(bundle, stack, data, breakdown, cfg.valueBreakdown);
                lastAdded = !lastLines.isEmpty();
                lastStack = stack;
                lastCount = stack.getCount();
                lastData = data;
                lastBundle = bundle;
                lastBreakdown = breakdown;
                lastSkipBazaar = skipBazaar;
            }
            if (lastAdded) {
                lines.addAll(lastLines);
            }
            return lastAdded;
        } catch (RuntimeException e) {
            if (!failed) {
                failed = true;
                SkyAhLog.add("value tooltip failed: " + e);
            }
            return false;
        }
    }

    private static boolean isBazaarHandled(ItemStack stack) {
        String rawId = McCompat.skyblockId(stack);
        if (rawId == null || rawId.isEmpty()) {
            return false;
        }
        String key = PriceCache.normalizeItemKey(rawId, McCompat.enchantments(stack), McCompat.petInfo(stack));
        if (key == null) {
            return false;
        }
        PriceCache.BazaarItem bz = PriceCache.bazaar(key);
        return bz != null && (bz.buy() > 0.0 || bz.sell() > 0.0);
    }

    static LocalValueCalc.Result result(ValueBundle bundle, ItemStack stack, CustomData data) {
        JsonObject attributes = json(data.copyTag()).getAsJsonObject();
        if (!ValueJson.isString(attributes.get("id"))) {
            return null;
        }
        DyedItemColor dye = stack.get(DataComponents.DYED_COLOR);
        List<String> lore = McCompat.lore(stack);
        String rarity = ValueRow.rarityFromLore(McCompat.loreUnobfuscated(stack));
        if (rarity == null) {
            rarity = ValueRow.rarityFromLore(lore);
        }
        ValueRow.Input input = new ValueRow.Input(attributes, stack.getCount(),
                dye == null ? null : (long) (dye.rgb() & 0xFFFFFF), rarity,
                stack.getHoverName().getString(), lore);
        return LocalValueCalc.estimate(bundle, input);
    }

    private static List<Component> compute(ValueBundle bundle, ItemStack stack, CustomData data,
                                           boolean showBreakdown, boolean breakdownConfigured) {
        LocalValueCalc.Result result = result(bundle, stack, data);
        if (result == null) {
            return List.of();
        }
        ValueMissReporter.observe(bundle, result);
        List<ValueLines.Line> raw = ValueLines.of(result);
        if (raw.isEmpty()) {
            return List.of();
        }
        List<Component> out = new ArrayList<>();
        long added = result.estimate() != null && result.base() != null ? result.estimate() - result.base() : 0L;
        boolean hasDetail = raw.size() > 1 || SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.priceTooltips;
        for (ValueLines.Line line : raw) {
            if (!showBreakdown && line.kind() != ValueLines.Kind.VALUE) {
                continue;
            }
            out.add(switch (line.kind()) {
                case VALUE -> {
                    var c = Component.literal("SkyAH: ").withStyle(ChatFormatting.GOLD)
                            .append(Component.literal(line.text()).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
                    if (!showBreakdown) {
                        if (added != 0L) {
                            c.append(Component.literal(" (" + (added > 0L ? "+" : "-")
                                    + ValueLines.coins(Math.abs(added)) + " upg)").withStyle(ChatFormatting.GRAY));
                        }
                        if (!breakdownConfigured && hasDetail) {
                            c.append(Component.literal(" [Shift]").withStyle(ChatFormatting.DARK_GRAY));
                        }
                    }
                    yield c;
                }
                case SPLIT -> Component.literal("  Base " + ValueLines.coins(result.base())
                        + (added >= 0L ? " + Upgrades " : " - ") + ValueLines.coins(Math.abs(added)))
                        .withStyle(ChatFormatting.GRAY);
                case UNPRICED -> Component.literal("  Not counted: " + line.text())
                        .withStyle(ChatFormatting.DARK_GRAY);
            });
        }
        return out;
    }

    static JsonElement json(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            JsonObject out = new JsonObject();
            for (String key : compound.keySet()) {
                Tag value = compound.get(key);
                if (value != null) {
                    out.add(key, json(value));
                }
            }
            return out;
        }
        if (tag instanceof StringTag text) {
            return new JsonPrimitive(text.value());
        }
        if (tag instanceof NumericTag number) {
            Number boxed = number.box();
            return boxed instanceof Float || boxed instanceof Double ? new JsonPrimitive(number.doubleValue())
                    : new JsonPrimitive(number.longValue());
        }
        if (tag instanceof CollectionTag list) {
            JsonArray out = new JsonArray();
            for (int i = 0; i < list.size(); i++) {
                out.add(json(list.get(i)));
            }
            return out;
        }
        return new JsonPrimitive(String.valueOf(tag));
    }
}
