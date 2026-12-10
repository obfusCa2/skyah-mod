package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

public class SkyAhValueScreen extends SkyAhScreen {
    private String msg = "";
    private boolean ok = true;

    public SkyAhValueScreen(Screen parent) {
        super("Item value", parent);
    }

    @Override
    protected void build() {
        SkyAhConfig cfg = cfg();
        Component help = Component.literal(
                "Help improve sends missing item IDs when an item or upgrade has no price yet.")
                .withStyle(ChatFormatting.GRAY);
        MenuLayout.Value lay = MenuLayout.value(this.height, lines(help, W));
        text(X, lay.status(), () -> status(cfg));
        text(X, lay.msg(), () -> msg.isEmpty() ? null : Component.literal(msg).withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED));
        toggle(X, lay.row1(), half(), "Value tooltips",
                "Shows the SkyAH estimated value in SkyBlock item and pet tooltips (beta). Computed locally from the skyah.net value table.",
                () -> cfg.valueTooltip, v -> {
                    cfg.valueTooltip = v;
                    if (v) {
                        ValueTooltip.client().current();
                    }
                    msg = "";
                    refresh();
                });
        toggle(right(), lay.row1(), half(), "Breakdown",
                "Shows the Base + upgrades split and unpriced markers under the SkyAH value line. Off = compact single line (hold Shift to peek).",
                () -> cfg.valueBreakdown, v -> cfg.valueBreakdown = v);
        toggle(X, lay.row2(), half(), "Help improve SkyAH",
                "Sends missing item IDs and unpriced upgrade names so SkyAH can cover new items faster.",
                () -> cfg.valueImproveReports, v -> {
                    cfg.valueImproveReports = v;
                    msg = v ? "Improvement reports enabled." : "Improvement reports disabled.";
                    ok = true;
                    refresh();
                });
        button(right(), lay.row2(), half(), "Refresh table",
                "Downloads the latest value table from skyah.net now (normally refreshes every 20 minutes while tooltips are on).",
                b -> {
                    if (!cfg.valueTooltip) {
                        ok = false;
                        msg = "Turn Value tooltips on first to load the table.";
                    } else if (ValueTooltip.client().refreshNow()) {
                        ok = true;
                        msg = "Refreshing value table in background...";
                    } else {
                        ok = true;
                        msg = "Already refreshing value table...";
                    }
                    refresh();
                });
        para(X, lay.help(), W, help);
        button(X, lay.last(), W, "Back", null, b -> onClose());
    }

    static Component status(SkyAhConfig cfg) {
        if (!cfg.valueTooltip) {
            return Component.literal("● Off").withStyle(ChatFormatting.DARK_GRAY)
                    .append(Component.literal(" · nothing is fetched while tooltips are off").withStyle(ChatFormatting.GRAY));
        }
        ValueBundleClient client = ValueTooltip.peekClient();
        ValueBundle bundle = client == null ? null : client.peek();
        if (bundle != null) {
            MutableComponent out = Component.literal("● Ready").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(" · " + bundle.items.size() + " items, " + bundle.pets.size() + " pets")
                            .withStyle(ChatFormatting.GRAY));
            long at = client.loadedAtMs();
            if (at > 0) {
                long mins = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
                out.append(Component.literal(" · " + (mins == 0 ? "just now" : mins + "m ago"))
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            return out;
        }
        String err = client == null ? "" : client.lastError();
        if (err != null && !err.isEmpty()) {
            return Component.literal("● Load failed").withStyle(ChatFormatting.RED)
                    .append(Component.literal(" · " + err).withStyle(ChatFormatting.GRAY));
        }
        return Component.literal("● Loading value table from skyah.net...").withStyle(ChatFormatting.YELLOW);
    }

    static Component summary(SkyAhConfig cfg) {
        if (!cfg.valueTooltip) {
            return Component.literal("Off: no value lines in item tooltips").withStyle(ChatFormatting.DARK_GRAY);
        }
        ValueBundleClient client = ValueTooltip.peekClient();
        ValueBundle bundle = client == null ? null : client.peek();
        String head = bundle != null
                ? "Beta · " + bundle.items.size() + " items, " + bundle.pets.size() + " pets"
                : "Beta · local table (loading on hover)";
        String tail;
        ChatFormatting tailColor;
        if (!cfg.valueImproveReports) {
            tail = " · improve: off";
            tailColor = ChatFormatting.DARK_GRAY;
        } else if (bundle != null && (bundle.improve == null || !bundle.improve.active())) {
            tail = " · improve: standby";
            tailColor = ChatFormatting.GRAY;
        } else {
            tail = " · improve: on";
            tailColor = ChatFormatting.GREEN;
        }
        return Component.literal(head).withStyle(ChatFormatting.GRAY)
                .append(Component.literal(tail).withStyle(tailColor));
    }
}
