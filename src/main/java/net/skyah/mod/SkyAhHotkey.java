package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public final class SkyAhHotkey {
    static final long MAX_AGE_MS = 3 * 60_000L;
    private static long lastPressAt = 0L;

    private SkyAhHotkey() {
    }

    static boolean matchesInMenu(KeyMapping key, KeyEvent e) {
        return key != null && !key.isUnbound() && key.matches(e);
    }

    static boolean matchesInMenu(KeyMapping key, MouseButtonEvent e) {
        return key != null && !key.isUnbound()
                && e.button() != InputConstants.MOUSE_BUTTON_LEFT
                && e.button() != InputConstants.MOUSE_BUTTON_RIGHT
                && key.matchesMouse(e);
    }

    public static void openNext(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - lastPressAt < 300L) {
            return;
        }
        lastPressAt = now;

        Flip f = SkyAhAlert.pending();
        if (f == null) {
            f = FlipChat.nextToOpen(MAX_AGE_MS);
        }
        if (f == null) {
            feedback(mc, FlipChat.anyShownSince(MAX_AGE_MS)
                    ? "No new deal since the last one you opened"
                    : "No deal in the last 3 minutes");
            return;
        }
        f.opened = true;
        if (f.auctionId == null || f.auctionId.isBlank() || "test".equals(f.auctionId)) {
            feedback(mc, "Hotkey works: it would open " + f.name + " (test deal)");
            return;
        }
        open(mc, f, "hotkey");
    }

    static void open(Minecraft mc, Flip f, String via) {
        f.opened = true;
        SkyAhPanel.setPending(f);
        SkyAhOpenTracker.requested(f, via);
        ClientPacketListener conn = mc.getConnection();
        if (conn != null) {
            conn.sendCommand("viewauction " + f.auctionId);
        }
        SkyAhLog.add(via + ": open " + f.name + " (" + (System.currentTimeMillis() - f.shownAt) / 1000 + "s old)");
    }

    private static void feedback(Minecraft mc, String text) {
        if (mc != null && mc.gui != null) {
            McCompat.systemMessage(mc,
                    Component.literal("[SkyAH] " + text).withStyle(ChatFormatting.GRAY), true);
        }
    }

    static List<Component> conflicts(Minecraft mc, KeyMapping key) {
        List<Component> out = new ArrayList<>();
        if (mc == null || mc.options == null || key == null || key.isUnbound()) {
            return out;
        }
        for (KeyMapping other : mc.options.keyMappings) {
            if (other != key && other.same(key)) {
                out.add(Component.translatable(other.getName()));
            }
        }
        return out;
    }
}
