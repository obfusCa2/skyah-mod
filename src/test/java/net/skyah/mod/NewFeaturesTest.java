package net.skyah.mod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NewFeaturesTest {
    @Test
    void urlGuardTrustsOnlySkyAhAndLoopback() {
        assertTrue(UrlGuard.isTrusted("wss://skyah.net/item-api/ws/v1/flips"));
        assertTrue(UrlGuard.isTrusted("wss://edge.skyah.net/ws"));
        assertTrue(UrlGuard.isTrusted("ws://localhost:8092/ws"));
        assertTrue(UrlGuard.isTrusted("ws://127.0.0.1:8092/ws"));

        assertFalse(UrlGuard.isTrusted("ws://skyah.net/ws"));
        assertFalse(UrlGuard.isTrusted("wss://skyah.net.evil.com/ws"));
        assertFalse(UrlGuard.isTrusted("wss://evil.example/ws"));
        assertFalse(UrlGuard.isTrusted("https://skyah.net/ws"));
        assertFalse(UrlGuard.isTrusted("not-a-url"));

        UrlGuard.clear();
        String token = UrlGuard.arm("wss://evil.example/ws", 1000L);
        assertNull(UrlGuard.confirm("wrong", 2000L).url());
        UrlGuard.Confirm expired = UrlGuard.confirm(token, 1000L + UrlGuard.CONFIRM_TTL_MS + 1L);
        assertNull(expired.url());

        String token2 = UrlGuard.arm("wss://custom.example/ws", 5000L);
        UrlGuard.Confirm ok = UrlGuard.confirm(token2, 10_000L);
        assertEquals("wss://custom.example/ws", ok.url());
        assertNull(ok.error());

        assertNull(UrlGuard.confirm(token2, 10_100L).url());
    }

    @Test
    void binOverlayNeverCancelsOwnAuctionOnPrimaryClick() {
        assertEquals(BinOverlayLogic.State.INIT, BinOverlayLogic.detectScreen("BIN Auction View", 54));
        assertEquals(BinOverlayLogic.State.CONFIRMING, BinOverlayLogic.detectScreen("Confirm Purchase", 27));
        assertNull(BinOverlayLogic.detectScreen("Confirm Buy Order", 27));
        assertNull(BinOverlayLogic.detectScreen("Auction View", 54));

        assertEquals(BinOverlayLogic.State.OWN_CANCEL,
                BinOverlayLogic.classifyAction("minecraft:black_stained_glass_pane", "", List.of(), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.OWN_CANCEL,
                BinOverlayLogic.classifyAction("minecraft:gold_nugget", "Buy Item Right Now", List.of("This is your own auction!"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.WAITING,
                BinOverlayLogic.classifyAction("minecraft:red_bed", "Buy Item Right Now", List.of("Can buy in: 12s"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.CANT_AFFORD,
                BinOverlayLogic.classifyAction("minecraft:poisonous_potato", "Buy Item Right Now",
                        List.of("Price: 500,000 coins", "You cannot afford this!"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.CANT_AFFORD,
                BinOverlayLogic.classifyAction("minecraft:poisonous_potato", "Buy Item Right Now",
                        List.of("Price: 500,000 coins"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.SOLD,
                BinOverlayLogic.classifyAction("minecraft:potato", "Collect Auction", List.of("Someone else purchased"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.SOLD,
                BinOverlayLogic.classifyAction("minecraft:poisonous_potato", "Collect Auction", List.of("Someone else purchased this item!"), BinOverlayLogic.State.INIT));
        assertEquals(BinOverlayLogic.State.BUYING,
                BinOverlayLogic.classifyAction("minecraft:gold_nugget", "Buy Item Right Now", List.of("Click to purchase!"), BinOverlayLogic.State.INIT));

        assertTrue(BinOverlayLogic.isCreateListingTitle("Create BIN Auction"));
        assertTrue(BinOverlayLogic.isCreateListingTitle("Confirm BIN Auction"));
        assertTrue(BinOverlayLogic.isCreateListingTitle("Create Auction"));
        assertFalse(BinOverlayLogic.isCreateListingTitle("BIN Auction View"));
        assertTrue(BinOverlayLogic.shouldSkipOverlay(BinOverlayLogic.State.OWN_CANCEL));
        assertFalse(BinOverlayLogic.shouldSkipOverlay(BinOverlayLogic.State.OWN_CLAIM));
        assertFalse(BinOverlayLogic.shouldSkipOverlay(BinOverlayLogic.State.BUYING));
        assertTrue(BinOverlayLogic.isBedFlipSignal(true, false, BinOverlayLogic.State.INIT));
        assertTrue(BinOverlayLogic.isBedFlipSignal(false, false, BinOverlayLogic.State.WAITING));
        assertFalse(BinOverlayLogic.isBedFlipSignal(false, false, BinOverlayLogic.State.BUYING));

        SkyAhConfig cfg = new SkyAhConfig();
        assertEquals("off", cfg.effectiveBuyOverlayMode());
        cfg.buyOverlay = true;
        assertEquals("all", cfg.effectiveBuyOverlayMode());
        cfg.setBuyOverlayMode("bed");
        assertEquals("bed", cfg.effectiveBuyOverlayMode());
        assertTrue(cfg.buyOverlay);
        cfg.setBuyOverlayMode("off");
        assertEquals("off", cfg.effectiveBuyOverlayMode());
        assertFalse(cfg.buyOverlay);

        assertEquals(BinOverlayLogic.BUY_SLOT, BinOverlayLogic.primarySlot(BinOverlayLogic.State.BUYING));
        assertEquals(BinOverlayLogic.CONFIRM_SLOT, BinOverlayLogic.primarySlot(BinOverlayLogic.State.CONFIRMING));
        assertEquals(BinOverlayLogic.GO_BACK_SLOT, BinOverlayLogic.primarySlot(BinOverlayLogic.State.OWN_CANCEL));
        assertEquals(-1, BinOverlayLogic.primarySlot(BinOverlayLogic.State.CANT_AFFORD));
        assertEquals(-1, BinOverlayLogic.primarySlot(BinOverlayLogic.State.SOLD));

        assertEquals(BinOverlayLogic.OWN_CANCEL_SLOT, BinOverlayLogic.secondarySlot(BinOverlayLogic.State.OWN_CANCEL));
        assertTrue(BinOverlayLogic.secondaryCancelsOwn(BinOverlayLogic.State.OWN_CANCEL));
        assertEquals(BinOverlayLogic.CONFIRM_CANCEL_SLOT, BinOverlayLogic.secondarySlot(BinOverlayLogic.State.CONFIRMING));
    }

    @Test
    void hypixelFeesAndRelistRecommendation() {
        assertEquals(50_000L, HypixelFees.listingFee(5_000_000L));
        assertEquals(50_000L, HypixelFees.claimTax(5_000_000L));
        assertEquals(100_000L, HypixelFees.totalTax(5_000_000L));

        assertEquals(1_000_000L, HypixelFees.listingFee(50_000_000L));
        assertEquals(500_000L, HypixelFees.claimTax(50_000_000L));

        assertEquals(5_000_000L, HypixelFees.listingFee(200_000_000L));
        assertEquals(2_000_000L, HypixelFees.claimTax(200_000_000L));

        assertEquals(0L, HypixelFees.claimTax(1_000_000L));
        assertEquals(500L, HypixelFees.claimTax(1_000_500L));
        assertEquals(10_101L, HypixelFees.claimTax(1_010_101L));

        assertEquals(19_900_000L, HypixelFees.recommendedPrice(21_000_000L, 20_000_000L, 20_500_000L));
        assertEquals(18_500_000L, HypixelFees.recommendedPrice(18_500_000L, 20_000_000L, 20_500_000L));
    }

    @Test
    void purchaseBookMatchesMultipleItemsByUuidAndApiSync(@TempDir Path dir) {
        Path file = dir.resolve("buys.json");
        PurchaseBook book = new PurchaseBook(file);
        long now = 1_796_000_000_000L;

        String u1 = "11111111-1111-1111-1111-111111111111";
        String u2 = "22222222-2222-2222-2222-222222222222";
        book.recordModBuy(u1, "HYPERION", "Heroic Hyperion", 1_500_000_000L, 1_650_000_000L, 1_630_000_000L, "aid1", now);

        String serverFrame = "{\"type\":\"buys\",\"items\":["
                + "{\"item_uuid\":\"" + u2 + "\",\"ea_id\":\"HYPERION\",\"name\":\"Heroic Hyperion\","
                + "\"buy_price\":1580000000,\"target_sell_price\":1690000000,\"bought_at_ms\":" + (now - 10_000L) + "}"
                + "]}";
        assertEquals(1, book.mergeServerJson(serverFrame, now));

        PurchaseBook.Match m1 = book.match(u1, "HYPERION", "Heroic Hyperion");
        assertNotNull(m1);
        assertTrue(m1.byUuid());
        assertEquals(1_500_000_000L, m1.entry().buyPrice);
        assertEquals(1_650_000_000L, m1.entry().targetSell);

        PurchaseBook.Match m2 = book.match(u2, "HYPERION", "Heroic Hyperion");
        assertNotNull(m2);
        assertTrue(m2.byUuid());
        assertEquals(1_580_000_000L, m2.entry().buyPrice);
        assertEquals(1_690_000_000L, m2.entry().targetSell);

        PurchaseBook reloaded = new PurchaseBook(file);
        reloaded.load();
        assertNotNull(reloaded.match(u2, "HYPERION", "Heroic Hyperion"));
    }

    @Test
    void priceCacheAndBazaarHistoryParseCleanly() {
        var lbin = PriceCache.parseLowestBin("{\"items\":{\"HYPERION\":{\"lowest_bin\":1650000000,\"clean_lowest_bin\":1600000000,\"listings\":12}}}");
        assertEquals(1_650_000_000L, lbin.get("HYPERION").lowestBin());

        var bz = PriceCache.parseBazaar("{\"products\":{\"ENCHANTMENT_SHARPNESS_5\":{\"name\":\"Sharpness V\",\"buy\":5000.5,\"sell\":4500.0,\"buy_volume_week\":1000,\"sell_volume_week\":900,\"npc_sell\":0}}}");
        PriceCache.seedBazaarForTest(bz);
        assertEquals("ENCHANTMENT_SHARPNESS_5",
                PriceCache.resolveBazaarId("ENCHANTED_BOOK", "Enchanted Book", Map.of("sharpness", 5)));

        String prodJson = "{\"id\":\"ENCHANTED_DIAMOND\",\"name\":\"Enchanted Diamond\",\"t\":1796000000000,"
                + "\"buy\":1500,\"sell\":1420,\"buyWeek\":50000,\"sellWeek\":48000,\"npc\":1280,"
                + "\"book\":{\"offers\":[[1500.5,64,2],[1501.0,128,3]],\"orders\":[[1420.0,32,1]],\"offerCount\":10,\"offerItems\":500,\"orderCount\":8,\"orderItems\":400},"
                + "\"hist\":{\"from\":1795900000,\"to\":1795910800,"
                + "\"h\":{\"t0\":1795900000,\"step\":3600,\"b\":[1480,1490,1510,1500],\"s\":[1400,1410,1430,1420],\"vb\":[100,120,110,130],\"vs\":[90,95,105,100]}}}";
        BazaarHistoryModel.Product prod = BazaarHistoryModel.parse(prodJson);
        assertNotNull(prod);
        assertNotNull(prod.book());
        assertEquals(2, prod.book().offers().size());
        assertEquals(1, prod.book().orders().size());
        assertEquals(1500.5, prod.book().offers().get(0).price(), 0.001);
        BazaarHistoryModel.Plot plot = BazaarHistoryModel.buildPlot(
                prod, BazaarHistoryModel.Range.WEEK, BazaarHistoryModel.Metric.BUY_PRICE, 1, true, 4, ZoneOffset.UTC);
        assertNotNull(plot);
        assertEquals(4, plot.primary().size());
        assertEquals(4, plot.secondary().size());
        assertNotNull(plot.nearest(0.5));

        assertEquals("PET_ENDER_DRAGON",
                PriceCache.normalizeItemKey("PET", Map.of(), "{\"type\":\"ENDER_DRAGON\",\"tier\":\"LEGENDARY\"}"));
    }

    @Test
    void marketCheckDetectsAhAndBazaarUndercuts() {
        assertTrue(MarketCheckLogic.isManageAuctions("Manage Auctions"));
        assertTrue(MarketCheckLogic.isBazaarOrders("Your Bazaar Orders"));

        Long active = MarketCheckLogic.parseManageBin(List.of("§7Buy it now: §615,000,000 coins", "§7Ends in: 5h"));
        assertEquals(15_000_000L, active);
        assertNull(MarketCheckLogic.parseManageBin(List.of("§7Buy it now: §615,000,000 coins", "§7Status: §aSold!")));

        var topAh = MarketCheckLogic.checkAhListing(14_900_000L, 15_000_000L);
        assertEquals(MarketCheckLogic.State.TOP, topAh.state());
        var cutAh = MarketCheckLogic.checkAhListing(15_500_000L, 15_000_000L);
        assertEquals(MarketCheckLogic.State.UNDERCUT, cutAh.state());
        assertEquals(500_000L, cutAh.diff());
        var upgAh = MarketCheckLogic.checkUpgradedAh(1_750_000_000L, 1_700_000_000L, 950_000_000L);
        assertEquals(MarketCheckLogic.State.UPGRADED, upgAh.state());
        assertEquals(1_700_000_000L, upgAh.suggested());
        assertEquals(50_000_000L, upgAh.diff());

        PriceCache.BazaarItem cookie = new PriceCache.BazaarItem(
                "BOOSTER_COOKIE", "Booster Cookie", 13_500_000.0, 13_300_000.0, 0, 0, 0, 0, 0);

        var buyOrd = MarketCheckLogic.parseBazaarOrder("§a§lBUY §6Booster Cookie",
                List.of("§7Order amount: §a5x", "§7Filled: §a1/5 (20%)", "§7Price per unit: §613,200,000.0 coins"));
        assertNotNull(buyOrd);
        assertEquals(MarketCheckLogic.Side.BUY, buyOrd.side());
        var buyChk = MarketCheckLogic.checkBazaarOrder(buyOrd, cookie);
        assertEquals(MarketCheckLogic.State.UNDERCUT, buyChk.state());
        assertEquals(100_000.0, buyChk.diff(), 0.01);

        var sellOrd = MarketCheckLogic.parseBazaarOrder("§6§lSELL §6Booster Cookie",
                List.of("§7Order amount: §a2x", "§7Price per unit: §613,500,000.0 coins"));
        assertNotNull(sellOrd);
        var sellChk = MarketCheckLogic.checkBazaarOrder(sellOrd, cookie);
        assertEquals(MarketCheckLogic.State.TOP, sellChk.state());

        assertNull(MarketCheckLogic.parseBazaarOrder("§a§lBUY §6Booster Cookie",
                List.of("§7Filled: §a5/5 (100%)", "§7Price per unit: §613,000,000.0 coins")));
    }

    @Test
    void ahHistoryParsesAndPlots() {
        String json = "{\"item\":\"HYPERION\",\"res\":\"hour\",\"rows\":["
                + "{\"time\":1796000000,\"sales\":5,\"p10\":900000000,\"p50\":1000000000,\"p90\":1100000000,\"mean\":1010000000,\"clean_p50\":950000000,\"sell_time\":3600},"
                + "{\"time\":1796003600,\"sales\":8,\"p10\":910000000,\"p50\":1020000000,\"p90\":1120000000,\"mean\":1030000000,\"clean_p50\":960000000,\"sell_time\":1800},"
                + "{\"time\":1796007200,\"sales\":6,\"p10\":905000000,\"p50\":1010000000,\"p90\":1110000000,\"mean\":1020000000,\"clean_p50\":955000000,\"sell_time\":2400}"
                + "]}";
        AhHistoryModel.History h = AhHistoryModel.parse(json);
        assertNotNull(h);
        assertEquals(3, h.rows().size());
        AhHistoryModel.Plot p = AhHistoryModel.buildPlot(
                h, AhHistoryModel.Range.WEEK, AhHistoryModel.Metric.MEDIAN, 1, true, 4, ZoneOffset.UTC);
        assertNotNull(p);
        assertEquals(3, p.primary().size());
        assertEquals(3, p.floor().size());
        assertNotNull(p.nearest(0.5));
        assertEquals("1h", AhHistoryModel.formatSellTime(3600));
        assertEquals("45m", AhHistoryModel.formatSellTime(2700));
    }

    @Test
    void bedTimerCalibratesAndSignalsReady() {
        BedTimer.Tracker t = new BedTimer.Tracker();
        long t0 = 1_000_000L;
        var s1 = t.observe(7, true, false, 14L, null, t0);
        assertTrue(s1.visible());
        assertFalse(s1.ready());
        assertEquals(14_000L, s1.remainingMs());

        var s2 = t.observe(7, true, false, 13L, null, t0 + 400L);
        assertEquals(13_000L, s2.remainingMs());
        var s3 = t.observe(7, true, false, 13L, null, t0 + 900L);
        assertEquals(12_500L, s3.remainingMs());
        assertEquals("12.5s", BedTimer.format(s3.remainingMs()));

        var unlocked = t.observe(7, false, true, null, null, t0 + 13_400L);
        assertTrue(unlocked.visible());
        assertTrue(unlocked.ready());
        assertTrue(unlocked.justUnlocked());

        var unlockedNext = t.observe(7, false, true, null, null, t0 + 13_500L);
        assertTrue(unlockedNext.visible());
        assertTrue(unlockedNext.ready());
        assertFalse(unlockedNext.justUnlocked());
    }

    @Test
    void purchaseBookMultiSwitchAndSessionStats(@TempDir Path dir) {
        PurchaseBook book = new PurchaseBook(dir.resolve("multi.json"));
        long now = 1_796_000_000_000L;

        book.recordModBuy(null, "GOD_POTION_2", "God Potion", 1_500_000L, 2_000_000L, null, "a1", now - 20_000L);
        book.recordModBuy(null, "GOD_POTION_2", "God Potion", 1_650_000L, 2_100_000L, null, "a2", now);

        var all = book.matchAll(null, "GOD_POTION_2", "God Potion");
        assertEquals(2, all.entries().size());
        assertFalse(all.byUuid());

        assertTrue(book.consume(all.entries().get(0)));
        assertEquals(1, book.matchAll(null, "GOD_POTION_2", "God Potion").entries().size());
        assertTrue(book.consume(all.entries().get(1)));
        assertNull(book.match(null, "GOD_POTION_2", "God Potion"));
        assertNotNull(book.matchIncludingListed(null, "GOD_POTION_2", "God Potion"));

        SessionStats stats = new SessionStats();
        stats.recordBuy(10_000_000L, 12_000_000L);
        var snap = stats.snapshot();
        assertEquals(1, snap.buys());
        assertEquals(10_000_000L, snap.spent());
        assertTrue(snap.estProfit() > 1_000_000L);
        stats.reset();
        assertEquals(0, stats.snapshot().buys());
    }
}
