package net.skyah.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueMissReporterTest {
    private static ValueBundle bundleWithImprove(String improveJson) throws IOException {
        String imp = improveJson == null ? "" : ",\"improve\":" + improveJson;
        return ValueBundle.parse(new StringReader(
                "{\"schema\":2,\"updated\":1796039400,\"live_updated\":1796039500,"
                        + "\"items\":{\"HYPERION\":{\"base\":800000000}},"
                        + "\"pets\":{\"TIGER|LEGENDARY\":{\"low\":1000000,\"max\":30000000}}"
                        + imp + "}"));
    }

    private static ValueBundle sampleBundle() throws IOException {
        return bundleWithImprove("{\"mode\":\"all\",\"reasons\":[\"no_base\",\"unpriced\"],\"max_per_session\":25,\"sample_pct\":100}");
    }

    private static LocalValueCalc.Result miss(String tag, boolean pet) {
        return new LocalValueCalc.Result(tag, pet, 1, null, 0, null, List.of(), List.of(), List.of(), 1.0);
    }

    private static LocalValueCalc.Result pricedWithUnpriced(String tag, List<String> unpriced) {
        return new LocalValueCalc.Result(tag, false, 1, 100_000_000L, 0, 100_000_000L,
                List.of(), List.of(), unpriced, 1.0);
    }

    @Test
    void ignoresSmallUnhealthyBundlesAndIgnoredTagsAndPricedItems() throws IOException {
        ValueBundle small = sampleBundle();
        List<String> sent = new ArrayList<>();

        ValueMissReporter strict = new ValueMissReporter(1000, 100, "0.3.3", () -> 1_000L,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});
        assertFalse(strict.record(small, miss("NEW_SWORD", false)));

        ValueMissReporter r = new ValueMissReporter(1, 1, "0.3.3", () -> 1_000L,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});
        assertFalse(r.record(small, miss("SKYBLOCK_MENU", false)));
        assertFalse(r.record(small, miss("PET", true)));
        assertFalse(r.record(small, miss("ENCHANTED_BOOK", false)));
        assertFalse(r.record(small, pricedWithUnpriced("HYPERION", List.of("shiny", "rare_color"))));
        assertEquals(0, r.pendingCount());
    }

    @Test
    void deduplicatesAndBatchesAnonymousReports() throws IOException {
        ValueBundle bundle = sampleBundle();
        AtomicLong now = new AtomicLong(100_000L);
        List<String> sent = new ArrayList<>();
        ValueMissReporter r = new ValueMissReporter(1, 1, "0.3.3", now::get,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});

        assertTrue(r.record(bundle, miss("BRAND_NEW_ITEM", false)));

        assertFalse(r.record(bundle, miss("BRAND_NEW_ITEM", false)));
        assertTrue(r.record(bundle, pricedWithUnpriced("HYPERION", List.of("shiny", "dye DYE_NEW"))));
        assertEquals(2, r.pendingCount());

        assertFalse(r.flushIfDue());
        assertEquals(0, sent.size());

        now.addAndGet(ValueMissReporter.FLUSH_INTERVAL_MS);
        assertTrue(r.flushIfDue());
        assertEquals(1, sent.size());
        assertEquals(0, r.pendingCount());

        JsonObject payload = JsonParser.parseString(sent.get(0)).getAsJsonObject();
        assertEquals(1, payload.get("v").getAsInt());
        assertEquals("0.3.3", payload.get("mod").getAsString());
        assertEquals(1796039400L, payload.get("bundle").getAsLong());
        JsonArray items = payload.getAsJsonArray("items");
        assertEquals(2, items.size());
        assertEquals("BRAND_NEW_ITEM", items.get(0).getAsJsonObject().get("tag").getAsString());
        assertEquals("no_base", items.get(0).getAsJsonObject().get("reason").getAsString());
        assertEquals("HYPERION", items.get(1).getAsJsonObject().get("tag").getAsString());
        assertEquals("unpriced", items.get(1).getAsJsonObject().get("reason").getAsString());
        assertEquals(1, items.get(1).getAsJsonObject().getAsJsonArray("unpriced").size());
        assertEquals("dye DYE_NEW", items.get(1).getAsJsonObject().getAsJsonArray("unpriced").get(0).getAsString());
    }

    @Test
    void circuitBreakerTripsOnBurstOfNoBaseMissesAndClearsQueue() throws IOException {
        ValueBundle bundle = sampleBundle();
        AtomicLong now = new AtomicLong(100_000L);
        List<String> sent = new ArrayList<>();
        ValueMissReporter r = new ValueMissReporter(1, 1, "0.3.3", now::get,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});

        for (int i = 0; i < ValueMissReporter.BURST_MAX_NO_BASE - 1; i++) {
            assertTrue(r.record(bundle, miss("BROKEN_ITEM_" + i, false)));
        }
        assertFalse(r.isTripped());

        assertFalse(r.record(bundle, miss("BROKEN_ITEM_TRIGGER", false)));
        assertTrue(r.isTripped());
        assertEquals(0, r.pendingCount());

        now.addAndGet(120_000L);
        assertFalse(r.record(bundle, miss("LATER_ITEM", false)));
        assertFalse(r.flushIfDue());
        assertEquals(0, sent.size());
    }

    @Test
    void server410KillSwitchSilencesSession() throws IOException {
        ValueBundle bundle = sampleBundle();
        AtomicLong now = new AtomicLong(100_000L);
        ValueMissReporter r = new ValueMissReporter(1, 1, "0.3.3", now::get,
                Runnable::run, body -> 410, msg -> {});
        assertTrue(r.record(bundle, miss("NEW_ITEM_1", false)));
        now.addAndGet(ValueMissReporter.FLUSH_INTERVAL_MS);
        assertTrue(r.flushIfDue());
        assertTrue(r.isTripped());
        assertFalse(r.record(bundle, miss("NEW_ITEM_2", false)));
    }

    @Test
    void hardSessionCapStopsAfterMaxReports() throws IOException {
        ValueBundle bundle = sampleBundle();
        AtomicLong now = new AtomicLong(100_000L);
        List<String> sent = new ArrayList<>();
        ValueMissReporter r = new ValueMissReporter(1, 1, "0.3.3", now::get,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});

        for (int i = 0; i < ValueMissReporter.MAX_SESSION_REPORTS; i++) {
            now.addAndGet(5_000L);
            assertTrue(r.record(bundle, miss("SPREAD_ITEM_" + i, false)));
        }
        assertFalse(r.isTripped());

        now.addAndGet(5_000L);
        assertFalse(r.record(bundle, miss("SPREAD_ITEM_OVER_CAP", false)));
    }

    @Test
    void obeysServerPolicyModesOffOnlyExceptReasonsSamplingAndCap() throws IOException {
        List<String> sent = new ArrayList<>();

        ValueBundle noPolicy = bundleWithImprove(null);
        ValueBundle offPolicy = bundleWithImprove("{\"mode\":\"off\"}");
        ValueMissReporter rOff = new ValueMissReporter(1, 1, 0, "0.3.3", () -> 1_000L,
                Runnable::run, body -> { sent.add(body); return 200; }, msg -> {});
        assertFalse(rOff.record(noPolicy, miss("NEW_SWORD", false)));
        assertFalse(rOff.record(offPolicy, miss("NEW_SWORD", false)));

        ValueBundle only = bundleWithImprove(
                "{\"mode\":\"only\",\"tags\":[\"TARGET_SWORD\",\"DYE_*\",\"dye *\"],\"reasons\":[\"no_base\",\"unpriced\"],\"max_per_session\":3,\"sample_pct\":50}");

        ValueMissReporter sampledOut = new ValueMissReporter(1, 1, 75, "0.3.3", () -> 1_000L,
                Runnable::run, body -> 200, msg -> {});
        assertFalse(sampledOut.record(only, miss("TARGET_SWORD", false)));

        ValueMissReporter rOnly = new ValueMissReporter(1, 1, 10, "0.3.3", () -> 1_000L,
                Runnable::run, body -> 200, msg -> {});
        assertFalse(rOnly.record(only, miss("OTHER_ITEM", false)));
        assertTrue(rOnly.record(only, miss("TARGET_SWORD", false)));
        assertTrue(rOnly.record(only, miss("DYE_AQUA_NEW", false)));
        assertTrue(rOnly.record(only, pricedWithUnpriced("HYPERION", List.of("dye DYE_NEW"))));

        assertFalse(rOnly.record(only, miss("DYE_SECOND", false)));

        ValueBundle except = bundleWithImprove(
                "{\"mode\":\"except\",\"tags\":[\"SOULBOUND_*\",\"IGNORE_ME\"],\"reasons\":[\"no_base\"],\"max_per_session\":10,\"sample_pct\":100}");
        ValueMissReporter rEx = new ValueMissReporter(1, 1, 0, "0.3.3", () -> 1_000L,
                Runnable::run, body -> 200, msg -> {});
        assertFalse(rEx.record(except, miss("SOULBOUND_QUEST_RING", false)));
        assertFalse(rEx.record(except, miss("IGNORE_ME", false)));
        assertFalse(rEx.record(except, pricedWithUnpriced("HYPERION", List.of("dye DYE_NEW"))));
        assertTrue(rEx.record(except, miss("NEW_DROP_ITEM", false)));
    }
}
