package net.skyah.mod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for base-item deal sparklines and in-game item/deal report protocol. */
class ModReportAndChartTest {
    @BeforeEach
    void reset() {
        ModReportLogic.resetForTests();
    }

    @Test
    void sparklineProjectsSevenDayBaseTrendAndHandlesEdgeCases() {
        long t0 = 1_796_000_000L;
        AhHistoryModel.History h = new AhHistoryModel.History("HYPERION", "hour", List.of(
                new AhHistoryModel.Row(t0 - 10L * 86_400L, 5, 1_900_000_000L, 2_000_000_000L, 2_100_000_000L, 2_000_000_000L, 1_950_000_000L, 600L),
                new AhHistoryModel.Row(t0 - 6L * 86_400L, 6, 1_500_000_000L, 1_600_000_000L, 1_700_000_000L, 1_600_000_000L, 1_550_000_000L, 600L),
                new AhHistoryModel.Row(t0 - 3L * 86_400L, 8, 1_450_000_000L, 1_500_000_000L, 1_600_000_000L, 1_520_000_000L, 1_480_000_000L, 500L),
                new AhHistoryModel.Row(t0, 7, 1_380_000_000L, 1_440_000_000L, 1_520_000_000L, 1_450_000_000L, 1_420_000_000L, 450L)
        ));
        AhHistoryModel.Sparkline sp = AhHistoryModel.buildSparkline(h, AhHistoryModel.Range.WEEK.spanSec);
        assertNotNull(sp);
        assertEquals(3, sp.points().size()); // 10d-old row excluded from 7d slice
        assertEquals(1_600_000_000.0, sp.firstVal(), 1.0);
        assertEquals(1_440_000_000.0, sp.lastVal(), 1.0);
        assertEquals(-10.0, sp.pctChange(), 0.01);
        assertTrue(sp.points().get(0).x() == 0.0);
        assertTrue(sp.points().get(2).x() == 1.0);

        // Single row cannot form a sparkline.
        AhHistoryModel.History single = new AhHistoryModel.History("HYPERION", "hour", List.of(h.rows().get(0)));
        assertNull(AhHistoryModel.buildSparkline(single, AhHistoryModel.Range.WEEK.spanSec));
        assertNull(AhHistoryModel.buildSparkline(null, AhHistoryModel.Range.WEEK.spanSec));
    }

    @Test
    void modReportLogicValidatesSanitizesBuildsFramesAndCooldown() {
        assertEquals("HYPERION", ModReportLogic.cleanEaId("  hyperion "));
        assertEquals("PET_ENDER_DRAGON", ModReportLogic.cleanEaId("pet_ender_dragon"));
        assertNull(ModReportLogic.cleanEaId("../bad"));
        assertNull(ModReportLogic.cleanEaId("with space"));
        assertNull(ModReportLogic.cleanEaId(""));

        assertEquals("hello world", ModReportLogic.cleanText("hello\r\n\u0007world  ", 50));
        assertEquals("abc", ModReportLogic.cleanText("abcdef", 3));

        Flip f = new Flip();
        f.eaId = "HYPERION";
        f.auctionId = "4d53e88fb3e9481d96e1e2a7d094d948";
        f.price = 1_500_000_000L;
        f.targetSellPrice = 1_750_000_000L;
        f.floor = 1_680_000_000L;

        String frame = ModReportLogic.buildFrame("hyperion", "Heroic Hyperion", f,
                ModReportLogic.Reason.TOO_HIGH, "crash\ntoday", "0.3.3");
        assertNotNull(frame);
        JsonObject o = JsonParser.parseString(frame).getAsJsonObject();
        assertEquals("report", o.get("type").getAsString());
        assertEquals(1, o.get("v").getAsInt());
        assertEquals("HYPERION", o.get("ea_id").getAsString());
        assertEquals("too_high", o.get("reason").getAsString());
        assertEquals("Heroic Hyperion", o.get("item_name").getAsString());
        assertEquals("4d53e88fb3e9481d96e1e2a7d094d948", o.get("auction_id").getAsString());
        assertEquals("crash today", o.get("details").getAsString());
        assertEquals(1_500_000_000L, o.get("ask_price").getAsLong());
        assertEquals(1_750_000_000L, o.get("target_price").getAsLong());
        assertEquals(1_680_000_000L, o.get("floor_price").getAsLong());

        // Synthetic /skyah test auctionId is never sent as a real auction_id.
        f.auctionId = "test";
        JsonObject testFrame = JsonParser.parseString(
                ModReportLogic.buildFrame("HYPERION", "Hyperion", f, ModReportLogic.Reason.OTHER, "", "0.3.3")
        ).getAsJsonObject();
        assertFalse(testFrame.has("auction_id"));

        // Cooldown prevents accidental rapid re-submits.
        long now = 1_796_300_000_000L;
        assertFalse(ModReportLogic.onCooldown("HYPERION", "aid1", now));
        ModReportLogic.markSent("HYPERION", "aid1", now);
        assertTrue(ModReportLogic.onCooldown("HYPERION", "aid1", now + 5_000L));
        assertFalse(ModReportLogic.onCooldown("HYPERION", "aid2", now + 5_000L));
        assertFalse(ModReportLogic.onCooldown("HYPERION", "aid1", now + ModReportLogic.COOLDOWN_MS + 1L));
    }

    @Test
    void modReportAckParsingAndListenerDispatch() {
        AtomicReference<ModReportLogic.Ack> got = new AtomicReference<>();
        ModReportLogic.setAckListener(got::set);

        ModReportLogic.onServerAck("{\"type\":\"report_ack\",\"ok\":true}");
        assertNotNull(got.get());
        assertTrue(got.get().ok());
        assertTrue(got.get().message().contains("Thank you"));

        ModReportLogic.Ack dup = ModReportLogic.parseAck("{\"type\":\"report_ack\",\"ok\":false,\"code\":\"duplicate\"}");
        assertNotNull(dup);
        assertFalse(dup.ok());
        assertEquals("duplicate", dup.code());

        ModReportLogic.Ack rl = ModReportLogic.parseAck("{\"type\":\"report_ack\",\"ok\":false,\"code\":\"rate_limit\"}");
        assertNotNull(rl);
        assertFalse(rl.ok());
        assertTrue(rl.message().toLowerCase().contains("too many"));
    }

    @Test
    void dealChartEnabledByDefaultInConfig() {
        SkyAhConfig cfg = new SkyAhConfig();
        assertTrue(cfg.dealChart);
    }
}
