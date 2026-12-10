package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

final class SkyAhSessionHud {
    static final int H = 16;

    record View(Component line, boolean connected, int w, int h) {
    }

    private SkyAhSessionHud() {
    }

    static PanelLayout.Place place() {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        return PanelLayout.get(cfg == null ? null : cfg.panels, PanelLayout.SESSION);
    }

    static View sampleView(Font font) {
        return buildView(font, true, new SessionStats.Snapshot(3, 85_000_000L, 14_200_000L, 0L),
                "1h 12m", false, false, 420_000_000L);
    }

    static View liveView(Font font) {
        boolean connected = SkyAhMod.SOCKET != null && SkyAhMod.SOCKET.isOpen();
        SessionStats.Snapshot snap = SkyAhMod.SESSION.snapshot();
        boolean hasKey = SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.hasKey();
        String keyLeft = hasKey ? SkyAhKey.leftText() : null;
        boolean keyInactive = hasKey && SkyAhKey.isInactive();
        boolean keySoon = hasKey && SkyAhKey.dueSoon();
        long purse = SkyAhPurse.get();
        return buildView(font, connected, snap, keyLeft, keyInactive, keySoon, purse);
    }

    static View buildView(Font font, boolean connected, SessionStats.Snapshot snap,
                          String keyLeft, boolean keyInactive, boolean keySoon, long purse) {
        MutableComponent line = Component.literal("SkyAH").withStyle(ChatFormatting.AQUA);
        line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY));
        line.append(Component.literal("Buys ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(Integer.toString(snap.buys())).withStyle(ChatFormatting.WHITE));
        if (snap.estProfit() != 0L) {
            line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(FlipChat.signed(snap.estProfit()))
                            .withStyle(snap.estProfit() >= 0L ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        if (keyInactive) {
            line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal("Key OFF").withStyle(ChatFormatting.RED));
        } else if (keyLeft != null) {
            line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal("Key ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(keyLeft).withStyle(keySoon ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        }
        if (purse >= 0L) {
            line.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(FlipChat.fmt(purse)).withStyle(ChatFormatting.GOLD));
        }
        int w = Math.max(90, font.width(line) + 18);
        return new View(line, connected, w, H);
    }

    static void draw(GuiGraphicsExtractor g) {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        if (cfg == null || !cfg.isPanelShown(PanelLayout.SESSION)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return;
        }
        if (McCompat.screen(mc) instanceof SkyAhPanelsScreen) {
            return;
        }
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        if (sw <= 0 || sh <= 0) {
            return;
        }
        PanelLayout.Place p = place();
        float sc = PanelScale.effective(p.scale, McCompat.guiScale(mc));
        View v = liveView(mc.font);
        int[] def = PanelLayout.sessionDefault();
        int[] at = PanelLayout.place(p, PanelLayout.units(sw, sc), PanelLayout.units(sh, sc),
                v.w(), v.h(), def[0], def[1]);
        McCompat.pushScale(g, sc);
        try {
            paint(g, mc.font, v, at[0], at[1]);
        } finally {
            McCompat.popScale(g);
        }
    }

    static void paint(GuiGraphicsExtractor g, Font font, View v, int x, int y) {
        g.fill(x, y, x + v.w(), y + v.h(), 0xC4101318);
        g.fill(x, y, x + v.w(), y + 1, 0x80FFAA00);
        g.fill(x, y + v.h() - 1, x + v.w(), y + v.h(), 0x50FFFFFF);

        int dot = v.connected() ? 0xFF33DD77 : 0xFF777777;
        g.fill(x + 5, y + 6, x + 9, y + 10, dot);
        g.text(font, v.line(), x + 13, y + 4, 0xFFFFFFFF);
    }
}
