package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Key state from the server ({"type":"key"}): when the activation runs out.
 *  Activating and renewing happen on skyah.net/mod only; the mod shows the
 *  time left, warns shortly before and links to the website. The window
 *  length comes from the server (window_s), so nothing here assumes one. */
public final class SkyAhKey {
    public static final String ACTIVATE_URL = "https://skyah.net/mod#api-keys";
    private static final long WARN_MS = 10 * 60_000L;
    static final long FOCUS_COOLDOWN_MS = 5_000L;

    enum FocusAction {
        NONE,
        RETRY_SOCKET,
        PROBE_KEY
    }

    /** Epoch ms when the key runs out: 0 = unknown, Long.MAX_VALUE = no limit. */
    private static volatile long activeUntil = 0L;
    /** Length of one activation as sent by the server (window_s): 0 = unknown. */
    private static volatile long windowMs = 0L;
    private static volatile boolean renewed = false;
    private static volatile boolean activatedSwitchPending = false;
    private static volatile boolean activatedNotice = false;
    private static long warnedFor = 0L;
    private static long lastRequest = 0L;
    private static long pollUntil = 0L;
    private static long lastInactiveReminder = 0L;
    private static boolean windowWasActive = true;
    private static long lastFocusCheck = 0L;
    private static boolean welcomed = false;
    private static int ticks = 0;

    private SkyAhKey() {
    }

    /** Called on the socket thread. Returns true when the frame carries an active or permanent key. */
    static boolean update(String json) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            JsonElement until = o.get("active_until_ms");
            JsonElement window = o.get("window_s");
            boolean permanent = o.has("permanent") && o.get("permanent").getAsBoolean();
            long next = permanent ? Long.MAX_VALUE : until != null && !until.isJsonNull() ? until.getAsLong() : 0L;
            if (window != null && !window.isJsonNull() && window.getAsLong() > 0) {
                windowMs = window.getAsLong() * 1000L;
            }
            if (activatedSwitchPending && next != 0L) {
                activatedSwitchPending = false;
                activatedNotice = true;
            } else if (isRenewal(activeUntil, next)) {
                renewed = true;
            }
            activeUntil = next;
            return next != 0L;
        } catch (Exception e) {
            SkyAhLog.add("key message ignored: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** The server moved the end of a timed key further out: the player renewed it. */
    static boolean isRenewal(long prev, long next) {
        return prev > 0 && prev != Long.MAX_VALUE && next != Long.MAX_VALUE && next - prev > 60_000L;
    }

    /** Warn (and show the Renew button) this long before the end: 10 minutes, less for short windows. */
    static long warnMs(long window) {
        return window > 0 ? Math.min(WARN_MS, window / 4) : WARN_MS;
    }

    /** "2 hours", "1 hour", "90 minutes", "1 minute". */
    static String windowText(long ms) {
        long m = Math.max(1L, ms / 60_000L);
        if (m % 60 == 0) {
            long h = m / 60;
            return h + (h == 1 ? " hour" : " hours");
        }
        return m + (m == 1 ? " minute" : " minutes");
    }

    /** Tooltip of the Activate/Renew button, with the window length once the server sent it. */
    static String activateTip() {
        long window = windowMs;
        return "Activation runs on the website: one bid on the auction shown there unlocks deals "
                + (window > 0 ? "for " + windowText(window) : "for a limited time") + ". Same key, nothing to paste.";
    }

    /** Clock time a key runs out, in the player's own format ("21:45" or "9:45 PM"). */
    static String untilText(long epochMs, ZoneId zone, Locale locale) {
        return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
                .format(Instant.ofEpochMilli(epochMs).atZone(zone));
    }

    /** Called when 4410 switches the socket from the free feed back to the keyed feed. */
    static void markActivatedSwitch() {
        activatedSwitchPending = true;
    }

    static void clearActivatedSwitch() {
        activatedSwitchPending = false;
    }

    static boolean consumeActivatedNotice() {
        if (!activatedNotice) {
            return false;
        }
        activatedNotice = false;
        renewed = false;
        return true;
    }

    /** What to do when Minecraft regains window focus (e.g. after activating on the website). */
    static FocusAction focusAction(long now, long lastCheck, boolean hasKey, boolean open,
                                   int keyedRefused, int lastCloseCode, boolean relevant) {
        if (!hasKey || (lastCheck > 0L && now - lastCheck < FOCUS_COOLDOWN_MS)) {
            return FocusAction.NONE;
        }
        if (!open && (keyedRefused == 4402 || lastCloseCode == 4402 || lastCloseCode == FreeMode.CLOSED_CODE)) {
            return FocusAction.RETRY_SOCKET;
        }
        if (open && (keyedRefused == 4402 || relevant)) {
            return FocusAction.PROBE_KEY;
        }
        return FocusAction.NONE;
    }

    /** A new key was saved: the old timer no longer applies. */
    static void reset() {
        activeUntil = 0L;
        warnedFor = 0L;
        renewed = false;
        activatedSwitchPending = false;
        activatedNotice = false;
    }

    /** Ms left; Long.MAX_VALUE = no limit, -1 = unknown. */
    static long remainingMs() {
        long until = activeUntil;
        if (until == 0L) {
            return -1L;
        }
        return until == Long.MAX_VALUE ? Long.MAX_VALUE : until - System.currentTimeMillis();
    }

    /** "1h 12m", "8m", or null when unknown or without limit. */
    static String leftText() {
        long ms = remainingMs();
        if (ms < 0 || ms == Long.MAX_VALUE) {
            return ms < 0 && activeUntil != 0L ? "0m" : null;
        }
        long m = ms / 60_000L;
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
    }

    static boolean isInactive() {
        FlipsSocket s = SkyAhMod.SOCKET;
        return s != null && s.keyedRefused == 4402;
    }

    static boolean dueSoon() {
        long ms = remainingMs();
        return activeUntil != 0L && ms != Long.MAX_VALUE && ms < warnMs(windowMs);
    }

    /** Show the Activate/Renew button: inactive, or running out soon. */
    static boolean needsActivation() {
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        FlipsSocket s = SkyAhMod.SOCKET;
        if (cfg == null || !SkyAhMod.connectionWanted() || !cfg.hasKey() || s == null) {
            return false;
        }
        return isInactive() || (s.isOpen() && dueSoon());
    }

    /** Opens the website (Minecraft's link prompt) and checks back more often for a while. */
    static void openWebsite(Screen from) {
        pollUntil = System.currentTimeMillis() + 10 * 60_000L;
        ConfirmLinkScreen.confirmLinkNow(from, URI.create(ACTIVATE_URL));
    }

    static MutableComponent websiteLink(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent.OpenUrl(URI.create(ACTIVATE_URL))));
    }

    static MutableComponent reconnectLink(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withColor(ChatFormatting.GRAY).withUnderlined(true)
                .withClickEvent(new ClickEvent.RunCommand("/skyah reconnect")));
    }

    private static MutableComponent tag() {
        return Component.empty()
                .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal("SkyAH").withStyle(ChatFormatting.GOLD))
                .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Client tick: welcome without a key, inactive reminder, expiry warning, key polling. */
    static void tick(Minecraft mc) {
        if (++ticks % 20 != 0 || mc.player == null) {
            return;
        }
        SkyAhConfig cfg = SkyAhMod.CONFIG;
        FlipsSocket s = SkyAhMod.SOCKET;
        if (cfg == null || s == null || !SkyAhMod.connectionWanted()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean windowActive = mc.isWindowActive();
        boolean regainedFocus = windowActive && !windowWasActive;
        windowWasActive = windowActive;
        if (!cfg.hasKey()) {
            if (!welcomed) {
                welcomed = true;
                Component key = SkyAhMod.MENU_KEY == null ? Component.literal("K")
                        : SkyAhMod.MENU_KEY.getTranslatedKeyMessage();
                mc.player.sendSystemMessage(tag()
                        .append(Component.literal("Welcome! Free mode: deals arrive "
                                + FreeMode.delayText(FreeMode.delayS()) + " late. Press ").withStyle(ChatFormatting.GRAY))
                        .append(key.copy().withStyle(ChatFormatting.YELLOW))
                        .append(Component.literal(" for live deals with a key.").withStyle(ChatFormatting.GRAY)));
            }
            return;
        }
        if (regainedFocus) {
            long leftNow = remainingMs();
            long untilNow = activeUntil;
            long warnNow = warnMs(windowMs);
            boolean relevantNow = now < pollUntil
                    || (untilNow != 0L && untilNow != Long.MAX_VALUE && leftNow < warnNow + 5 * 60_000L);
            FocusAction action = focusAction(now, lastFocusCheck, cfg.hasKey(), s.isOpen(),
                    s.keyedRefused, s.lastCloseCode, relevantNow);
            if (action == FocusAction.RETRY_SOCKET) {
                lastFocusCheck = now;
                s.retryNow();
            } else if (action == FocusAction.PROBE_KEY) {
                lastFocusCheck = now;
                lastRequest = now;
                s.send("{\"type\":\"key\"}");
            }
        }
        if (isInactive()) {
            if (lastInactiveReminder == 0L || now - lastInactiveReminder >= 5 * 60_000L) {
                lastInactiveReminder = now;
                mc.player.sendSystemMessage(tag()
                        .append(Component.literal("Key inactive. ").withStyle(ChatFormatting.YELLOW))
                        .append(websiteLink("[Activate on skyah.net/mod]"))
                        .append(Component.literal(" "))
                        .append(reconnectLink("[Reconnect]"))
                        .append(Component.literal(" one bid, same key.").withStyle(ChatFormatting.GRAY)));
            }
            return;
        }
        lastInactiveReminder = 0L;
        if (!s.isOpen()) {
            return;
        }
        long left = remainingMs();
        long until = activeUntil;
        if (consumeActivatedNotice()) {
            String text = until != 0L && until != Long.MAX_VALUE
                    ? "Key active until " + untilText(until, ZoneId.systemDefault(), Locale.getDefault()) + ", live deals connected."
                    : "Key active, live deals connected.";
            mc.player.sendSystemMessage(tag().append(Component.literal(text).withStyle(ChatFormatting.GREEN)));
        } else if (renewed) {
            renewed = false;
            String text = until != 0L && until != Long.MAX_VALUE
                    ? "Key renewed, active until " + untilText(until, ZoneId.systemDefault(), Locale.getDefault()) + "."
                    : "Key renewed.";
            mc.player.sendSystemMessage(tag().append(Component.literal(text).withStyle(ChatFormatting.GREEN)));
        }
        long warn = warnMs(windowMs);
        if (until != 0L && until != Long.MAX_VALUE && left > 0 && left <= warn && warnedFor != until) {
            warnedFor = until;
            mc.player.sendSystemMessage(tag()
                    .append(Component.literal("Your key runs out in " + Math.max(1, left / 60_000L) + " min. ").withStyle(ChatFormatting.YELLOW))
                    .append(websiteLink("[Renew on skyah.net/mod]")));
        }
        // Ask for the key state while it matters: near or after the end, or
        // after the player opened the website to renew it.
        long every = now < pollUntil ? 20_000L : 60_000L;
        boolean relevant = now < pollUntil || (until != 0L && until != Long.MAX_VALUE && left < warn + 5 * 60_000L);
        if (relevant && now - lastRequest >= every) {
            lastRequest = now;
            s.send("{\"type\":\"key\"}");
        }
    }
}
