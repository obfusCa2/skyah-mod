package net.skyah.mod;

import com.google.gson.Gson;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SkyAhMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("skyah");
    public static final String VERSION = "0.4.0";

    public static final String BUILD = "release";
    public static SkyAhConfig CONFIG;
    public static FlipsSocket SOCKET;

    public static KeyMapping OPEN_KEY;

    public static KeyMapping GRAPH_KEY;

    public static KeyMapping MENU_KEY;

    public static PurchaseBook BUYS = new PurchaseBook(null);

    public static final SessionStats SESSION = new SessionStats();

    public static volatile String LATEST = null;

    private static final Gson GSON = new Gson();
    private static final Pattern PURCHASE_RE = Pattern.compile(
            "(?i)^(?:\\[Auction\\]\\s*)?(?:You\\s+)?(?:bought|purchased)\\s+(.+?)\\s+for\\s+([\\d,]+)\\s+coins");
    private static volatile String lastPurchaseKey = "";
    private static volatile long lastPurchaseAt = 0L;
    private static String lastSettingsJson = null;
    private static long lastSettingsAt = 0L;
    private static int settingsTicks = 0;

    private static volatile Screen pendingCommandScreen = null;

    static void openNextTick(Screen screen) {
        pendingCommandScreen = screen;
    }

    @Override
    public void onInitializeClient() {
        CONFIG = SkyAhConfig.load();
        BUYS = new PurchaseBook(FabricLoader.getInstance().getConfigDir().resolve("skyah-buys.json"));
        BUYS.load();
        SOCKET = new FlipsSocket();
        SkyAhLog.add("skyah " + VERSION + " " + BUILD + " started (enabled=" + CONFIG.enabled
                + (SkyAhHold.stamp().isEmpty() ? "" : ", test build " + SkyAhHold.stamp()) + ")");
        if (CONFIG.valueTooltip) {
            ValueTooltip.client().current();
        }
        syncConnection();
        KeyMapping menuKey = MENU_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skyah.menu", keyboardType(), InputConstants.KEY_K,
                KeyMapping.Category.MISC));
        OPEN_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skyah.open_deal", keyboardType(), InputConstants.UNKNOWN.getValue(),
                KeyMapping.Category.MISC));
        GRAPH_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skyah.bazaar_graph", keyboardType(), InputConstants.KEY_G,
                KeyMapping.Category.MISC));
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            boolean valueShown = ValueTooltip.append(stack, lines, CONFIG != null && CONFIG.priceTooltips);
            PriceTooltips.append(stack, lines, valueShown);
            SkyAhMarketOverlay.appendTooltip(stack, lines);
        });
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath("skyah", "session_hud"),
                (g, delta) -> SkyAhSessionHud.draw(g));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Screen queued = pendingCommandScreen;
            if (queued != null) {
                pendingCommandScreen = null;
                client.setScreenAndShow(queued);
            }
            ValueMissReporter.tick();
            while (menuKey.consumeClick()) {
                client.setScreenAndShow(new SkyAhConfigScreen());
            }
            while (OPEN_KEY.consumeClick()) {
                if (!SkyAhHold.pressed(client)) {
                    SkyAhHotkey.openNext(client);
                }
            }
            while (GRAPH_KEY.consumeClick()) {
            }
            SkyAhHold.poll(client);
            SkyAhPurse.tick(client);
            SkyAhOpenTracker.tick();
            SkyAhBazaarRecorder.tick(client);
            SkyAhListings.tick(client);
            if (++settingsTicks % 20 == 0) {
                PriceCache.tick(CONFIG, GRAPH_KEY != null && !GRAPH_KEY.isUnbound());
                SkyAhLatency.tick(System.currentTimeMillis(), CONFIG != null && CONFIG.latencyTelemetry, SOCKET);
            }
            if (settingsTicks % 100 == 0) {
                sendSettings(false);
            }
            SkyAhKey.tick(client);
        });

        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (!overlay) {
                try {
                    String text = message.getString();
                    if (AhSensor.selfListing(text)) {
                        BinOverlayScreen.noteSelfListing();
                    }
                    maybePurchase(text);
                    SkyAhBazaarRecorder.chat(text);
                    SkyAhListings.chat(Minecraft.getInstance(), text);
                    SkyAhRelistPanel.chat(text);
                } catch (RuntimeException e) {
                    SkyAhLog.add("chat read error: " + e.getClass().getSimpleName());
                }
            }
            return true;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            ServerMenu.seen(screen);
            if (BinOverlayScreen.maybeOpen(client, screen)) {
                return;
            }
            SkyAhRelistPanel.screenOpened(screen);
            SkyAhMarketOverlay.screenOpened(screen);
            SkyAhPanel.screenOpened(screen);
            McCompat.afterScreenDraw(screen, SkyAhPanel::draw);
            McCompat.afterScreenDraw(screen, SkyAhRelistPanel::draw);
            McCompat.afterScreenDraw(screen, (McCompat.SimpleScreenDraw) SkyAhMarketOverlay::draw);
            McCompat.afterScreenDraw(screen, (McCompat.SimpleScreenDraw) (s, g) -> {
                if (!BinOverlayScreen.maybeUpgrade(client, s)) {
                    BedTimer.drawVanilla(s, g);
                }
            });
            SkyAhOpenTracker.screenInit(screen);

            boolean containerLike = screen instanceof AbstractContainerScreen<?>
                    || screen instanceof BinOverlayScreen
                    || ServerMenu.drawnOver(client, screen);
            if (containerLike) {
                McCompat.afterScreenDraw(screen, (s, g) -> {
                    SkyAhOpenTracker.frame(s);
                    SkyAhHold.poll(client);
                });
                ScreenEvents.remove(screen).register(s -> {
                    BinOverlayScreen.screenRemoved(s);
                    SkyAhOpenTracker.removed(s);
                    SkyAhPanel.onScreenRemoved(s);
                    SkyAhRelistPanel.onScreenRemoved(s);
                });

                ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> {
                    if (s instanceof AbstractContainerScreen<?> acs && BazaarHistoryScreen.handleKey(client, acs, e)) {
                        return false;
                    }
                    if (!SkyAhHotkey.matchesInMenu(OPEN_KEY, e)) {
                        return true;
                    }
                    if (!SkyAhHold.pressed(client)) {
                        SkyAhHotkey.openNext(client);
                    }
                    return false;
                });
                ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> {
                    if (SkyAhPanel.handleClick(client, s, e)) {
                        return false;
                    }
                    if (SkyAhRelistPanel.handleClick(client, s, e)) {
                        return false;
                    }
                    if (SkyAhPanel.onMouseClick(s, e.button(), e.x(), e.y())) {
                        return false;
                    }
                    if (SkyAhRelistPanel.onMouseClick(s, e.button(), e.x(), e.y())) {
                        return false;
                    }
                    if (s instanceof AbstractContainerScreen<?> acs && BazaarHistoryScreen.handleMouse(client, acs, e)) {
                        return false;
                    }
                    if (!SkyAhHotkey.matchesInMenu(OPEN_KEY, e)) {
                        return true;
                    }
                    if (!SkyAhHold.pressed(client)) {
                        SkyAhHotkey.openNext(client);
                    }
                    return false;
                });
                ScreenMouseEvents.allowMouseDrag(screen).register((s, e, dx, dy) ->
                        !SkyAhPanel.onMouseDrag(s, e.button(), e.x(), e.y())
                                && !SkyAhRelistPanel.onMouseDrag(s, e.button(), e.x(), e.y()));
                ScreenMouseEvents.allowMouseRelease(screen).register((s, e) ->
                        !SkyAhPanel.onMouseRelease(s, e.button())
                                && !SkyAhRelistPanel.onMouseRelease(s, e.button()));
            }
        });
        registerCommands();

        LOGGER.info("SkyAH mod initialized (ws={}, enabled={})", FlipsSocket.connectUrl(), CONFIG.enabled);
    }

    private static InputConstants.Type keyboardType() {
        try {
            return InputConstants.Type.valueOf("KEYBOARD");
        } catch (IllegalArgumentException e) {
            return InputConstants.Type.valueOf("KEYSYM");
        }
    }

    private static void maybePurchase(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String plain = AhSensor.plain(text).trim();
        Matcher m = PURCHASE_RE.matcher(plain);
        if (!m.find()) {
            return;
        }
        String name = m.group(1).trim();
        long price;
        try {
            price = Long.parseLong(m.group(2).replace(",", ""));
        } catch (NumberFormatException e) {
            return;
        }
        long now = System.currentTimeMillis();
        PurchaseBook.Viewed viewed = BUYS.takeViewed(name, price, now);
        String itemUuid = viewed != null ? viewed.itemUuid() : null;

        String key = name + "|" + price + "|" + (itemUuid == null ? "" : itemUuid);
        if (key.equals(lastPurchaseKey) && now - lastPurchaseAt < 1_500L) {
            return;
        }
        lastPurchaseKey = key;
        lastPurchaseAt = now;
        Flip matchedFlip = viewed != null && viewed.flip() != null ? viewed.flip() : null;
        if (matchedFlip == null) {
            matchedFlip = SkyAhPanel.findOpenedByNameAndPrice(name, price, now);
        }
        if (matchedFlip == null) {
            matchedFlip = FlipChat.findByNameAndPrice(name, price, now, 15 * 60_000L);
        }
        String aid = matchedFlip != null ? matchedFlip.auctionId : FlipChat.lookupAuctionId(name);
        if (matchedFlip == null && aid != null) {
            matchedFlip = FlipChat.byAuctionId(aid);
        }

        if (aid == null) {
            Flip pending = SkyAhPanel.pendingFlip();
            if (pending != null && pending.auctionId != null
                    && SkyAhPanel.normalized(pending.name).equals(SkyAhPanel.normalized(name))) {
                aid = pending.auctionId;
                matchedFlip = pending;
            }
        }
        String eaId = viewed != null && viewed.eaId() != null ? viewed.eaId()
                : (matchedFlip != null ? matchedFlip.eaId : null);
        Long targetSell = matchedFlip != null ? matchedFlip.targetSellPrice : null;
        Long floor = matchedFlip != null ? matchedFlip.floor : null;
        String formatted = matchedFlip != null ? matchedFlip.nameFormatted : null;
        BUYS.recordModBuy(itemUuid, eaId, name, formatted, price, targetSell, floor, aid, now);
        SESSION.recordBuy(price, targetSell);

        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("type", "purchase");
        evt.put("name", name);
        evt.put("price", price);
        if (aid != null) {
            evt.put("auction_id", aid);
        }
        if (itemUuid != null) {
            evt.put("item_uuid", itemUuid);
        }
        if (eaId != null) {
            evt.put("ea_id", eaId);
        }
        boolean sent = SOCKET.send(GSON.toJson(evt));
        SkyAhLog.add((sent ? "purchase sent: " : "purchase (offline): ") + name + " " + FlipChat.fmt(price)
                + (itemUuid != null ? " [uuid]" : ""));
    }

    static boolean connectionWanted() {
        SkyAhConfig cfg = CONFIG;
        return cfg != null && cfg.enabled;
    }

    static void syncConnection() {
        FlipsSocket s = SOCKET;
        if (s != null && !s.running()) {
            s.start();
        }
    }

    static void setDeals(boolean on) {
        CONFIG.enabled = on;
        CONFIG.save();
        if (SOCKET != null) {
            SOCKET.switchFeed();
        }
        SkyAhLog.add("deals in chat " + (on ? "on" : "off"));
    }

    static void versionMessage(String json) {
        try {
            String v = com.google.gson.JsonParser.parseString(json).getAsJsonObject().get("latest").getAsString();
            if (v.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")) {
                LATEST = v;
            }
        } catch (Exception e) {
            SkyAhLog.add("version message ignored: " + e.getClass().getSimpleName());
        }
    }

    public static void sendSettings() {
        sendSettings(false);
    }

    static synchronized void sendSettings(boolean force) {
        if (SOCKET == null || !SOCKET.isOpen()) {
            return;
        }
        String json = GSON.toJson(settingsMessage());
        long now = System.currentTimeMillis();
        if (!force && (json.equals(lastSettingsJson) || now - lastSettingsAt < 6_000L)) {
            return;
        }
        if (SOCKET.send(json)) {
            lastSettingsJson = json;
            lastSettingsAt = now;
            SkyAhLog.add("settings synced");
        }
    }

    private static String modVersionOf(String id) {
        return FabricLoader.getInstance().getModContainer(id)
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
    }

    private static Map<String, Object> settingsMessage() {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "settings");
        msg.put("version", VERSION);
        msg.put("build", BUILD);
        msg.put("minecraft", modVersionOf("minecraft"));
        msg.put("loader", modVersionOf("fabricloader"));
        msg.put("hotkey", OPEN_KEY == null ? "" : OPEN_KEY.saveString());
        msg.put("minProfit", CONFIG.minProfit);
        msg.put("minPct", CONFIG.minPct);
        msg.put("maxPrice", CONFIG.maxPrice);
        msg.put("maxPriceFromPurse", CONFIG.maxPriceFromPurse);
        msg.put("minSalesPerDay", CONFIG.minSalesPerDay);
        msg.put("maxSellTimeS", CONFIG.maxSellTimeS);
        msg.put("whitelist", CONFIG.whitelist);
        msg.put("blacklist", CONFIG.blacklist);
        msg.put("sound", CONFIG.sound);
        msg.put("soundMinProfit", CONFIG.soundMinProfit);
        msg.put("screenAlert", CONFIG.screenAlert);
        msg.put("screenAlertMinProfit", CONFIG.screenAlertMinProfit);
        msg.put("holdMode", CONFIG.holdMode);
        msg.put("holdAfterMs", CONFIG.holdAfterMs);
        msg.put("holdDelayMs", CONFIG.holdDelayMs);
        msg.put("clickAction", CONFIG.clickAction);
        msg.put("showBin", CONFIG.showBin);
        msg.put("showAuctions", CONFIG.showAuctions);
        msg.put("showTarget", CONFIG.showTarget);
        msg.put("showReplay", CONFIG.showReplay);
        msg.put("showPrice", CONFIG.showPrice);
        msg.put("showProfit", CONFIG.showProfit);
        msg.put("showPct", CONFIG.showPct);
        msg.put("showFee", CONFIG.showFee);
        msg.put("showFloor", CONFIG.showFloor);
        msg.put("showVolume", CONFIG.showVolume);
        msg.put("showSellTime", CONFIG.showSellTime);
        msg.put("useRealProfit", CONFIG.useRealProfit);
        msg.put("floorFilter", CONFIG.floorFilter);
        msg.put("colorRules", CONFIG.colorRules);
        msg.put("soundName", CONFIG.soundName);
        msg.put("activeProfile", CONFIG.activeProfile);
        msg.put("profiles", CONFIG.profiles == null ? 0 : CONFIG.profiles.size());
        msg.put("latencyTelemetry", CONFIG.latencyTelemetry);
        msg.put("debugMode", CONFIG.debugMode);
        msg.put("dealChart", CONFIG.dealChart);
        msg.put("valueTooltip", CONFIG.valueTooltip);
        msg.put("valueBreakdown", CONFIG.valueBreakdown);
        msg.put("valueImproveReports", CONFIG.valueImproveReports);
        msg.put("priceTooltips", CONFIG.priceTooltips);
        msg.put("buyOverlay", CONFIG.buyOverlay);
        msg.put("buyOverlayMode", CONFIG.effectiveBuyOverlayMode());
        msg.put("relistPanel", CONFIG.relistPanel);
        msg.put("undercutCheck", CONFIG.undercutCheck);
        msg.put("sessionHud", CONFIG.sessionHud);
        return msg;
    }

    public static boolean copyLogs() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc == null || mc.keyboardHandler == null) {
                return false;
            }
            java.util.List<String> lines = SkyAhLog.snapshot();
            mc.keyboardHandler.setClipboard(String.join(System.lineSeparator(), lines));
            if (mc.gui != null) {
                McCompat.systemMessage(mc, Component.literal("SkyAH logs copied (" + lines.size() + " lines)")
                        .withStyle(net.minecraft.ChatFormatting.GOLD), false);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void printLogs() {
        java.util.List<String> lines = SkyAhLog.snapshot();
        int from = Math.max(0, lines.size() - 60);
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc == null || mc.gui == null) {
            return;
        }
        McCompat.systemMessage(mc, Component.literal("SkyAH logs (" + (lines.size() - from) + "/" + lines.size() + "):")
                .withStyle(net.minecraft.ChatFormatting.GOLD), false);
        for (int i = from; i < lines.size(); i++) {
            McCompat.systemMessage(mc,
                    Component.literal(lines.get(i)).withStyle(net.minecraft.ChatFormatting.GRAY), false);
        }
    }

    private static int toggleDeals(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source) {
        setDeals(!CONFIG.enabled);
        source.sendFeedback(Component.literal("SkyAH: deals in chat " + (CONFIG.enabled ? "on" : "off")));
        return 1;
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("skyah")
                        .executes(ctx -> {
                            openNextTick(new SkyAhConfigScreen());
                            return 1;
                        })
                        .then(ClientCommands.literal("help").executes(ctx -> {
                            for (String line : SkyAhCommands.help()) {
                                ctx.getSource().sendFeedback(Component.literal(line).withStyle(ChatFormatting.GRAY));
                            }
                            return 1;
                        }))
                        .then(ClientCommands.literal("flip").executes(ctx -> toggleDeals(ctx.getSource())))
                        .then(SkyAhCommands.listCommand("bl", true))
                        .then(SkyAhCommands.listCommand("blacklist", true))
                        .then(SkyAhCommands.listCommand("wl", false))
                        .then(SkyAhCommands.listCommand("whitelist", false))
                        .then(ClientCommands.literal("status").executes(ctx -> {
                            ctx.getSource().sendFeedback(Component.literal(
                                    "SkyAH: " + (SOCKET.isOpen() ? "connected" : "disconnected")
                                            + " | " + FlipsSocket.connectUrl().replaceAll("key=[^&]+", "key=***")
                                            + " | minProfit " + FlipChat.fmt(CONFIG.minProfit)
                                            + " | " + (CONFIG.enabled ? "on" : "off")));
                            return 1;
                        }))
                        .then(ClientCommands.literal("panels").executes(ctx -> {
                            openNextTick(new SkyAhPanelsScreen(null));
                            return 1;
                        }))
                        .then(ClientCommands.literal("value").executes(ctx -> {
                            openNextTick(new SkyAhValueScreen(null));
                            return 1;
                        }))
                        .then(ClientCommands.literal("tools").executes(ctx -> {
                            openNextTick(new SkyAhToolsScreen(null));
                            return 1;
                        }))
                        .then(ClientCommands.literal("buys").executes(ctx -> {
                            openNextTick(new SkyAhBuysScreen(null));
                            return 1;
                        }))
                        .then(ClientCommands.literal("history").executes(ctx -> {
                            openNextTick(new SkyAhBuysScreen(null));
                            return 1;
                        }))
                        .then(ClientCommands.literal("session")
                                .then(ClientCommands.literal("reset").executes(ctx -> {
                                    SESSION.reset();
                                    ctx.getSource().sendFeedback(Component.literal("SkyAH: session counters reset"));
                                    return 1;
                                })))
                        .then(ClientCommands.literal("menu").executes(ctx -> {
                            openNextTick(new SkyAhConfigScreen());
                            return 1;
                        }))
                        .then(ClientCommands.literal("logs").executes(ctx -> {
                            printLogs();
                            return 1;
                        }).then(ClientCommands.literal("copy").executes(ctx -> {
                            copyLogs();
                            return 1;
                        })))
                        .then(ClientCommands.literal("latency").executes(ctx -> {
                            ctx.getSource().sendFeedback(Component.literal(
                                    "SkyAH latency: " + SkyAhLatency.summary()
                                            + " | rtt " + (SOCKET.rttMs >= 0 ? SOCKET.rttMs + "ms" : "?")));
                            return 1;
                        }))
                        .then(ClientCommands.literal("debug").executes(ctx -> {
                            CONFIG.debugMode = !CONFIG.debugMode;
                            CONFIG.save();
                            sendSettings();
                            ctx.getSource().sendFeedback(Component.literal(
                                    "SkyAH: debug mode " + (CONFIG.debugMode ? "on" : "off")
                                            + " (shows server + client deal latency on opened deals)"));
                            return 1;
                        }))
                        .then(ClientCommands.literal("chart").executes(ctx -> {
                            CONFIG.dealChart = !CONFIG.dealChart;
                            CONFIG.save();
                            sendSettings();
                            ctx.getSource().sendFeedback(Component.literal(
                                    "SkyAH: deal base-item chart " + (CONFIG.dealChart ? "on" : "off")));
                            return 1;
                        }))
                        .then(ClientCommands.literal("telemetry").executes(ctx -> {
                            CONFIG.latencyTelemetry = !CONFIG.latencyTelemetry;
                            if (!CONFIG.latencyTelemetry) {
                                SkyAhLatency.clearTelemetry();
                            }
                            CONFIG.save();
                            sendSettings();
                            String state = !CONFIG.latencyTelemetry ? "opt-in"
                                    : (SkyAhLatency.serverRequested() ? "opt-in, server active" : "opt-in, waiting for server");
                            ctx.getSource().sendFeedback(Component.literal(
                                    "SkyAH: latency telemetry " + (CONFIG.latencyTelemetry ? "on" : "off")
                                            + " (" + state + ")"));
                            return 1;
                        }))
                        .then(ClientCommands.literal("reconnect").executes(ctx -> {
                            SOCKET.restart();
                            ctx.getSource().sendFeedback(Component.literal("SkyAH: reconnecting"));
                            return 1;
                        }))
                        .then(ClientCommands.literal("toggle").executes(ctx -> toggleDeals(ctx.getSource())))
                        .then(ClientCommands.literal("minprofit")
                                .then(ClientCommands.argument("coins", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            long v = SkyAhNum.parseCoins(StringArgumentType.getString(ctx, "coins"), -1L);
                                            if (v < 0) {
                                                ctx.getSource().sendFeedback(Component.literal(
                                                        "SkyAH: not a coin amount, e.g. /skyah minprofit 2m"));
                                                return 0;
                                            }
                                            CONFIG.minProfit = v;
                                            CONFIG.save();
                                            sendSettings();
                                            ctx.getSource().sendFeedback(Component.literal(
                                                    "SkyAH: minProfit " + FlipChat.fmt(CONFIG.minProfit)));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("url")
                                .then(ClientCommands.argument("url", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String raw = StringArgumentType.getString(ctx, "url").trim();
                                            String host = UrlGuard.extractHost(raw);
                                            if (host == null) {
                                                ctx.getSource().sendFeedback(Component.literal(
                                                        "SkyAH: invalid WebSocket URL (must start with wss:// or ws://)")
                                                        .withStyle(ChatFormatting.RED));
                                                return 0;
                                            }
                                            if (!UrlGuard.isTrusted(raw)) {
                                                String token = UrlGuard.arm(raw, System.currentTimeMillis());
                                                ctx.getSource().sendFeedback(Component.literal(
                                                        "SkyAH Warning: '" + host + "' is not a skyah.net server.")
                                                        .withStyle(ChatFormatting.RED));
                                                ctx.getSource().sendFeedback(Component.literal(
                                                        "Connecting will send your API key header to that host. Blocked for your safety.")
                                                        .withStyle(ChatFormatting.RED));
                                                ctx.getSource().sendFeedback(Component.literal("[Confirm untrusted URL]")
                                                        .withStyle(Style.EMPTY
                                                                .withColor(ChatFormatting.YELLOW)
                                                                .withBold(true)
                                                                .withUnderlined(true)
                                                                .withClickEvent(new ClickEvent.RunCommand(
                                                                        "/skyah confirmurl " + token))));
                                                return 1;
                                            }
                                            UrlGuard.clear();
                                            CONFIG.wsUrl = raw;
                                            CONFIG.save();
                                            SOCKET.restart();
                                            ctx.getSource().sendFeedback(Component.literal(
                                                    "SkyAH: url set, reconnecting"));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("confirmurl")
                                .then(ClientCommands.argument("token", StringArgumentType.string())
                                        .executes(ctx -> {
                                            UrlGuard.Confirm res = UrlGuard.confirm(
                                                    StringArgumentType.getString(ctx, "token"), System.currentTimeMillis());
                                            if (res.url() == null) {
                                                ctx.getSource().sendFeedback(Component.literal("SkyAH: " + res.error())
                                                        .withStyle(ChatFormatting.RED));
                                                return 0;
                                            }
                                            CONFIG.wsUrl = res.url();
                                            CONFIG.save();
                                            SOCKET.restart();
                                            ctx.getSource().sendFeedback(Component.literal(
                                                    "SkyAH: confirmed custom URL (" + UrlGuard.extractHost(res.url()) + "), reconnecting")
                                                    .withStyle(ChatFormatting.YELLOW));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("view")
                                .then(ClientCommands.argument("id", StringArgumentType.string())
                                        .executes(ctx -> {
                                            String id = StringArgumentType.getString(ctx, "id");
                                            Flip f = FlipChat.byAuctionId(id);
                                            if (f != null) {
                                                f.opened = true;
                                                SkyAhPanel.setPending(f);
                                                SkyAhOpenTracker.requested(f, "chat");
                                                SkyAhLog.add("view: flip known (" + f.name + "), panel armed");
                                            } else {
                                                SkyAhLog.add("view: no flip cached for " + id
                                                        + " (old chat line or restart)");
                                            }
                                            net.minecraft.client.multiplayer.ClientPacketListener conn =
                                                    ctx.getSource().getClient().getConnection();
                                            if (conn != null) {
                                                conn.sendCommand("viewauction " + id);
                                            }
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("profile")
                                .executes(ctx -> {
                                    StringBuilder names = new StringBuilder();
                                    for (SkyAhPresets.Preset p : SkyAhPresets.ALL) {
                                        if (names.length() > 0) {
                                            names.append(", ");
                                        }
                                        names.append(p.name());
                                    }
                                    if (CONFIG.profiles != null) {
                                        for (SkyAhProfile p : CONFIG.profiles) {
                                            if (p == null || p.name == null) {
                                                continue;
                                            }
                                            if (names.length() > 0) {
                                                names.append(", ");
                                            }
                                            names.append(p.name);
                                        }
                                    }
                                    ctx.getSource().sendFeedback(Component.literal(
                                            "SkyAH profiles: " + names));
                                    return 1;
                                })
                                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "name").trim();
                                            for (SkyAhPresets.Preset p : SkyAhPresets.ALL) {
                                                if (p.name().equalsIgnoreCase(name)) {
                                                    SkyAhPresets.apply(p, CONFIG);
                                                    CONFIG.save();
                                                    sendSettings();
                                                    ctx.getSource().sendFeedback(Component.literal(
                                                            "SkyAH: profile applied: " + p.name()));
                                                    return 1;
                                                }
                                            }
                                            SkyAhProfile hit = null;
                                            if (CONFIG.profiles != null) {
                                                for (SkyAhProfile p : CONFIG.profiles) {
                                                    if (p != null && p.name != null && name.equalsIgnoreCase(p.name)) {
                                                        hit = p;
                                                    }
                                                }
                                            }
                                            if (hit == null) {
                                                ctx.getSource().sendFeedback(Component.literal(
                                                        "SkyAH: no profile named '" + name + "'"));
                                                return 0;
                                            }
                                            hit.applyTo(CONFIG);
                                            CONFIG.save();
                                            sendSettings();
                                            ctx.getSource().sendFeedback(Component.literal(
                                                    "SkyAH: profile applied: " + hit.name));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("key")
                                .then(ClientCommands.argument("key", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String k = StringArgumentType.getString(ctx, "key").trim();
                                            CONFIG.apiKey = k;
                                            CONFIG.save();
                                            SkyAhKey.reset();
                                            SOCKET.restart();
                                            ctx.getSource().sendFeedback(Component.literal(
                                                    "SkyAH: key set (" + k.length() + " chars), reconnecting"));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("test").executes(ctx -> {
                            for (Flip f : FlipChat.samples()) {
                                f.auctionId = "test";
                                FlipChat.display(f, CONFIG);
                            }
                            return 1;
                        }))));
    }
}
