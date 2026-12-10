package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Locale;

final class BedTimer {
    private static final long READY_FLASH_MS = 2_500L;
    private static final long DEFAULT_LOCK_MS = 20_000L;

    record Snapshot(boolean visible, boolean ready, boolean justUnlocked, long remainingMs, long totalMs) {
        double progress() {
            if (ready || totalMs <= 0L) {
                return 1.0;
            }
            return Math.max(0.0, Math.min(1.0, 1.0 - (double) remainingMs / totalMs));
        }
    }

    static final class Tracker {
        private int containerId = Integer.MIN_VALUE;
        private boolean sawBed = false;
        private boolean unlockedFired = false;
        private long lastLoreSec = -1L;
        private long unlockAt = 0L;
        private long totalMs = DEFAULT_LOCK_MS;
        private long readyUntil = 0L;

        synchronized void reset() {
            containerId = Integer.MIN_VALUE;
            sawBed = false;
            unlockedFired = false;
            lastLoreSec = -1L;
            unlockAt = 0L;
            totalMs = DEFAULT_LOCK_MS;
            readyUntil = 0L;
        }

        synchronized Snapshot observe(int cid, boolean isBed, boolean isBuyable,
                                      Long loreBuyInSec, Long trackerLockMs, long now) {
            if (cid != containerId) {
                containerId = cid;
                sawBed = false;
                unlockedFired = false;
                lastLoreSec = -1L;
                unlockAt = 0L;
                totalMs = DEFAULT_LOCK_MS;
                readyUntil = 0L;
            }
            if (isBed) {
                sawBed = true;
                readyUntil = 0L;
                if (loreBuyInSec != null && loreBuyInSec >= 0L) {
                    long ms = loreBuyInSec * 1000L;
                    if (lastLoreSec < 0L) {
                        unlockAt = now + ms;
                        totalMs = Math.max(DEFAULT_LOCK_MS, ms);
                    } else if (loreBuyInSec != lastLoreSec) {
                        unlockAt = now + ms;
                        if (ms > totalMs) {
                            totalMs = ms;
                        }
                    }
                    lastLoreSec = loreBuyInSec;
                } else if (unlockAt == 0L && trackerLockMs != null && trackerLockMs > 0L) {
                    unlockAt = now + trackerLockMs;
                    totalMs = Math.max(DEFAULT_LOCK_MS, trackerLockMs);
                }
                long rem = unlockAt > 0L
                        ? Math.max(0L, unlockAt - now)
                        : (trackerLockMs != null ? Math.max(0L, trackerLockMs) : 0L);
                return new Snapshot(true, false, false, rem, totalMs);
            }
            if (isBuyable && sawBed) {
                boolean just = false;
                if (!unlockedFired) {
                    unlockedFired = true;
                    readyUntil = now + READY_FLASH_MS;
                    just = true;
                }
                if (now <= readyUntil) {
                    return new Snapshot(true, true, just, 0L, totalMs);
                }
            }
            return new Snapshot(false, false, false, 0L, 0L);
        }
    }

    private static final Tracker SHARED = new Tracker();

    private BedTimer() {
    }

    static String format(long ms) {
        if (ms <= 0L) {
            return "0.0s";
        }
        return String.format(Locale.ROOT, "%.1fs", ms / 1000.0);
    }

    static Snapshot observeOverlay(int containerId, BinOverlayLogic.State state,
                                   List<String> actionLore, List<String> itemLore, Flip flip, long now) {
        boolean isBed = state == BinOverlayLogic.State.WAITING
                || (state == BinOverlayLogic.State.INIT && flip != null && flip.locked(now));
        boolean isBuyable = state == BinOverlayLogic.State.BUYING;
        Long loreSec = null;
        if (isBed) {
            if (actionLore != null) {
                loreSec = AhSensor.buyIn(actionLore);
            }
            if (loreSec == null && itemLore != null) {
                loreSec = AhSensor.buyIn(itemLore);
            }
        }
        long trackerMs = flip == null ? -1L : SkyAhOpenTracker.lockLeftMs(flip, now);
        Snapshot snap = SHARED.observe(containerId, isBed, isBuyable, loreSec,
                trackerMs > 0L ? trackerMs : null, now);
        if (snap.justUnlocked() && SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.sound) {
            SkyAhSound.play("NOTE_BLOCK_BELL");
        }
        return snap;
    }

    static void drawVanilla(Screen screen, GuiGraphicsExtractor g) {
        if (!(screen instanceof ContainerScreen cs) || cs.getTitle() == null) {
            return;
        }
        String title = AhSensor.plain(cs.getTitle().getString()).trim();
        Container c = cs.getMenu().getContainer();
        if (!title.contains("BIN Auction View") || c.getContainerSize() < 54) {
            return;
        }
        ItemStack act = c.getItem(BinOverlayLogic.BUY_SLOT);
        ItemStack item13 = c.getItem(BinOverlayLogic.ITEM_SLOT);
        boolean isBed = false;
        boolean isBuyable = false;
        Long loreSec = null;
        if (act != null && !act.isEmpty()) {
            Item item = act.getItem();
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(item));
            if (id.endsWith("_bed")) {
                isBed = true;
                loreSec = AhSensor.buyIn(McCompat.lore(act));
                if (loreSec == null && item13 != null && !item13.isEmpty()) {
                    loreSec = AhSensor.buyIn(McCompat.lore(item13));
                }
            } else if (item != Items.POTATO && item != Items.POISONOUS_POTATO && item != Items.BAKED_POTATO
                    && (item == Items.GOLD_NUGGET || item == Items.GOLD_INGOT || item == Items.GOLD_BLOCK
                    || "Buy Item Right Now".equals(AhSensor.plain(act.getHoverName().getString()).trim()))) {
                isBuyable = true;
            }
        }
        long now = System.currentTimeMillis();
        Flip f = SkyAhPanel.matchForScreen(cs.getMenu(),
                item13 == null || item13.isEmpty() ? null : McCompat.skyblockUuid(item13));
        long trackerMs = f == null ? -1L : SkyAhOpenTracker.lockLeftMs(f, now);
        Snapshot snap = SHARED.observe(cs.getMenu().containerId, isBed, isBuyable, loreSec,
                trackerMs > 0L ? trackerMs : null, now);
        if (snap.justUnlocked() && SkyAhMod.CONFIG != null && SkyAhMod.CONFIG.sound) {
            SkyAhSound.play("NOTE_BLOCK_BELL");
        }
        if (!snap.visible()) {
            return;
        }

        int imageW = 176;
        int imageH = 114 + 6 * 18;
        int left = (cs.width - imageW) / 2;
        int top = (cs.height - imageH) / 2;
        int barH = 18;
        int barY = Math.max(4, top - barH - 4);

        int borderCol;
        int fillCol;
        ChatFormatting textCol;
        String label;
        if (snap.ready()) {
            borderCol = 0xFF33DD77;
            fillCol = 0xFF1F6F3D;
            textCol = ChatFormatting.GREEN;
            label = "READY! BUY NOW";
        } else {
            long rem = snap.remainingMs();
            if (rem <= 1_000L) {
                borderCol = 0xFF55FF55;
                fillCol = 0xFF287A3A;
                textCol = ChatFormatting.GREEN;
            } else if (rem <= 3_000L) {
                borderCol = 0xFFFFAA00;
                fillCol = 0xFF8A5A10;
                textCol = ChatFormatting.GOLD;
            } else {
                borderCol = 0xFFFFDD55;
                fillCol = 0xFF5E4A14;
                textCol = ChatFormatting.YELLOW;
            }
            label = rem > 0L ? "Buy lock: " + format(rem) : "Buy lock: soon";
        }

        g.fill(left, barY, left + imageW, barY + barH, 0xDC12151B);
        int progW = (int) Math.round((imageW - 2) * snap.progress());
        if (progW > 0) {
            g.fill(left + 1, barY + 1, left + 1 + progW, barY + barH - 1, fillCol);
        }
        frame(g, left, barY, left + imageW, barY + barH, borderCol);
        Font font = Minecraft.getInstance().font;
        g.centeredText(font, Component.literal(label).withStyle(textCol, ChatFormatting.BOLD),
                left + imageW / 2, barY + 5, 0xFFFFFFFF);
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int col) {
        g.fill(l, t, r, t + 1, col);
        g.fill(l, b - 1, r, b, col);
        g.fill(l, t, l + 1, b, col);
        g.fill(r - 1, t, r, b, col);
    }
}
