package net.skyah.mod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiBuyHistoryTest {
    @Test
    void multipleIdenticalBuysAtSamePriceNeverOverwriteEachOther(@TempDir Path dir) {
        Path file = dir.resolve("buys.json");
        PurchaseBook book = new PurchaseBook(file);
        long t0 = 1_796_000_000_000L;

        String u1 = "11111111111111111111111111111111";
        String u2 = "22222222222222222222222222222222";
        book.recordModBuy(u1, "HYPERION", "Heroic Hyperion", 1_500_000_000L, 1_650_000_000L, 1_630_000_000L, "a1", t0);
        book.recordModBuy(u2, "HYPERION", "Heroic Hyperion", 1_500_000_000L, 1_680_000_000L, 1_660_000_000L, "a2", t0 + 10_000L);

        assertEquals(2, book.size());
        assertEquals(1_650_000_000L, book.match(u1, "HYPERION", "Heroic Hyperion").entry().targetSell);
        assertEquals(1_680_000_000L, book.match(u2, "HYPERION", "Heroic Hyperion").entry().targetSell);

        book.recordModBuy(null, "GOD_POTION_2", "God Potion", 1_500_000L, 2_000_000L, null, null, t0 + 20_000L);
        book.recordModBuy(null, "GOD_POTION_2", "God Potion", 1_500_000L, 2_100_000L, null, null, t0 + 25_000L);
        assertEquals(2, book.matchAll(null, "GOD_POTION_2", "God Potion").entries().size());
        assertEquals(4, book.size());
    }

    @Test
    void takeViewedConsumesMatchedViewSoSecondBuyDoesNotStealUuid() {
        PurchaseBook book = new PurchaseBook(null);
        long t0 = 1_796_000_000_000L;
        String u1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        book.rememberViewed(u1, "PET_ENDER_DRAGON", "[Lvl 100] Ender Dragon", 500_000_000L, null, t0);

        PurchaseBook.Viewed first = book.takeViewed("[Lvl 100] Ender Dragon", 500_000_000L, t0 + 2_000L);
        assertNotNull(first);
        assertEquals(u1, first.itemUuid());
        assertEquals("PET_ENDER_DRAGON", first.eaId());

        PurchaseBook.Viewed second = book.takeViewed("[Lvl 100] Ender Dragon", 500_000_000L, t0 + 5_000L);
        assertNull(second);
    }

    @Test
    void relistFallbackAndListedHistorySurviveDiskReloadAndServerMerge(@TempDir Path dir) {
        Path file = dir.resolve("buys.json");
        PurchaseBook book = new PurchaseBook(file);
        long now = System.currentTimeMillis();

        String oldUuid = "33333333333333333333333333333333";
        PurchaseBook.Entry oldItem = book.recordModBuy(
                oldUuid, "WARDEN_HELMET", "Warden Helmet", 75_000_000L, 92_000_000L, 90_000_000L, "aid_old",
                now - 5L * 86_400_000L);
        String relistUuid = "44444444444444444444444444444444";
        PurchaseBook.Entry listedItem = book.recordModBuy(
                relistUuid, "GIANTS_SWORD", "Giant's Sword", 140_000_000L, 162_000_000L, 160_000_000L, "aid_gs",
                now - 2L * 3_600_000L);

        assertTrue(book.consume(listedItem));
        assertEquals(1, book.size());
        assertEquals(1, book.listedCount());

        String serverJson = "{\"type\":\"buys\",\"items\":["
                + "{\"item_uuid\":\"" + relistUuid + "\",\"ea_id\":\"GIANTS_SWORD\",\"name\":\"Giant's Sword\","
                + "\"buy_price\":140000000,\"bought_at_ms\":" + (now - 2L * 3_600_000L) + "},"
                + "{\"item_uuid\":\"55555555555555555555555555555555\",\"ea_id\":\"TERMINATOR\",\"name\":\"Terminator\","
                + "\"buy_price\":550000000,\"target_sell_price\":610000000,\"bought_at_ms\":" + (now - 60_000L) + "}"
                + "]}";
        book.mergeServerJson(serverJson, now);

        assertNotNull(book.match(oldUuid, "WARDEN_HELMET", "Warden Helmet"));

        assertNull(book.match(relistUuid, "GIANTS_SWORD", "Giant's Sword"));
        assertEquals(2, book.size());

        PurchaseBook reloaded = new PurchaseBook(file);
        reloaded.load();
        assertEquals(2, reloaded.size());
        assertEquals(1, reloaded.listedCount());
        assertEquals(3, reloaded.totalCount());

        PurchaseBook.MatchList relistHits = reloaded.matchForRelist(relistUuid, "GIANTS_SWORD", "Giant's Sword");
        assertFalse(relistHits.isEmpty());
        assertTrue(relistHits.fromListed());
        assertTrue(relistHits.byUuid());
        assertEquals(140_000_000L, relistHits.entries().get(0).buyPrice);
        assertEquals(162_000_000L, relistHits.entries().get(0).targetSell);

        assertTrue(reloaded.restoreOpen(relistHits.entries().get(0)));
        assertEquals(3, reloaded.size());
        assertEquals(0, reloaded.listedCount());
        assertTrue(reloaded.remove(oldItem));
        assertEquals(2, reloaded.size());
    }

    @Test
    void skyAhPanelRemembersMultipleOpenedDealsAndSynthesizesFromPurchaseBook() {
        SkyAhPanel.clear();
        long t0 = 1_796_000_000_000L;

        Flip f1 = new Flip();
        f1.auctionId = "aid1";
        f1.name = "Heroic Hyperion";
        f1.price = 1_500_000_000L;
        f1.targetSellPrice = 1_650_000_000L;
        f1.floor = 1_630_000_000L;

        Flip f2 = new Flip();
        f2.auctionId = "aid2";
        f2.name = "Warden Helmet";
        f2.price = 75_000_000L;
        f2.targetSellPrice = 92_000_000L;

        Flip f3 = new Flip();
        f3.auctionId = "aid3";
        f3.name = "Heroic Hyperion";
        f3.price = 1_550_000_000L;
        f3.targetSellPrice = 1_700_000_000L;

        SkyAhPanel.recordOpened(f1, t0);

        String u1 = "66666666666666666666666666666666";
        assertSame(f1, SkyAhPanel.matchOpened(u1, "Heroic Hyperion ✪✪✪✪✪", 1_500_000_000L, t0 + 1_000L));

        SkyAhPanel.recordOpened(f2, t0 + 5_000L);
        SkyAhPanel.recordOpened(f3, t0 + 10_000L);

        assertSame(f1, SkyAhPanel.matchOpened(u1, "Heroic Hyperion", 1_500_000_000L, t0 + 60_000L));
        assertSame(f2, SkyAhPanel.matchOpened(null, "Warden Helmet", 75_000_000L, t0 + 60_000L));
        String u3 = "77777777777777777777777777777777";
        assertSame(f3, SkyAhPanel.matchOpened(u3, "Heroic Hyperion", 1_550_000_000L, t0 + 60_000L));

        PurchaseBook.Entry entry = new PurchaseBook.Entry(
                u1, "HYPERION", "Heroic Hyperion", "§dHeroic Hyperion",
                1_500_000_000L, 1_650_000_000L, 1_630_000_000L, "aid1", t0, "mod");
        Flip synth = SkyAhPanel.flipFromPurchase(entry);
        assertNotNull(synth);
        assertEquals(1_650_000_000L, synth.targetSellPrice);
        assertEquals(HypixelFees.netProfit(1_500_000_000L, 1_650_000_000L), synth.expectedProfit);
        assertEquals("below", synth.floorVsTarget);

        SkyAhPanel.clear();
    }

    @Test
    void flipChatFindsNormalizedNameAndExactPriceAcrossMultipleDeals() {
        long now = System.currentTimeMillis();
        Flip a = new Flip();
        a.auctionId = "fc_a";
        a.name = "Heroic Hyperion ✪✪✪✪✪";
        a.price = 1_500_000_000L;
        a.receivedAt = now - 5_000L;
        Flip b = new Flip();
        b.auctionId = "fc_b";
        b.name = "Heroic Hyperion";
        b.price = 1_560_000_000L;
        b.receivedAt = now;
        FlipChat.remember(a);
        FlipChat.remember(b);

        assertSame(a, FlipChat.findByNameAndPrice("Heroic Hyperion", 1_500_000_000L, now + 1_000L, 60_000L));
        assertSame(b, FlipChat.findByNameAndPrice("Heroic Hyperion", 1_560_000_000L, now + 1_000L, 60_000L));
    }

    @Test
    void marketCheckHandlesUnparseableBinLineWithoutNpeAndFormatsAge() {
        assertNull(MarketCheckLogic.parseManageBin(List.of("§7Buy it now: §6Loading...")));
        assertNull(MarketCheckLogic.parseManageBin(List.of("§7Buy it now: §6")));

        assertEquals("now", SkyAhBuysScreen.formatAge(10_000L));
        assertEquals("5m", SkyAhBuysScreen.formatAge(5 * 60_000L));
        assertEquals("3h", SkyAhBuysScreen.formatAge(3 * 3_600_000L));
        assertEquals("2d", SkyAhBuysScreen.formatAge(2 * 86_400_000L));
    }
}
