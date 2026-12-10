package net.skyah.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.HashSet;
import java.util.Set;

/** The server menu behind the open screen. Some mods draw their own screen over a server menu
 *  (an auction view, a confirm popup) and keep the menu open underneath: its items and its title
 *  are what this mod reads, whatever draws them. */
final class ServerMenu {
    private static int titleMenuId = -1;
    private static String title = "";
    private static final Set<String> kinds = new HashSet<>();

    private ServerMenu() {
    }

    /** A screen was set up. A container screen's title is kept for screens drawn over its menu later. */
    static void seen(Screen s) {
        if (s instanceof AbstractContainerScreen<?> cs) {
            titleMenuId = cs.getMenu().containerId;
            title = s.getTitle().getString();
        }
    }

    /** The open server menu, or null when none is open (only the player's own inventory). */
    static AbstractContainerMenu open(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || player.containerMenu == null || player.containerMenu == player.inventoryMenu) {
            return null;
        }
        return player.containerMenu;
    }

    /** The menu a screen shows: a container screen's own, else the server menu under it (or null). */
    static AbstractContainerMenu of(Minecraft mc, Screen s) {
        if (s instanceof AbstractContainerScreen<?> cs) {
            return cs.getMenu();
        }
        return s == null ? null : open(mc);
    }

    /** The title of the menu a screen shows: a container screen's own; for a screen drawn over a server
     *  menu the title that menu opened with when it was seen, else the screen's own title. */
    static String title(Minecraft mc, Screen s) {
        if (s == null) {
            return "";
        }
        if (!(s instanceof AbstractContainerScreen<?>)) {
            AbstractContainerMenu menu = open(mc);
            if (menu != null && menu.containerId == titleMenuId) {
                return title;
            }
        }
        return s.getTitle().getString();
    }

    /** A screen of another mod drawn over an open server menu (not a container screen, not ours). */
    static boolean drawnOver(Minecraft mc, Screen s) {
        return s != null && !(s instanceof AbstractContainerScreen<?>) && open(mc) != null
                && !s.getClass().getName().startsWith("net.skyah.");
    }

    /** True the first time a kind of screen (its class) is asked about in this session. */
    static boolean firstOfKind(Screen s) {
        return s != null && kinds.add(s.getClass().getName());
    }
}
