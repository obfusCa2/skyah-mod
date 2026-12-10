package net.skyah.mod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChartAndDetailTest {
    @Test
    void spikeFilterRemovesSingleMispriceWithoutFlatteningRealRange() {
        double[] prices = {
                270e6, 285e6, 265e6, 290e6, 278e6, 27.5e6, 280e6, 295e6, 310e6, 275e6, 282e6
        };
        double[] bounds = ChartMath.robustRange(List.of(prices), 3.0, 6);
        assertNotNull(bounds);
        assertTrue(bounds[0] >= 250e6, "outlier should not drag floor down: " + bounds[0]);
        assertTrue(bounds[1] <= 320e6, "ceiling stays tight: " + bounds[1]);

        ChartMath.NiceScale sc = ChartMath.niceScale(bounds[0], bounds[1], 4);
        assertTrue(sc.lo() >= 240e6 && sc.lo() <= 270e6, "nice lo: " + sc.lo());
        assertTrue(sc.hi() >= 310e6 && sc.hi() <= 350e6, "nice hi: " + sc.hi());
        assertFalse(sc.ticks().isEmpty());
    }

    @Test
    void resolveLowestBinHandlesNullAhLowestBinWithoutUnboxingNpe() {
        PriceCache.AhStats ahNoBin = new PriceCache.AhStats("Rare Item", null, null, 0, 50_000_000L, 2);
        assertNull(PriceCache.resolveLowestBin(null, ahNoBin));

        PriceCache.AhStats ahWithBin = new PriceCache.AhStats("Rare Item", 45_000_000L, 45_000_000L, 1, 50_000_000L, 2);
        assertEquals(45_000_000L, PriceCache.resolveLowestBin(null, ahWithBin));

        PriceCache.Lbin live = new PriceCache.Lbin(42_000_000L, 42_000_000L, 3);
        assertEquals(42_000_000L, PriceCache.resolveLowestBin(live, ahNoBin));
    }

    @Test
    void compactEaStripsPersonalIdsAndKeepsModifiers() {
        JsonObject ea = JsonParser.parseString("""
                {
                  "id": "TITANIUM_DRILL_3",
                  "uuid": "secret-item-uuid",
                  "timestamp": "12/09/26 4:10 PM",
                  "originTag": "CRAFTING_GRID_COLLECT",
                  "rarity_upgrades": 1,
                  "drill_part_engine": "ruby_polished_drill_engine",
                  "enchantments": {"ultimate_flowstate": 3}
                }
                """).getAsJsonObject();
        JsonObject compact = ItemDetailClient.compactEa(ea);
        assertNotNull(compact);
        assertFalse(compact.has("uuid"));
        assertFalse(compact.has("timestamp"));
        assertFalse(compact.has("originTag"));
        assertEquals("TITANIUM_DRILL_3", compact.get("id").getAsString());
        assertEquals(1, compact.get("rarity_upgrades").getAsInt());
        assertEquals("ruby_polished_drill_engine", compact.get("drill_part_engine").getAsString());
    }

    @Test
    void listedPriceAndPetLevelParseCleanly() {
        List<String> lore = List.of(
                "§7Seller: §bSomeone",
                "§7Buy it now: §6295,000,000 coins",
                "§eClick to inspect!"
        );
        assertEquals(295_000_000L, ItemDetailClient.parseListedPrice(lore));
        assertEquals(100, ItemDetailClient.parsePetLevelFromName("§7[Lvl 100] §6Golden Dragon"));
        assertNull(ItemDetailClient.parsePetLevelFromName("§6Hyperion"));
    }

    @Test
    void quotaCountdownRefillsAccuratelyOverTime() {
        long t0 = 1_000_000L;
        ItemDetailClient.Quota q = new ItemDetailClient.Quota(2, 3, 60, 45, "free", t0);
        assertEquals(2, q.liveTokens(t0));
        assertEquals(45, q.liveNextSec(t0));
        assertEquals(2, q.liveTokens(t0 + 44_000L));
        assertEquals(1, q.liveNextSec(t0 + 44_000L));
        assertEquals(3, q.liveTokens(t0 + 45_000L));
        assertEquals(0, q.liveNextSec(t0 + 45_000L));
    }

    @Test
    void detailResultAndLoreParseAndBuildPlot() {
        long nowMs = 1_796_900_000_000L;
        JsonObject resJson = JsonParser.parseString("""
                {
                  "type": "item_detail_res",
                  "req_id": 7,
                  "ok": true,
                  "ea_id": "TITANIUM_DRILL_3",
                  "mode": "engine",
                  "range": "1w",
                  "engine_ok": true,
                  "estimate": {
                    "fair": 340000000,
                    "quicksell": 318000000,
                    "q1": 320000000,
                    "q3": 360000000,
                    "n": 12,
                    "ess": 10.5,
                    "confidence": 4,
                    "sell_time_s": 7200
                  },
                  "summary": {
                    "avg_price": 340000000,
                    "total_sales": 12,
                    "sell_time_p70": 7200,
                    "lbin": 329000000,
                    "active": 4,
                    "bucket_minutes": 120
                  },
                  "chips": [
                    {"key": "recombobulated", "val": "true", "label": "Recomb", "on": true},
                    {"key": "drill_engine", "val": "ruby_polished_drill_engine", "label": "Ruby Eng", "on": true}
                  ],
                  "buckets": [
                    {"t": 1796800000, "typ": 330000000, "avg": 332000000, "min": 320000000, "max": 345000000, "n": 3, "s": 7000, "aid": "aid1", "rf": "auspicious"},
                    {"t": 1796850000, "typ": 345000000, "avg": 345000000, "min": 340000000, "max": 350000000, "n": 2, "s": 5400, "aid": "aid2", "rf": "auspicious"}
                  ],
                  "samples": [
                    {"t": 1796800000, "p": 330000000, "raw": 335000000, "s": 7000, "aid": "aid1", "rf": "auspicious", "st": 0},
                    {"t": 1796850000, "p": 345000000, "s": 5400, "aid": "aid2", "rf": "auspicious", "st": 0}
                  ],
                  "quota": {"tokens": 14, "max": 15, "refill_s": 5, "next_s": 5, "tier": "active"}
                }
                """).getAsJsonObject();

        ItemDetailClient.DetailResult res = ItemDetailClient.parseDetailResult(resJson, nowMs);
        assertNotNull(res);
        assertTrue(res.ok());
        assertEquals("engine", res.mode());
        assertEquals(340_000_000L, res.estimate().fair());
        assertEquals(329_000_000L, res.summary().lbin());
        assertEquals(2, res.chips().size());
        assertEquals(2, res.samples().size());
        assertEquals(14, res.quota().tokens());

        AhHistoryModel.DetailPlot plot = AhHistoryModel.buildDetailPlot(res, 1, 325_000_000L, 4, ZoneOffset.UTC);
        assertNotNull(plot);
        assertEquals(2, plot.line().size());
        assertEquals(2, plot.dots().size());
        assertNotNull(plot.q1Y());
        assertNotNull(plot.q3Y());
        assertNotNull(plot.refY());

        Map<String, ItemDetailClient.SoldLore> lore = ItemDetailClient.parseLoreResult(
                "{\"type\":\"item_lore_res\",\"lore\":{\"aid1\":{\"name\":\"§6Drill\",\"lore\":[\"§8Breaking Power 9\",\"§9Compact VII\"]}}}");
        assertEquals(1, lore.size());
        assertEquals("§6Drill", lore.get("aid1").name());
        assertEquals(2, lore.get("aid1").lines().size());
    }

    @Test
    void monotoneSplineInterpolatesSmoothlyWithoutOvershoot() {
        double[] xs = {0.0, 10.0, 20.0, 30.0};
        double[] ys = {100.0, 100.0, 200.0, 200.0};
        ChartMath.MonotoneSpline sp = ChartMath.spline(xs, ys);
        assertEquals(100.0, sp.eval(-5.0), 1e-6);
        assertEquals(100.0, sp.eval(0.0), 1e-6);
        assertEquals(100.0, sp.eval(5.0), 1e-6);
        double mid = sp.eval(15.0);
        assertTrue(mid > 100.0 && mid < 200.0, "midpoint in bounds: " + mid);
        assertEquals(200.0, sp.eval(25.0), 1e-6);
        assertEquals(200.0, sp.eval(40.0), 1e-6);
    }

    @Test
    void v2SparklineBucketsHourlyRowsFiltersOutliersAndComputesRobustTrend() {
        long end = 1_796_900_000L;
        java.util.ArrayList<AhHistoryModel.Row> rows = new java.util.ArrayList<>();
        for (int h = 0; h < 168; h++) {
            long ts = end - (167L - h) * 3_600L;
            long p50 = h >= 144 ? 280_000_000L : 270_000_000L;
            long clean = p50;
            if (h == 0) {
                p50 = 340_000_000L;
                clean = 340_000_000L;
            } else if (h == 90) {
                p50 = 27_500_000L;
                clean = 27_500_000L;
            }
            rows.add(new AhHistoryModel.Row(ts, 4, p50 - 10_000_000L, p50, p50 + 10_000_000L, p50, clean, 3600L));
        }
        AhHistoryModel.History hist = new AhHistoryModel.History("TITANIUM_DRILL_3", "hour", rows);
        AhHistoryModel.Sparkline sp = AhHistoryModel.buildSparkline(hist, AhHistoryModel.Range.WEEK.spanSec,
                250_000_000L, 275_000_000L);
        assertNotNull(sp);
        assertTrue(sp.cleanSeries(), "deal close to clean_p50 should pick clean series");
        assertTrue(sp.points().size() <= 21 && sp.points().size() >= 15, "8h bucketed count=" + sp.points().size());
        assertTrue(sp.pctChange() > 2.5 && sp.pctChange() < 5.0, "true 24h vs 6d trend=" + sp.pctChange());
        assertTrue(sp.minVal() >= 250_000_000.0, "typo spike must not drag min down: " + sp.minVal());
        assertNotNull(sp.buyY(), "comparable buy price gets dashed reference line");
        assertTrue(sp.salesPerDay() > 90.0 && sp.salesPerDay() < 100.0);

        AhHistoryModel.Sparkline upg = AhHistoryModel.buildSparkline(hist, AhHistoryModel.Range.WEEK.spanSec,
                995_000_000L, 1_000_000_000L);
        assertNotNull(upg);
        assertFalse(upg.cleanSeries());
        assertNull(upg.buyY());
    }

    @Test
    void activeListCooldownAndBazaarNetSpreadParseAccurately() {
        long nowMs = 1_796_900_000_000L;
        JsonObject cdJson = JsonParser.parseString("""
                {
                  "type": "item_detail_res",
                  "req_id": 9,
                  "ok": false,
                  "error": "cooldown",
                  "retry_ms": 750,
                  "quota": {"tokens": 14, "max": 15, "refill_s": 5, "next_s": 5, "cooldown_ms": 1000, "tier": "active"}
                }
                """).getAsJsonObject();
        ItemDetailClient.DetailResult cd = ItemDetailClient.parseDetailResult(cdJson, nowMs);
        assertNotNull(cd);
        assertFalse(cd.ok());
        assertEquals("cooldown", cd.error());
        assertEquals(750L, cd.retryMs());
        assertEquals(1000, cd.quota().cooldownMs());

        JsonObject okJson = JsonParser.parseString("""
                {
                  "type": "item_detail_res",
                  "req_id": 10,
                  "ok": true,
                  "ea_id": "HYPERION",
                  "mode": "engine",
                  "range": "1w",
                  "engine_ok": true,
                  "summary": {"avg_price": 1000000000, "total_sales": 10, "lbin": 995000000, "active": 6, "bucket_minutes": 60},
                  "active_list": [
                    {"aid": "aid_live_1", "price": 995000000, "name": "Heroic Hyperion", "stars": 5, "recomb": true, "reforge": "heroic", "started_at": 1796899000}
                  ],
                  "buckets": [],
                  "samples": []
                }
                """).getAsJsonObject();
        ItemDetailClient.DetailResult res = ItemDetailClient.parseDetailResult(okJson, nowMs);
        assertNotNull(res);
        assertEquals(1, res.activeList().size());
        ItemDetailClient.ActiveListing first = res.activeList().get(0);
        assertEquals("aid_live_1", first.aid());
        assertEquals(995_000_000L, first.price());
        assertEquals(5, first.stars());
        assertTrue(first.recomb());
        assertEquals("heroic", first.reforge());

        double net = HypixelFees.bazaarNetSpread(208_420.0, 204_890.0);
        assertEquals(924.75, net, 0.01);

        assertTrue(HypixelFees.bazaarNetSpread(101.0, 100.0) < 0.0);
    }

    @Test
    void relistFeesPetLbinGuardAndMenuParsingMatchHypixel() {
        assertEquals(18_453L, HypixelFees.listingFee(1_840_800L) + HypixelFees.durationFee(6));
        assertEquals(36_861L, HypixelFees.totalTax(1_840_800L, 6));

        assertTrue(HypixelFees.isBaseLbinIncompatible("PET_SILVERFISH", 1_840_800L, 30_000L));
        assertEquals(1_840_800L, HypixelFees.recommendedPrice("PET_SILVERFISH", 1_840_800L, 30_000L, 495_000L));

        assertEquals(1_800_000_000L, HypixelFees.recommendedPrice("HYPERION", 1_800_000_000L, 900_000_000L, 950_000_000L));

        assertEquals(19_900_000L, HypixelFees.recommendedPrice("SPIRIT_SCEPTRE", 21_000_000L, 20_000_000L, 20_500_000L));

        SkyAhRelistPanel.MenuPricing mp = SkyAhRelistPanel.parseMenuPricing(List.of(
                "This item will be added to the auction",
                "Item: [Lvl 63] Silverfish",
                "Auction duration: 6 Hours",
                "Item price: 1,840,800 coins",
                "Creation fee: 18,453 coins"
        ));
        assertEquals("[Lvl 63] Silverfish", mp.itemName());
        assertEquals(1_840_800L, mp.enteredPrice());
        assertEquals(18_453L, mp.creationFee());
        assertEquals(6, mp.durationHours());

        assertEquals("[Lvl 63] Silverfish",
                SkyAhRelistPanel.resolveListingName("AUCTION FOR ITEM:", List.of("[Lvl 63] Silverfish"), mp.itemName(), null));
        assertEquals("Heroic Hyperion",
                SkyAhRelistPanel.resolveListingName("Heroic Hyperion", List.of(), null, null));
    }

    @Test
    void barePetEaIdResolvesSpecificPetAndSparseChartsCenterCleanly() {
        assertTrue(SkyAhPanel.isGenericEaId("PET"));
        assertFalse(SkyAhPanel.isGenericEaId("PET_SILVERFISH"));
        assertEquals("PET_SILVERFISH", SkyAhPanel.petIdFromDisplayName("[Lvl 63] Silverfish"));
        assertEquals("PET_GOLDEN_DRAGON", SkyAhPanel.petIdFromDisplayName("§6[Lvl 100] Golden Dragon ✦"));

        Flip petFlip = new Flip();
        petFlip.eaId = "PET";
        petFlip.name = "[Lvl 63] Silverfish";
        assertEquals("PET_SILVERFISH", SkyAhPanel.resolveBaseId(petFlip, (net.minecraft.world.item.ItemStack) null));

        long end = 1_796_900_000L;
        List<AhHistoryModel.Row> sparseRows = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            sparseRows.add(new AhHistoryModel.Row(end - (60 - i) * 3_600L, 2, 1_200_000L, 1_400_000L, 1_600_000L, 1_400_000L, 1_400_000L, 300L));
        }
        AhHistoryModel.Sparkline sp = AhHistoryModel.buildSparkline(
                new AhHistoryModel.History("FISH_AFFINITY_ARTIFACT", "hour", sparseRows),
                AhHistoryModel.Range.WEEK.spanSec, 1_000_000L, 1_320_000L);
        assertNotNull(sp);
        assertTrue(sp.points().get(0).x() < 0.15, "sparse sparkline must start near left edge, got x=" + sp.points().get(0).x());

        ItemDetailClient.DetailResult oneSale = new ItemDetailClient.DetailResult(
                true, null, 0L, "PEST_TRAP", "engine", "1d", true,
                null,
                new ItemDetailClient.Summary(1_200_000L, 1, 300L, null, 0, 60),
                List.of(),
                List.of(new ItemDetailClient.Bucket(end - 3_600L, 1_200_000L, 1_200_000L, 1_200_000L, 1_200_000L, 1, 300L, "a1", "")),
                List.of(new ItemDetailClient.Sample(end, 1_200_000L, 1_200_000L, 300L, "a1", "", 0)),
                List.of(),
                null);
        AhHistoryModel.DetailPlot dp = AhHistoryModel.buildDetailPlot(oneSale, 1, 900_000L, 4, ZoneId.of("UTC"));
        assertNotNull(dp);
        assertEquals(1, dp.dots().size());
        double dx = dp.dots().get(0).x();
        double dy = dp.dots().get(0).y();
        assertTrue(dx > 0.35 && dx < 0.65, "single sale must center horizontally, got x=" + dx);
        assertTrue(dy > 0.05 && dy < 0.90, "single sale must have vertical breathing room, got y=" + dy);
    }

    @Test
    void smoothTrendTamesNoisySpikesHasNoGapsAndMissingLoreClearsLoadingState() {
        long t0 = 1_796_700_000L;
        List<ItemDetailClient.Bucket> buckets = new ArrayList<>();

        for (int i = 0; i < 30; i++) {
            long p = (i == 4 || i == 11) ? 2_000_000L : (i == 15 ? 10_000L : 580_000L + (i % 4) * 30_000L);
            int cnt = (i == 4 || i == 11 || i == 15) ? 1 : 3;
            buckets.add(new ItemDetailClient.Bucket(t0 + i * 7_200L, p, p, p, p, cnt, 300L, "b" + i, ""));
        }
        ItemDetailClient.DetailResult res = new ItemDetailClient.DetailResult(
                true, null, 0L, "ADAPTIVE_HELMET", "base", "1w", false,
                null, new ItemDetailClient.Summary(635_000L, 49, 600L, 800_000L, 9, 120),
                List.of(), buckets, List.of(), List.of(), null);
        AhHistoryModel.DetailPlot dp = AhHistoryModel.buildDetailPlot(res, 1, null, 5, ZoneId.of("UTC"));
        assertNotNull(dp);

        assertTrue(dp.maxGap() >= 1.0, "detail plot must stay continuous, got maxGap=" + dp.maxGap());

        assertTrue(dp.line().size() <= 18 && dp.line().size() >= 6, "unexpected trend size=" + dp.line().size());
        assertTrue(dp.lo() > 100_000.0, "single 10k outlier must not drag Y floor to 0, got lo=" + dp.lo());
        assertTrue(dp.hi() < 1_500_000.0, "single 2M outlier must not blow up Y ceiling, got hi=" + dp.hi());

        assertEquals(dp.xLabels().size(), new java.util.HashSet<>(dp.xLabels()).size(),
                "X labels must be distinct: " + dp.xLabels());

        ItemDetailClient.onLoreFrame("{\"type\":\"item_lore_res\",\"lore\":{},\"missing\":[\"expired_aid_99\"]}");
        assertTrue(ItemDetailClient.isLoreMissing("expired_aid_99"));
        assertEquals("16h", AhHistoryModel.formatSellTime(16 * 3_600L + 20 * 60L));

        List<AhHistoryModel.Row> crashRows = new ArrayList<>();
        long start7d = 1_796_300_000L;
        for (int h = 0; h < 168; h++) {
            long p = h < 110 ? 75_000_000L : 32_000_000L;
            int sales = h < 110 ? 1 : 4;
            crashRows.add(new AhHistoryModel.Row(start7d + h * 3_600L, sales, p, p, p, p, p, 300L));
        }
        AhHistoryModel.Sparkline crashSp = AhHistoryModel.buildSparkline(
                new AhHistoryModel.History("HUNTER_RING", "hour", crashRows),
                AhHistoryModel.Range.WEEK.spanSec, 32_000_000L, 41_800_000L);
        assertNotNull(crashSp);
        double lastX = crashSp.points().get(crashSp.points().size() - 1).x();
        assertTrue(lastX > 0.90, "crash tail must NOT be deleted from sparkline, got lastX=" + lastX);
        assertTrue(crashSp.pctChange() < -45.0, "75M -> 32M crash must show strong negative %, got " + crashSp.pctChange());
        assertTrue(crashSp.lastVal() < crashSp.firstVal(), "plotted curve end must be below start");

        assertEquals("LEGENDARY", ValueRow.rarityFromLore(List.of("aLEGENDARY DUNGEON BOOTS a")));
        assertEquals("LEGENDARY", ValueRow.rarityFromLore(List.of("§6§l§ka§6§lLEGENDARY DUNGEON BOOTS §6§l§ka")));
        assertEquals("MYTHIC", ValueRow.rarityFromLore(List.of("SHINY a MYTHIC SWORD a")));
        assertEquals("LEGENDARY", ValueRow.rarityFromLore(List.of("a LEGENJERRY SWORD a")));
        assertNull(ValueRow.rarityFromLore(List.of("Rare mobs drop this", "")));

        com.google.gson.JsonObject fullEa = new com.google.gson.JsonObject();
        fullEa.addProperty("id", "FINAL_DESTINATION_CHESTPLATE");
        fullEa.addProperty("item_tier", 10);
        fullEa.addProperty("eman_kills", 50000);
        fullEa.addProperty("collected_coins", 1_000_000_000L);
        fullEa.addProperty("uuid", "secret-uuid");
        fullEa.addProperty("originTag", "PRIVATE");
        com.google.gson.JsonObject kept = ItemDetailClient.compactEa(fullEa);
        assertNotNull(kept);
        assertTrue(kept.has("item_tier") && kept.has("eman_kills") && kept.has("collected_coins"));
        assertFalse(kept.has("uuid") || kept.has("originTag"));
    }

    @Test
    void bazaarVolumeSpikesDoNotSquashChartAndWebUrlCarriesMatchedRefAndFilters() {
        double[] buyVol = new double[100];
        double[] sellVol = new double[100];
        for (int i = 0; i < 100; i++) {
            buyVol[i] = 4.0 + (i % 9) * 4.5;
            sellVol[i] = 3.0 + (i % 7) * 5.0;
        }
        buyVol[42] = 560.0;
        buyVol[77] = 370.0;
        double[] vr = ChartMath.volumeRange(List.of(buyVol, sellVol));
        assertEquals(0.0, vr[0], 1e-6);
        assertTrue(vr[1] < 140.0, "isolated volume spikes must be capped so normal activity is readable, got hi=" + vr[1]);
        assertEquals(560.0, vr[2], 1e-6, "clippedPeak must report the raw peak");

        double[] calm = new double[40];
        for (int i = 0; i < 40; i++) {
            calm[i] = 10.0 + i * 2.0;
        }
        double[] vrCalm = ChartMath.volumeRange(List.of(calm));
        assertEquals(0.0, vrCalm[2], 1e-6, "calm volume must not be clipped");
        assertEquals(88.0, vrCalm[1], 1e-6);

        com.google.gson.JsonObject ea = new com.google.gson.JsonObject();
        ea.addProperty("id", "ADAPTIVE_LEGGINGS");
        ea.addProperty("modifier", "ancient");
        ea.addProperty("upgrade_level", 5);
        ea.addProperty("rarity_upgrades", 1);
        com.google.gson.JsonObject item = new com.google.gson.JsonObject();
        item.add("ea", ea);
        item.addProperty("count", 1);
        ItemDetailClient.ItemQuery q = new ItemDetailClient.ItemQuery(
                "ADAPTIVE_LEGGINGS", "Adaptive Leggings", null, item, null, 11_900_000L);
        ItemDetailClient.DetailResult dr = new ItemDetailClient.DetailResult(
                true, null, 0L, "ADAPTIVE_LEGGINGS", "engine", "1w", true,
                null, null, List.of(), List.of(), List.of(), List.of(), null, "nw0123456789abcdef");
        String url = ItemDetailClient.buildWebItemUrl(q, dr);
        assertTrue(url.startsWith("https://skyah.net/item/ADAPTIVE_LEGGINGS?"), url);
        assertTrue(url.contains("auction=nw0123456789abcdef"), url);
        assertTrue(url.contains("recombobulated=true"), url);
        assertTrue(url.contains("stars=5"), url);
        assertTrue(url.contains("reforge=ancient"), url);

        com.google.gson.JsonObject petEa = new com.google.gson.JsonObject();
        petEa.addProperty("id", "PET");
        petEa.addProperty("petInfo", "{\"type\":\"SILVERFISH\",\"tier\":\"LEGENDARY\",\"heldItem\":\"PET_ITEM_MINING_SKILL_BOOST_EPIC\"}");
        com.google.gson.JsonObject petItem = new com.google.gson.JsonObject();
        petItem.add("ea", petEa);
        petItem.addProperty("pet_level", 100);
        ItemDetailClient.ItemQuery pq = new ItemDetailClient.ItemQuery("PET", "[Lvl 100] Silverfish", null, petItem, null, null);
        String petUrl = ItemDetailClient.buildWebItemUrl(pq, null);
        assertTrue(petUrl.startsWith("https://skyah.net/item/PET_SILVERFISH?"), petUrl);
        assertTrue(petUrl.contains("pet_rarity=LEGENDARY"), petUrl);
        assertTrue(petUrl.contains("pet_level_min=100"), petUrl);
        assertTrue(petUrl.contains("pet_level_max=100"), petUrl);
        assertTrue(petUrl.contains("pet_held_item=PET_ITEM_MINING_SKILL_BOOST_EPIC"), petUrl);

        ItemDetailClient.DetailResult noEngineDr = new ItemDetailClient.DetailResult(
                true, null, 0L, "STARRED_ADAPTIVE_CHESTPLATE", "base", "1w", false,
                null, null, List.of(), List.of(), List.of(), List.of(), null, "nw747816944cf34396");
        String noEngUrl = ItemDetailClient.buildWebItemUrl(q, noEngineDr);
        assertFalse(noEngUrl.contains("auction="), "0-comp item must not force empty engine_mode: " + noEngUrl);
        assertTrue(noEngUrl.contains("recombobulated=true"), noEngUrl);

        assertTrue(SkyAhRelistPanel.hasItemModifiers("ADAPTIVE_LEGGINGS", ea, 1));
        assertTrue(SkyAhRelistPanel.hasItemModifiers("PET_SILVERFISH", null, 1));
        assertTrue(SkyAhRelistPanel.hasItemModifiers("BOOSTER_COOKIE", new com.google.gson.JsonObject(), 2));
        assertFalse(SkyAhRelistPanel.hasItemModifiers("ADAPTIVE_LEGGINGS", new com.google.gson.JsonObject(), 1));
        assertTrue(HypixelFees.isBaseLbinIncompatible("ADAPTIVE_LEGGINGS", null, 700_000L, true, 11_900_000L));
        assertEquals(0L, HypixelFees.recommendedPrice("ADAPTIVE_LEGGINGS", null, 700_000L, 1_050_000L, true, 11_900_000L));
        assertEquals(0L, HypixelFees.recommendedPrice("PET_GOLDEN_DRAGON", null, 50_000_000L, 60_000_000L, false, null));
        assertEquals(695_000L, HypixelFees.recommendedPrice("ADAPTIVE_LEGGINGS", null, 700_000L, 1_050_000L, false, 720_000L));

        SkyAhConfig oldCfg = new SkyAhConfig();
        oldCfg.configVersion = 4;
        oldCfg.darkChartGui = false;
        oldCfg.migrate();
        assertEquals(SkyAhConfig.CURRENT_VERSION, oldCfg.configVersion);
        assertTrue(oldCfg.darkChartGui);

        SkyAhConfig v5Light = new SkyAhConfig();
        v5Light.configVersion = 5;
        v5Light.darkChartGui = false;
        v5Light.migrate();
        assertFalse(v5Light.darkChartGui);

        StringBuilder actArr = new StringBuilder("[");
        for (int i = 0; i < 25; i++) {
            if (i > 0) {
                actArr.append(',');
            }
            actArr.append("{\"aid\":\"a").append(i).append("\",\"price\":").append(1_000_000 + i * 50_000)
                    .append(",\"name\":\"Item ").append(i).append("\",\"stars\":5,\"recomb\":true}");
        }
        actArr.append("]");
        ItemDetailClient.DetailResult actRes = ItemDetailClient.parseDetailResult(
                com.google.gson.JsonParser.parseString("{\"ok\":true,\"ea_id\":\"HYPERION\",\"mode\":\"engine\",\"range\":\"1w\",\"active_list\":" + actArr + "}").getAsJsonObject(),
                1_796_900_000_000L);
        assertNotNull(actRes);
        assertEquals(20, actRes.activeList().size());

        SkyAhConfig coupled = new SkyAhConfig();
        assertFalse(coupled.isPanelShown(PanelLayout.SESSION));
        assertTrue(coupled.isPanelShown(PanelLayout.RELIST));
        coupled.setPanelShown(PanelLayout.SESSION, true);
        assertTrue(coupled.sessionHud);
        assertTrue(coupled.isPanelShown(PanelLayout.SESSION));
        assertTrue(PanelLayout.get(coupled.panels, PanelLayout.SESSION).shown);
        coupled.setPanelShown(PanelLayout.SESSION, false);
        assertFalse(coupled.sessionHud);
        assertFalse(PanelLayout.get(coupled.panels, PanelLayout.SESSION).shown);
        coupled.setPanelShown(PanelLayout.RELIST, false);
        assertFalse(coupled.relistPanel);
        assertFalse(coupled.isPanelShown(PanelLayout.RELIST));
        assertFalse(PanelLayout.get(coupled.panels, PanelLayout.RELIST).shown);
    }
}
