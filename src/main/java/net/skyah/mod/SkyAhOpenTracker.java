package net.skyah.mod;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SkyAhOpenTracker {
    private static final Gson GSON = new Gson();
    private static final long OPEN_TIMEOUT_MS = 15_000L;

    private static final long CLOSE_GRACE_MS = 300L;

    private static final long UNREADABLE_MS = 1_500L;
    private static final int UNREADABLE_MAX = 3;

    private static final long BED_MAX_MS = 30_000L;

    private static final long LOCK_WAIT_MAX_MS = 30_000L;

    private static final long LOCK_READ_MS = 250L;
    private static final long UNREADABLE_GAP_MS = 10 * 60_000L;
    private static int unreadableSent = 0;
    private static long unreadableAt = 0L;

    private static Flip flip;
    private static String via = "";
    private static long clickAt;
    private static Screen screen;
    private static long openAt;
    private static String state;
    private static long soldAt;
    private static long closedAt;
    private static String buyItem;
    private static String buyName;
    private static int buySlot = -1;

    private static Screen openBefore;
    private static long viewSeenAt;
    private static boolean unreadable;

    private static long bedSeenAt;
    private static long bedEndAt;
    private static long bedUntil;
    private static long lockReadAt;

    private SkyAhOpenTracker() {
    }

    public static synchronized void requested(Flip f, String how) {
        if (flip != null && screen != null) {
            send(closedAt > 0 ? "closed" : "replaced");
        }
        reset();
        BinOverlayScreen.noteDealOpened();
        SkyAhHold.requested(f);
        if (f == null || !FlipChat.isBin(f) || f.auctionId == null || f.auctionId.isBlank()
                || "test".equals(f.auctionId)) {
            return;
        }
        flip = f;
        via = how;
        clickAt = System.currentTimeMillis();
        openBefore = McCompat.screen(Minecraft.getInstance());
    }

    public static synchronized void frame(Screen s) {
        if (flip == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        AbstractContainerMenu menu = ServerMenu.of(mc, s);
        if (menu == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (screen == null) {
            if (now - clickAt > OPEN_TIMEOUT_MS) {
                SkyAhLog.add("open: no auction view within 15s for " + flip.name);
                reset();
                return;
            }

            String title = ServerMenu.title(mc, s);
            if (!title.contains("Auction View")) {
                if (ServerMenu.drawnOver(mc, s) && now - clickAt > UNREADABLE_MS && ServerMenu.firstOfKind(s)) {
                    reportScreen(menu, title, s, now);
                }
                return;
            }
            boolean item = SkyAhPanel.showsItem(menu, flip.name);
            String first = item ? scan(menu, flip.name, now) : null;
            if (first == null) {
                if (s != openBefore) {
                    if (viewSeenAt == 0L) {
                        viewSeenAt = now;
                    } else if (!unreadable && now > unreadableAfter(flip, viewSeenAt, clickAt)) {
                        unreadable = true;
                        reportUnreadable(menu, title, item, s);
                        SkyAhHold.unreadable(flip);
                    }
                }
                return;
            }
            screen = s;
            openAt = now;
            state = first;
            if ("wait".equals(first)) {
                bedSeenAt = now;
                SkyAhLog.add("open: " + flip.name + " in its buy lock after " + (openAt - clickAt) + "ms"
                        + (bedUntil > 0 ? ", buyable in about " + Math.max(0, bedUntil - now) / 1000 + "s" : "")
                        + " (" + buyItem + " slot " + buySlot + ")");
                SkyAhHold.state(flip, "wait");
                return;
            }
            SkyAhLog.add("open: " + flip.name + " " + first + " after " + (openAt - clickAt) + "ms ("
                    + buyItem + " '" + buyName + "' slot " + buySlot + ")");
            SkyAhHold.state(flip, first);
            if ("sold".equals(first)) {
                send("sold");
            }
            return;
        }
        if (s != screen || soldAt > 0) {
            return;
        }
        String seen = scan(menu, flip.name, now);
        if ("wait".equals(state)) {
            if ("buyable".equals(seen) || "sold".equals(seen)) {
                state = seen;
                bedEndAt = now;
                SkyAhLog.add("open: " + flip.name + " lock over after " + (bedEndAt - bedSeenAt) + "ms: " + seen);
                SkyAhHold.state(flip, seen);
                if ("sold".equals(seen)) {
                    send("sold");
                }
            } else if (!unreadable && now - bedSeenAt > BED_MAX_MS) {
                unreadable = true;
                SkyAhLog.add("open: " + flip.name + " still shows the bed after " + BED_MAX_MS / 1000 + "s");
                SkyAhHold.unreadable(flip);
            }
            return;
        }
        if ("sold".equals(seen)) {
            soldAt = now;
            SkyAhLog.add("open: " + flip.name + " sold " + (soldAt - openAt) + "ms after opening");
            SkyAhHold.state(flip, "sold");
            send("sold");
        }
    }

    public static synchronized void removed(Screen s) {
        if (flip != null && s == screen && closedAt == 0) {
            closedAt = System.currentTimeMillis();
        }
    }

    public static synchronized void screenInit(Screen s) {
        if (flip == null || closedAt == 0 || s == screen) {
            return;
        }
        String title = ServerMenu.title(Minecraft.getInstance(), s);
        if (title.contains("Auction View")) {
            screen = s;
            closedAt = 0L;
            return;
        }
        send(title.toLowerCase().contains("confirm") ? "confirm" : "left");
    }

    public static synchronized void tick() {
        if (flip != null && closedAt > 0 && System.currentTimeMillis() - closedAt > CLOSE_GRACE_MS) {
            send("closed");
        }
    }

    static long unreadableAfter(Flip f, long viewSeen, long click) {
        long after = viewSeen + UNREADABLE_MS;
        long lockEnd = f == null || !f.preApi ? 0L : f.buyableAtLocal();
        if (lockEnd > 0L) {
            after = Math.max(after, Math.min(lockEnd, click + LOCK_WAIT_MAX_MS) + UNREADABLE_MS);
        }
        return after;
    }

    static synchronized long lockLeftMs(Flip f, long now) {
        if (f == null) {
            return -1L;
        }
        if (f == flip && state != null) {
            if (!"wait".equals(state)) {
                return -1L;
            }
            if (bedUntil > 0L) {
                return Math.max(0L, bedUntil - now);
            }
            long at = f.buyableAtLocal();
            return at > 0L ? Math.max(0L, at - now) : 0L;
        }
        return f.locked(now) ? f.buyableAtLocal() - now : -1L;
    }

    static synchronized boolean onBed(Flip f) {
        return f != null && f == flip && "wait".equals(state);
    }

    private static String scan(AbstractContainerMenu menu, String dealName, long now) {
        String deal = SkyAhPanel.normalized(dealName);
        List<Slot> slots = menu.slots;

        int n = slots.size() > 36 ? slots.size() - 36 : slots.size();
        for (int i = 0; i < n; i++) {
            ItemStack stack = slots.get(i).getItem();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (!deal.isEmpty() && deal.equals(SkyAhPanel.normalized(stack.getHoverName().getString()))) {
                continue;
            }
            Item item = stack.getItem();
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(item));
            String result = null;
            if (item == Items.GOLD_INGOT || item == Items.GOLD_NUGGET || item == Items.GOLD_BLOCK) {
                result = "buyable";
            } else if (item == Items.POTATO || item == Items.POISONOUS_POTATO || item == Items.BAKED_POTATO) {
                result = "sold";
            } else if (id.endsWith("_bed")) {
                result = "wait";
            }
            if (result != null) {
                buyItem = id;
                buyName = stack.getHoverName().getString();
                buySlot = i;
                if ("wait".equals(result)) {
                    readLock(slots, n, now);
                }
                return result;
            }
        }
        return null;
    }

    private static void readLock(List<Slot> slots, int n, long now) {
        if (now - lockReadAt < LOCK_READ_MS) {
            return;
        }
        lockReadAt = now;
        for (int i = 0; i < n; i++) {
            ItemStack stack = slots.get(i).getItem();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Long left = AhSensor.buyIn(McCompat.lore(stack));
            if (left != null) {
                long until = now + left * 1000L;
                bedUntil = bedUntil == 0L ? until : Math.min(bedUntil, until);
                return;
            }
        }
    }

    private static void reportUnreadable(AbstractContainerMenu menu, String title, boolean itemShown, Screen s) {
        long now = System.currentTimeMillis();
        SkyAhLog.add("open: no known buy button for " + flip.name + " ('" + title + "')");
        if (unreadableSent >= UNREADABLE_MAX || (unreadableAt > 0 && now - unreadableAt < UNREADABLE_GAP_MS)) {
            return;
        }
        sendUnreadable(menu, title, itemShown, s, now);
    }

    private static void reportScreen(AbstractContainerMenu menu, String title, Screen s, long now) {
        SkyAhLog.add("open: screen of another mod over the menu: " + s.getClass().getName() + " ('" + title + "')");
        if (unreadableSent >= UNREADABLE_MAX) {
            return;
        }
        sendUnreadable(menu, title, SkyAhPanel.showsItem(menu, flip.name), s, now);
    }

    private static void sendUnreadable(AbstractContainerMenu menu, String title, boolean itemShown, Screen s, long now) {
        List<String> items = new ArrayList<>();
        List<Slot> slots = menu.slots;
        int n = slots.size() > 36 ? slots.size() - 36 : slots.size();
        for (int i = 0; i < n && items.size() < 12; i++) {
            ItemStack stack = slots.get(i).getItem();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            if (id.endsWith("glass_pane")) {
                continue;
            }
            String entry = id + "|" + stack.getHoverName().getString();
            if (!items.contains(entry)) {
                items.add(entry);
            }
        }
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "unreadable");
        msg.put("auction_id", flip.auctionId);
        msg.put("via", via);
        msg.put("title", title);
        msg.put("item_shown", itemShown);
        msg.put("items", items);
        msg.put("waited_ms", now - clickAt);
        msg.put("screen", s == null ? "" : s.getClass().getName());
        FlipsSocket socket = SkyAhMod.SOCKET;
        if (socket != null && socket.send(GSON.toJson(msg))) {
            unreadableSent++;
            unreadableAt = now;
        }
    }

    private static void send(String ended) {
        if (flip == null || screen == null) {
            reset();
            return;
        }
        long end = soldAt > 0 ? soldAt : closedAt > 0 ? closedAt : System.currentTimeMillis();
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "open");
        msg.put("auction_id", flip.auctionId);
        msg.put("state", state);
        msg.put("via", via);
        msg.put("ended", ended);
        if (flip.receivedAt > 0) {
            msg.put("recv_to_click_ms", Math.max(0, clickAt - flip.receivedAt));
            msg.put("recv_to_open_ms", Math.max(0, openAt - flip.receivedAt));
        }
        msg.put("click_to_open_ms", Math.max(0, openAt - clickAt));
        if ("buyable".equals(state) && soldAt > 0) {
            msg.put("sold_after_ms", soldAt - (bedEndAt > 0 ? bedEndAt : openAt));
        }
        if (bedSeenAt > 0) {
            msg.put("bed_ms", Math.max(0, (bedEndAt > 0 ? bedEndAt : end) - bedSeenAt));
        }
        if (flip.preApi) {
            msg.put("pre_api", true);
        }
        msg.put("watched_ms", Math.max(0, end - openAt));
        msg.put("client_ms", openAt);
        if (flip.timing != null && flip.timing.sentMs != null) {
            msg.put("frame_sent_ms", flip.timing.sentMs);
        }
        FlipsSocket socket = SkyAhMod.SOCKET;
        if (socket != null && socket.rttMs >= 0) {
            msg.put("rtt_ms", socket.rttMs);
        }
        msg.put("buy_item", buyItem);
        msg.put("buy_name", buyName);
        msg.put("buy_slot", buySlot);
        String json = GSON.toJson(msg);
        boolean sent = socket != null && socket.send(json);
        SkyAhLog.add((sent ? "open sent: " : "open (offline): ") + json);
        reset();
    }

    private static void reset() {
        flip = null;
        via = "";
        clickAt = 0L;
        screen = null;
        openAt = 0L;
        state = null;
        soldAt = 0L;
        closedAt = 0L;
        buyItem = null;
        buyName = null;
        buySlot = -1;
        openBefore = null;
        viewSeenAt = 0L;
        unreadable = false;
        bedSeenAt = 0L;
        bedEndAt = 0L;
        bedUntil = 0L;
        lockReadAt = 0L;
    }
}
