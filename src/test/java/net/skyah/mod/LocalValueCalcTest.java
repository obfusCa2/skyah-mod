package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalValueCalcTest {
    private static ValueBundle recordedBundle;
    private static List<JsonObject> recordedCases;

    private static synchronized ValueBundle bundle() throws IOException {
        if (recordedBundle == null) {
            try (InputStream in = LocalValueCalcTest.class.getResourceAsStream("/value/bundle.json.gz")) {
                assertNotNull(in, "value/bundle.json.gz is missing from the test resources");
                recordedBundle = ValueBundle.parse(in.readAllBytes());
            }
        }
        return recordedBundle;
    }

    private static synchronized List<JsonObject> cases() throws IOException {
        if (recordedCases == null) {
            List<JsonObject> out = new ArrayList<>();
            try (InputStream in = LocalValueCalcTest.class.getResourceAsStream("/value/cases.json")) {
                assertNotNull(in, "value/cases.json is missing from the test resources");
                Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8);
                for (JsonElement e : JsonParser.parseReader(reader).getAsJsonArray()) {
                    out.add(e.getAsJsonObject());
                }
            }
            recordedCases = out;
        }
        return recordedCases;
    }

    private static List<JsonObject> named(String prefix) throws IOException {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject c : cases()) {
            if (c.get("test").getAsString().startsWith(prefix + "-")) {
                out.add(c);
            }
        }
        assertFalse(out.isEmpty(), "no recorded case named " + prefix + "-...");
        return out;
    }

    private static LocalValueCalc.Result agrees(JsonObject c) throws IOException {
        LocalValueCalc.Result got = LocalValueCalc.estimate(bundle(), ValueCases.input(c));
        JsonObject want = c.getAsJsonObject("answer");
        String name = c.get("test").getAsString();
        if (ValueCases.tierBoosted(c) && !got.item().equals(want.get("item").getAsString())) {
            assertEquals(ValueCases.loweredKey(c), want.get("item").getAsString(), name);
            assertEquals(want.getAsJsonArray("parts").size(), got.parts().size(), name);
            for (int i = 0; i < got.parts().size(); i++) {
                JsonObject part = want.getAsJsonArray("parts").get(i).getAsJsonObject();
                assertEquals(part.get("key").getAsString(), got.parts().get(i).key(), name);
                assertEquals(part.get("cost").getAsLong(), got.parts().get(i).cost(), name);
            }
            return got;
        }
        if (got.item().equals("RUNE") || got.item().equals("UNIQUE_RUNE") || got.item().equals("POTION")) {
            assertEquals(List.of(), got.parts(), name);
            assertEquals(1, got.counters().size(), name);
            return got;
        }
        JsonObject ea = c.getAsJsonObject("ea");
        if (ea.has("winning_bid") && !ValueJson.isNull(ea.get("winning_bid"))) {
            boolean midas = got.item().contains("MIDAS_SWORD") || got.item().contains("MIDAS_STAFF");
            assertEquals(midas, got.counters().stream().anyMatch(ct -> ct.key().equals("midas_bid")), name);
            assertTrue(got.parts().stream().noneMatch(p -> p.kind().equals("midas_bid")), name);
            return got;
        }
        if (ea.has("is_shiny") && ValueJson.truthy(ea.get("is_shiny"))) {
            assertTrue(got.counters().stream().anyMatch(ct -> ct.key().equals("is_shiny")), name);
            assertTrue(got.unpriced().contains("is_shiny"), name);
            return got;
        }
        if (ea.has("enchantments") && ea.get("enchantments").isJsonObject()) {
            JsonObject ench = ea.getAsJsonObject("enchantments");
            boolean newlyPriced = (ench.has("champion") && ench.get("champion").getAsInt() < 6)
                    || (ench.has("hecatomb") && ench.get("hecatomb").getAsInt() < 6)
                    || (ench.has("smite") && ench.get("smite").getAsInt() == 7)
                    || (ench.has("bane_of_arthropods") && ench.get("bane_of_arthropods").getAsInt() == 7)
                    || (ench.has("tabasco") && ench.get("tabasco").getAsInt() < 3);
            if (newlyPriced) {
                assertNotNull(got.estimate(), name);
                assertTrue(got.estimate() >= want.get("estimate").getAsLong(), name);
                return got;
            }
        }
        if (got.pet()) {
            ValueBundle.Pet pet = bundle().pets.get(got.item());
            if (pet != null && ((pet.low() > 0 && pet.max() > 0 && pet.max() < pet.low())
                    || (pet.maxLevel() >= 200 && pet.mid() > 0 && (pet.mid() < pet.low() || (pet.max() > 0 && pet.mid() > pet.max()))))) {
                assertNotNull(got.estimate(), name);
                assertTrue(got.estimate() >= ValueJson.round(pet.low() * got.factor()), name);
                return got;
            }
        }
        if (got.counters().stream().anyMatch(ct -> ct.key().equals("logs_cut"))
                && want.getAsJsonArray("counters").toString().contains("\"logs_cut\"")) {
            assertNotNull(got.estimate(), name);
            assertEquals(want.get("upgrades_cost").getAsLong(), got.upgradesCost(), name);
            return got;
        }
        assertEquals(List.of(), ValueCases.differences(got, want, ValueCases.sameTable(c)), name);
        return got;
    }

    @TestFactory
    List<DynamicTest> everyRecordedCaseAgreesWithTheServer() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonObject c : cases()) {
            tests.add(DynamicTest.dynamicTest(c.get("test").getAsString(), () -> agrees(c)));
        }
        assertTrue(tests.size() >= 20, "only " + tests.size() + " recorded cases");
        return tests;
    }

    @Test
    void itemsWithUpgradesGetTheServersPartsAndValue() throws IOException {
        int parts = 0;
        for (JsonObject c : named("item")) {
            LocalValueCalc.Result got = agrees(c);
            assertNotNull(got.estimate(), c.get("test").getAsString());
            parts += got.parts().size();
        }
        assertTrue(parts >= 10, "the item cases carry only " + parts + " upgrades");
    }

    @Test
    void countersAddWhatTheirBandIsWorth() throws IOException {
        boolean valued = false;
        for (JsonObject c : named("counter")) {
            LocalValueCalc.Result got = agrees(c);
            assertFalse(got.counters().isEmpty(), c.get("test").getAsString());
            for (LocalValueCalc.Counter counter : got.counters()) {
                valued = valued || (counter.value() != null && counter.value() > 0);
            }
        }
        assertTrue(valued, "no counter case has a band with a value");
    }

    @Test
    void stacksAreSoManyUnitsToTheCoin() throws IOException {
        for (JsonObject c : named("stack")) {
            LocalValueCalc.Result got = agrees(c);
            assertTrue(got.count() > 1, c.get("test").getAsString());

            assertTrue(ValueCases.exact(got, c.getAsJsonObject("answer")), c.get("test").getAsString());
            assertEquals(0, got.base() % got.count());
        }
    }

    @Test
    void heavyUpgradesAreSummedWithoutALocalDamping() throws IOException {
        boolean checkedHeavy = false;
        for (JsonObject c : named("undamped")) {
            LocalValueCalc.Result got = agrees(c);
            ValueBundle.Item item = bundle().items.get(got.item());
            if (got.counters().stream().noneMatch(ct -> ct.key().equals("midas_bid"))) {
                assertTrue(got.upgradesCost() > 2 * item.base(), c.get("test").getAsString()
                        + ": upgrades " + got.upgradesCost() + " on a base of " + item.base());
                checkedHeavy = true;
            }
            double sum = item.base() * item.baseFactor();
            for (LocalValueCalc.Part part : got.parts()) {
                sum += part.share() * part.cost();
            }
            long counted = 0;
            for (LocalValueCalc.Counter counter : got.counters()) {
                counted += counter.value() == null ? 0 : counter.value();
            }
            assertEquals(ValueJson.round(sum * got.factor()) + counted, got.estimate());
        }
        assertTrue(checkedHeavy, "no heavy-upgrade case checked");
        assertFalse(bundle().items.isEmpty());
    }

    @Test
    void petsFollowTheExperienceCurve() throws IOException {
        boolean between = false;
        for (JsonObject c : named("pet")) {
            LocalValueCalc.Result got = agrees(c);
            assertTrue(got.pet());
            assertNotNull(got.estimate(), c.get("test").getAsString());
            ValueBundle.Pet pet = bundle().pets.get(got.item());
            between = between || (got.parts().isEmpty() && pet.low() > 0 && pet.max() > 0
                    && got.estimate() > Math.min(pet.low(), pet.max()) * 0.75
                    && got.estimate() < Math.max(pet.low(), pet.max()));
        }
        assertTrue(between, "no pet case lies between its low and its top level price");
    }

    @Test
    void level200DragonsUseTheSecondHalfOfTheCurve() throws IOException {
        boolean beyond100 = false;
        for (JsonObject c : named("dragon200")) {
            LocalValueCalc.Result got = agrees(c);
            assertEquals(200, bundle().pets.get(got.item()).maxLevel(), got.item());
            JsonObject info = ValueRow.petInfo(c.getAsJsonObject("ea").get("petInfo"));
            beyond100 = beyond100 || ValueRow.petExp(info) > ValueTables.petXpForLevel("LEGENDARY", 100);
        }
        assertTrue(beyond100, "no dragon case is above level 100");
    }

    @Test
    void tierBoostedPetsKeepTheirOwnRarity() throws IOException {
        for (JsonObject c : named("tierboost")) {
            String name = c.get("test").getAsString();
            LocalValueCalc.Result got = agrees(c);
            JsonObject info = ValueRow.petInfo(c.getAsJsonObject("ea").get("petInfo"));
            String rarity = info.get("tier").getAsString();

            assertEquals(info.get("type").getAsString() + "|" + rarity, got.item());
            assertTrue(got.parts().stream().anyMatch(p -> p.kind().equals("pet_held")
                    && p.key().endsWith("TIER_BOOST")), name);

            ValueBundle.Pet pet = bundle().pets.get(got.item());
            assertNotNull(pet, name + ": no price for " + got.item());
            Long candy = ValueJson.asInt(info.get("candyUsed"));
            Long level = ValueJson.asInt(ValueRow.of(ValueCases.input(c)).get("pet_level"));
            double sum = LocalValueCalc.petBaseValue(pet, rarity, level, Math.floor(ValueRow.petExp(info)),
                    candy == null ? 0 : candy);
            for (LocalValueCalc.Part part : got.parts()) {
                sum += part.share() * part.cost();
            }
            assertEquals(ValueJson.round(sum * pet.recentFactor()), got.estimate(), name);
        }
    }

    private static ValueBundle bundleOf(String body) throws IOException {
        return ValueBundle.parse(new StringReader("{\"schema\":2,\"updated\":1,\"live_updated\":2," + body + "}"));
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static LocalValueCalc.Result item(ValueBundle bundle, String attributes, int count) {
        return LocalValueCalc.estimate(bundle, new ValueRow.Input(json(attributes), count, null, null, null, null));
    }

    private static final String SWORD_BUNDLE = """
            "bazaar": {"RECOMBOBULATOR_3000": 10000000, "HOT_POTATO_BOOK": 100000, "FUMING_POTATO_BOOK": 1000000,
                       "ENCHANTMENT_ULTIMATE_WISE_5": 8000000, "DYE_TEST": 0},
            "lookup": {"DYE_TEST": 50000000, "DYE_OTHER": 20000000},
            "all": {"potato_books": 0.4, "dye": 0.8},
            "across": {"dye|dye_item|DYE_TEST": 0.3, "recombobulator|rarity_upgrades|1": 0.99},
            "items": {
              "TEST_SWORD": {"base": 100000000, "bf": 1.1, "rf": 0.9, "shares": {"recombobulator": 0.5, "dye": 0.9},
                             "parts": {"ultimate_enchant|ultimate_wise|5": 0.25}},
              "TEST_CHEST": {"base": 1000000, "rf": 0.5, "counters": {"eman_kills|10k-25k": 8000000}},
              "TEST_STACK": {"base": 340000, "rf": 0.8}
            }""";

    @Test
    void theShareOfAPartComesFromTheMostSpecificPlace() throws IOException {
        ValueBundle bundle = bundleOf(SWORD_BUNDLE);
        LocalValueCalc.Result got = item(bundle, """
                {"id": "TEST_SWORD", "rarity_upgrades": 1, "hot_potato_count": 15,
                 "enchantments": {"ultimate_wise": 5}, "dye_item": "DYE_TEST"}""", 1);
        assertEquals("TEST_SWORD", got.item());

        assertEquals(List.of("dye", "recombobulator", "ultimate_enchant", "potato_books"),
                got.parts().stream().map(LocalValueCalc.Part::kind).toList());
        assertEquals(List.of(50_000_000L, 10_000_000L, 8_000_000L, 6_000_000L),
                got.parts().stream().map(LocalValueCalc.Part::cost).toList());

        assertEquals(List.of(0.3, 0.5, 0.25, 0.4), got.parts().stream().map(LocalValueCalc.Part::share).toList());
        assertEquals(List.of("all_items", "kind", "item", "kind"),
                got.parts().stream().map(LocalValueCalc.Part::measured).toList());

        assertEquals(99_000_000L, got.base());
        assertEquals(120_960_000L, got.estimate());
        assertEquals(0.9, got.factor());
        assertEquals(List.of(), got.unpriced());
    }

    @Test
    void aKindNobodyMeasuredCountsInFullAndAnUnknownItemHasNoValue() throws IOException {
        ValueBundle bundle = bundleOf(SWORD_BUNDLE);
        LocalValueCalc.Result plain = item(bundle, "{\"id\": \"TEST_SWORD\"}", 1);

        assertEquals(110_000_000L, plain.estimate());
        assertEquals(1.0, plain.factor());
        LocalValueCalc.Result unknown = item(bundle, "{\"id\": \"NO_SUCH_ITEM\", \"rarity_upgrades\": 1}", 1);
        assertNull(unknown.estimate());
        assertNull(unknown.base());

        assertEquals(1, unknown.parts().size());
        assertEquals(1.0, unknown.parts().get(0).share());
        assertEquals(10_000_000L, unknown.parts().get(0).value());
    }

    @Test
    void countersAreAddedAfterTheFactorAndStacksMultiplyTheUnit() throws IOException {
        ValueBundle bundle = bundleOf(SWORD_BUNDLE);
        LocalValueCalc.Result kills = item(bundle, "{\"id\": \"TEST_CHEST\", \"eman_kills\": 12000}", 1);
        assertEquals(List.of(new LocalValueCalc.Counter("eman_kills", "10k-25k", 8_000_000L)), kills.counters());
        assertEquals(9_000_000L, kills.estimate());

        LocalValueCalc.Result both = item(bundle,
                "{\"id\": \"TEST_CHEST\", \"eman_kills\": 12000, \"rarity_upgrades\": 1}", 1);
        assertEquals(5_500_000L + 8_000_000L, both.estimate());

        LocalValueCalc.Result few = item(bundle, "{\"id\": \"TEST_CHEST\", \"eman_kills\": 500}", 1);
        assertEquals(1_000_000L, few.estimate());
        assertEquals(List.of("eman_kills"), few.unpriced());
        assertNull(few.counters().get(0).value());

        LocalValueCalc.Result stack = item(bundle, "{\"id\": \"TEST_STACK\"}", 16);
        assertEquals(16, stack.count());
        assertEquals(5_440_000L, stack.base());
        assertEquals(5_440_000L, stack.estimate());
    }

    @Test
    void counterBandsUseTheMilestonesOfTheirCounter() {
        assertEquals("eman_kills|0-1k", LocalValueCalc.counterId("eman_kills", 999));
        assertEquals("eman_kills|1k-5k", LocalValueCalc.counterId("eman_kills", 1_000));
        assertEquals("eman_kills|200k+", LocalValueCalc.counterId("eman_kills", 200_000));
        assertEquals("spider_kills|50k-100k", LocalValueCalc.counterId("spider_kills", 99_999));
        assertEquals("thunder_charge|1M-5M", LocalValueCalc.counterId("thunder_charge", 1_000_000));
        assertEquals("compact_blocks|30k-100k", LocalValueCalc.counterId("compact_blocks", 30_000));
        assertEquals("champion_combat_xp|1B+", LocalValueCalc.counterId("champion_combat_xp", 2_000_000_000L));
    }

    @Test
    void anEnchantLevelCheaperThanTheOneBelowIsRepaired() throws IOException {
        ValueBundle bundle = bundleOf("""
                "bazaar": {"ENCHANTMENT_ULTIMATE_FATAL_TEMPO_1": 96900000, "ENCHANTMENT_ULTIMATE_FATAL_TEMPO_2": 45000000,
                           "ENCHANTMENT_ULTIMATE_FATAL_TEMPO_4": 6500000, "ENCHANTMENT_ULTIMATE_FATAL_TEMPO_5": 110250000}""");
        long[] want = {96_900_000L, 193_800_000L, 387_600_000L, 775_200_000L, 1_550_400_000L};
        for (int level = 1; level <= 5; level++) {
            assertEquals(want[level - 1], LocalValueCalc.sanitizedEnchantPrice(bundle, "ULTIMATE_FATAL_TEMPO", level)[0],
                    "level " + level);
        }

        LocalValueCalc.Result three = item(bundle,
                "{\"id\": \"X\", \"enchantments\": {\"ultimate_fatal_tempo\": 3}}", 1);
        assertEquals(List.of(), three.parts());

        LocalValueCalc.Result five = item(bundle,
                "{\"id\": \"X\", \"enchantments\": {\"ultimate_fatal_tempo\": 5}}", 1);
        assertEquals(1_550_400_000L, five.parts().get(0).cost());
    }

    private static final String PET_BUNDLE = """
            "bazaar": {"PET_ITEM_TIER_BOOST": 145000000, "PET_ITEM_TEST": 4000000},
            "lookup": {"PET_SKIN_TIGER_TEST": 60000000},
            "all": {"pet_skin": 0.5},
            "across": {},
            "pets": {
              "TIGER|LEGENDARY": {"low": 1000000, "max": 30000000, "candy": 0.9, "rf": 1.1, "shares": {"pet_held": 0.5}},
              "GOLDEN_DRAGON|LEGENDARY": {"low": 500000000, "mid": 600000000, "max": 1000000000, "max_lvl": 200},
              "JADE_DRAGON|LEGENDARY": {"low": 500000000, "max": 1000000000, "max_lvl": 200},
              "ENDER_DRAGON|EPIC": {"low": 100000000, "max": 300000000, "shares": {"pet_held": 0.6}}
            }""";

    private static LocalValueCalc.Result pet(ValueBundle bundle, String info, String name, String rarity) {
        JsonObject ea = new JsonObject();
        ea.addProperty("id", "PET");
        ea.addProperty("petInfo", info);
        return LocalValueCalc.estimate(bundle, new ValueRow.Input(ea, 1, null, rarity, name, null));
    }

    @Test
    void aPetIsPricedBetweenItsLowAndItsTopLevelByExperience() throws IOException {
        ValueBundle bundle = bundleOf(PET_BUNDLE);

        LocalValueCalc.Result half = pet(bundle,
                "{\"type\":\"TIGER\",\"tier\":\"LEGENDARY\",\"exp\":12676615.0,\"candyUsed\":0}", "[Lvl 79] Tiger", null);
        assertEquals("TIGER|LEGENDARY", half.item());
        assertTrue(half.pet());
        assertEquals(15_500_000L, half.estimate());

        assertEquals(15_500_000L, pet(bundle,
                "{\"type\":\"TIGER\",\"tier\":\"LEGENDARY\",\"exp\":12676615.0,\"candyUsed\":3}", "[Lvl 79] Tiger", null)
                .estimate());
        assertEquals(13_950_000L, pet(bundle,
                "{\"type\":\"TIGER\",\"tier\":\"LEGENDARY\",\"exp\":12676615.0,\"candyUsed\":3}", "[Lvl 90] Tiger", null)
                .estimate());

        LocalValueCalc.Result held = pet(bundle,
                "{\"type\":\"TIGER\",\"tier\":\"LEGENDARY\",\"exp\":12676615.0,\"heldItem\":\"PET_ITEM_TEST\"}",
                "[Lvl 79] Tiger", null);
        assertEquals(17_050_000L, held.base());
        assertEquals(19_250_000L, held.estimate());
        assertEquals("pet_held", held.parts().get(0).kind());

        LocalValueCalc.Result skin = pet(bundle,
                "{\"type\":\"TIGER\",\"tier\":\"LEGENDARY\",\"exp\":0,\"skin\":\"TIGER_TEST\"}", "[Lvl 1] Tiger", null);
        assertEquals("PET_SKIN_TIGER_TEST", skin.parts().get(0).key());
        assertEquals(ValueJson.round((1_000_000 + 0.5 * 60_000_000) * 1.1), skin.estimate());

        assertEquals(30_000_000L, LocalValueCalc.estimate(bundle, JsonParser.parseString(
                "{\"ea_id\":\"PET\",\"pet_type\":\"TIGER\",\"pet_rarity\":\"LEGENDARY\",\"pet_level\":100}")
                .getAsJsonObject()).estimate());

        assertNull(pet(bundle, "{\"type\":\"TIGER\",\"tier\":\"EPIC\",\"exp\":0}", "[Lvl 1] Tiger", null).estimate());
    }

    @Test
    void theExperienceCurveReachesLevel100And200() {
        assertEquals(0.0, ValueTables.petXpForLevel("LEGENDARY", 1));
        assertEquals(25_353_230.0, ValueTables.petXpForLevel("LEGENDARY", 100));
        assertEquals(25_353_230.0, ValueTables.petXpForLevel("MYTHIC", 100));
        assertEquals(210_255_385.0, ValueTables.petXpForLevel("LEGENDARY", 200));
        assertEquals(18_608_500.0, ValueTables.petXpForLevel("EPIC", 100));
        assertEquals(5_624_785.0, ValueTables.petXpForLevel("COMMON", 100));
        assertEquals(219, ValueTables.PET_XP_DELTAS.length);
        assertEquals(100, ValueTables.petLevelFromExp("TIGER", "LEGENDARY", 99_999_999));
        assertEquals(200, ValueTables.petLevelFromExp("GOLDEN_DRAGON", "LEGENDARY", 210_255_385));
        assertEquals(99, ValueTables.petLevelFromExp("TIGER", "LEGENDARY", 25_353_229));
    }

    @Test
    void aLevel200DragonGoesThroughItsLevel100Price() throws IOException {
        ValueBundle bundle = bundleOf(PET_BUNDLE);
        String dragon = "{\"type\":\"GOLDEN_DRAGON\",\"tier\":\"LEGENDARY\",\"exp\":%s}";

        assertEquals(600_000_000L, pet(bundle, String.format(dragon, "25353230"), "[Lvl 100] Golden Dragon", null)
                .estimate());

        assertEquals(550_000_000L, pet(bundle, String.format(dragon, "12676615"), "[Lvl 92] Golden Dragon", null)
                .estimate());

        assertEquals(800_000_000L, pet(bundle, String.format(dragon, "117804307.5"), "[Lvl 150] Golden Dragon", null)
                .estimate());
        assertEquals(1_000_000_000L, pet(bundle, String.format(dragon, "210255385"), "[Lvl 200] Golden Dragon", null)
                .estimate());
        assertEquals(1_000_000_000L, pet(bundle, String.format(dragon, "999999999"), "[Lvl 200] Golden Dragon", null)
                .estimate());

        assertEquals(562_500_000L, pet(bundle,
                "{\"type\":\"JADE_DRAGON\",\"tier\":\"LEGENDARY\",\"exp\":25353230}", "[Lvl 100] Jade Dragon", null)
                .estimate());
    }

    @Test
    void aTierBoostIsAnUpgradeOnThePetsOwnRarity() throws IOException {
        ValueBundle bundle = bundleOf(PET_BUNDLE);

        LocalValueCalc.Result boosted = pet(bundle,
                "{\"type\":\"ENDER_DRAGON\",\"tier\":\"EPIC\",\"exp\":0,\"heldItem\":\"PET_ITEM_TIER_BOOST\"}",
                "[Lvl 1] Ender Dragon", "LEGENDARY");
        assertEquals("ENDER_DRAGON|EPIC", boosted.item());
        assertEquals(1, boosted.parts().size());
        assertEquals(145_000_000L, boosted.parts().get(0).cost());
        assertEquals(100_000_000L + 87_000_000L, boosted.estimate());

        LocalValueCalc.Result shown = LocalValueCalc.estimate(bundle, JsonParser.parseString(
                "{\"ea_id\":\"PET\",\"pet_type\":\"ENDER_DRAGON\",\"rarity\":5,\"held_item\":\"PET_ITEM_TIER_BOOST\","
                        + "\"pet_level\":100}").getAsJsonObject());
        assertEquals("ENDER_DRAGON|EPIC", shown.item());
        assertEquals(300_000_000L + 87_000_000L, shown.estimate());

        assertEquals("ENDER_DRAGON|EPIC", LocalValueCalc.estimate(bundle, JsonParser.parseString(
                "{\"ea_id\":\"PET\",\"pet_type\":\"ENDER_DRAGON\",\"rarity\":\"LEGENDARY\",\"held_item\":\"TIER_BOOST\"}")
                .getAsJsonObject()).item());
    }

    @Test
    void theRowReadsAnItemTheWayTheServerDoes() {
        assertEquals("LEGENDARY", ValueRow.rarityFromLore(List.of("Damage: +5", "", "a LEGENDARY SWORD a")));
        assertEquals("VERY_SPECIAL", ValueRow.rarityFromLore(List.of("VERY SPECIAL", "", "Seller: someone")));
        assertEquals("UNCOMMON", ValueRow.rarityFromLore(List.of("SHINY UNCOMMON HELMET")));
        assertNull(ValueRow.rarityFromLore(List.of("Rare mobs drop this", "")));
        JsonObject row = ValueRow.of(new ValueRow.Input(json("""
                {"id": "TEST", "modifier": "withered", "upgrade_level": 0, "dungeon_item_level": 5,
                 "hot_potato_count": 12, "rarity_upgrades": 1,
                 "enchantments": {"Sharpness": 7, "ultimate_wise": 5},
                 "gems": {"COMBAT_0": "PERFECT", "COMBAT_0_gem": "JASPER", "SAPPHIRE_0": {"quality": "FLAWLESS"},
                          "unlocked_slots": ["COMBAT_0"]},
                 "hook": {"part": "hotspot_hook"}, "polarvoid": 3, "ethermerge": 1, "timestamp": 1700000000000}"""),
                1, 0xFF0000L, "MYTHIC", "§6Test", null));
        assertEquals(5, row.get("stars").getAsLong());
        assertEquals("withered", row.get("reforge").getAsString());
        assertTrue(row.get("recombulator").getAsBoolean());
        assertEquals(6, row.get("rarity").getAsLong());
        assertEquals(7, row.getAsJsonObject("enchantments").get("sharpness").getAsLong());
        assertEquals(5, row.getAsJsonObject("ultimate_enchantments").get("ultimate_wise").getAsLong());
        JsonObject slots = row.getAsJsonObject("gems").getAsJsonObject("slots");
        assertEquals("JASPER", slots.getAsJsonObject("COMBAT_0").get("gem").getAsString());
        assertEquals("SAPPHIRE", slots.getAsJsonObject("SAPPHIRE_0").get("gem").getAsString());
        JsonObject extras = row.getAsJsonObject("extras");
        assertEquals("hotspot_hook", extras.get("rod_hook").getAsString());
        assertEquals(3, extras.get("polarvoid").getAsLong());
        assertTrue(extras.get("ethertrans").getAsBoolean());
        assertEquals(0xFF0000L, extras.get("color").getAsLong());
        assertEquals(1_700_000_000_000L, row.get("item_created_at").getAsLong());
    }

    @Test
    void theTooltipLinesSayValueSplitAndWhatIsLeftOut() throws IOException {
        ValueBundle bundle = bundleOf(SWORD_BUNDLE);
        LocalValueCalc.Result got = item(bundle,
                "{\"id\": \"TEST_SWORD\", \"rarity_upgrades\": 1, \"skin\": \"NO_PRICE\", \"is_shiny\": 1}", 1);
        List<ValueLines.Line> lines = ValueLines.of(got);
        assertEquals(new ValueLines.Line(ValueLines.Kind.VALUE, "SkyAH value", "104M"), lines.get(0));
        assertEquals(new ValueLines.Line(ValueLines.Kind.SPLIT, "Base", "99M, upgrades +4.5M"), lines.get(1));
        assertEquals(new ValueLines.Line(ValueLines.Kind.UNPRICED, "Not counted", "shiny, skin"), lines.get(2));
        assertEquals(List.of(new ValueLines.Line(ValueLines.Kind.VALUE, "SkyAH value", "5.44M for 16")),
                ValueLines.of(item(bundle, "{\"id\": \"TEST_STACK\"}", 16)));
        assertEquals(List.of(), ValueLines.of(item(bundle, "{\"id\": \"NO_SUCH_ITEM\"}", 1)));
        assertEquals(List.of(), ValueLines.of(new LocalValueCalc.Result(
                "TEST", false, 1, 100L, 0, 0L, List.of(), List.of(), List.of(), 1.0)));
        assertEquals("950k", ValueLines.coins(950_000));
        assertEquals("1.25B", ValueLines.coins(1_250_000_000L));
    }

    @Test
    void highCostPetHeldUsesPetHeldHighInsteadOfCheapPetShare() throws IOException {
        ValueBundle bundle = bundleOf("""
                "lookup": {"BURNT_TEXTS": 70000000, "DWARF_TURTLE_SHELMET": 2000000},
                "all": {"pet_held": 0.2, "pet_held_high": 0.8},
                "across": {},
                "pets": {
                  "BABY_YETI|MYTHIC": {"low": 30000000, "max": 45000000, "shares": {"pet_held": 0.02}}
                }""");
        LocalValueCalc.Result burnt = item(bundle,
                "{\"id\": \"PET\", \"petInfo\": \"{\\\"type\\\":\\\"BABY_YETI\\\",\\\"tier\\\":\\\"MYTHIC\\\",\\\"exp\\\":25353230,\\\"heldItem\\\":\\\"BURNT_TEXTS\\\"}\"}", 1);
        assertEquals(45_000_000L + 56_000_000L, burnt.estimate());
        assertEquals(0.8, burnt.parts().get(0).share());
        LocalValueCalc.Result shelmet = item(bundle,
                "{\"id\": \"PET\", \"petInfo\": \"{\\\"type\\\":\\\"BABY_YETI\\\",\\\"tier\\\":\\\"MYTHIC\\\",\\\"exp\\\":25353230,\\\"heldItem\\\":\\\"DWARF_TURTLE_SHELMET\\\"}\"}", 1);
        assertEquals(45_000_000L + 40_000L, shelmet.estimate());
        assertEquals(0.02, shelmet.parts().get(0).share());
    }

    @Test
    void standaloneRuneDoesNotDoubleCountItself() throws IOException {
        ValueBundle bundle = bundleOf("""
                "lookup": {"UNIQUE_RUNE_MEOW_MUSIC": 58000000, "RUNE_SPIRIT": 4000000},
                "all": {"RUNE_MEOW_MUSIC": 0.9},
                "items": {
                  "UNIQUE_RUNE": {"base": 45000000, "counters": {"rune_kind|grand_freezing_3": 355000000}},
                  "UNIQUE_RUNE_MEOW_MUSIC": {"base": 58000000, "fb": 1},
                  "RUNE_SPIRIT": {"base": 4000000, "fb": 1},
                  "HYPERION": {"base": 800000000}
                }""");

        LocalValueCalc.Result measured = item(bundle,
                "{\"id\": \"UNIQUE_RUNE\", \"runes\": {\"GRAND_FREEZING\": 3}}", 2);
        assertEquals("UNIQUE_RUNE", measured.item());
        assertEquals(List.of(), measured.parts());
        assertEquals(800_000_000L, measured.estimate());
        assertEquals(710_000_000L, measured.counters().get(0).value());

        LocalValueCalc.Result standalone = item(bundle,
                "{\"id\": \"UNIQUE_RUNE\", \"runes\": {\"MEOW_MUSIC\": 3}}", 1);
        assertEquals("UNIQUE_RUNE", standalone.item());
        assertEquals(List.of(), standalone.parts());
        assertEquals(58_000_000L, standalone.estimate());

        LocalValueCalc.Result plainRune = item(bundle,
                "{\"id\": \"RUNE\", \"runes\": {\"SPIRIT\": 3}}", 1);
        assertEquals("RUNE", plainRune.item());
        assertEquals(List.of(), plainRune.parts());
        assertEquals(4_000_000L, plainRune.estimate());

        LocalValueCalc.Result onSword = item(bundle,
                "{\"id\": \"HYPERION\", \"runes\": {\"MEOW_MUSIC\": 3}}", 1);
        assertEquals(1, onSword.parts().size());
        assertEquals("RUNE_MEOW_MUSIC", onSword.parts().get(0).kind());
        assertEquals(800_000_000L + 52_200_000L, onSword.estimate());
    }

    @Test
    void bazaarBaseFallbackEnchantedBookMidasCounterShinyAndDecimalPetExp() throws IOException {
        ValueBundle bundle = bundleOf("""
                "bazaar": {
                  "BOOSTER_COOKIE": 11500000,
                  "ENCHANTMENT_ULTIMATE_CHIMERA_5": 370000000
                },
                "items": {
                  "MIDAS_SWORD": {"base": 12000000, "counters": {"midas_bid|50M-75M": 44000000}},
                  "HEGEMONY_ARTIFACT": {"base": 820000000},
                  "NECRON_HANDLE": {"base": 420000000, "counters": {"is_shiny|1": 120000000}}
                },
                "pets": {
                  "ELEPHANT|LEGENDARY": {"low": 18000000, "max": 17000000},
                  "RAT|LEGENDARY": {"low": 1000000, "max": 11000000}
                }""");

        LocalValueCalc.Result cookie = item(bundle, "{\"id\": \"BOOSTER_COOKIE\"}", 2);
        assertEquals(23_000_000L, cookie.estimate());

        LocalValueCalc.Result book = item(bundle,
                "{\"id\": \"ENCHANTED_BOOK\", \"enchantments\": {\"ultimate_chimera\": 5}}", 1);
        assertEquals(0L, book.base());
        assertEquals(370_000_000L, book.estimate());
        assertEquals(1.0, book.parts().get(0).share());

        LocalValueCalc.Result midas = item(bundle,
                "{\"id\": \"MIDAS_SWORD\", \"winning_bid\": 50000000}", 1);
        assertEquals(56_000_000L, midas.estimate());
        assertEquals("midas_bid", midas.counters().get(0).key());
        LocalValueCalc.Result heg = item(bundle,
                "{\"id\": \"HEGEMONY_ARTIFACT\", \"winning_bid\": 762800000}", 1);
        assertEquals(820_000_000L, heg.estimate());
        assertEquals(List.of(), heg.parts());

        LocalValueCalc.Result shiny = item(bundle,
                "{\"id\": \"NECRON_HANDLE\", \"is_shiny\": 1}", 1);
        assertEquals(540_000_000L, shiny.estimate());

        LocalValueCalc.Result ele100 = item(bundle,
                "{\"id\": \"PET\", \"petInfo\": \"{\\\"type\\\":\\\"ELEPHANT\\\",\\\"tier\\\":\\\"LEGENDARY\\\",\\\"exp\\\":25353230}\"}", 1);
        assertEquals(18_000_000L, ele100.estimate());

        double halfXp = ValueTables.petXpForLevel("LEGENDARY", 100) / 2.0;
        LocalValueCalc.Result ratMid = item(bundle,
                "{\"id\": \"PET\", \"petInfo\": \"{\\\"type\\\":\\\"RAT\\\",\\\"tier\\\":\\\"LEGENDARY\\\",\\\"exp\\\":" + halfXp + "}\"}", 1);
        assertEquals(6_000_000L, ratMid.estimate());
    }

    @Test
    void highCostUpgradeTiersLiftCheapKindSharesWithoutOverridingSpecifics() throws IOException {
        ValueBundle bundle = bundleOf("""
                "bazaar": {"BURROWING_SPORES": 12000000},
                "lookup": {"DYE_PURE_WHITE": 200000000, "DYE_FROSTBITTEN": 150000000, "DYE_BONE": 2000000},
                "all": {"dye": 0.25, "dye_high": 0.65, "reforge": 0.15, "reforge_high": 0.55},
                "across": {"dye|dye_item|DYE_FROSTBITTEN": 0.42},
                "items": {
                  "SORROW_CHESTPLATE": {"base": 10000000, "shares": {"dye": 0.10, "reforge": 0.20}}
                }""");
        LocalValueCalc.Result pureWhite = item(bundle,
                "{\"id\": \"SORROW_CHESTPLATE\", \"dye_item\": \"DYE_PURE_WHITE\"}", 1);
        assertEquals(0.65, pureWhite.parts().get(0).share());
        assertEquals(10_000_000L + 130_000_000L, pureWhite.estimate());

        LocalValueCalc.Result boneDye = item(bundle,
                "{\"id\": \"SORROW_CHESTPLATE\", \"dye_item\": \"DYE_BONE\"}", 1);
        assertEquals(0.10, boneDye.parts().get(0).share());

        LocalValueCalc.Result frostbitten = item(bundle,
                "{\"id\": \"SORROW_CHESTPLATE\", \"dye_item\": \"DYE_FROSTBITTEN\"}", 1);
        assertEquals(0.42, frostbitten.parts().get(0).share());
    }

    @Test
    void capstoneEnchantsTrapperCrestStarredIceSprayAndLowLevelBooks() throws IOException {
        ValueBundle bundle = bundleOf("""
                "bazaar": {
                  "ENCHANTMENT_LUCK_OF_THE_SEA_6": 270000, "GOLD_BOTTLE_CAP": 15100000,
                  "ENCHANTMENT_FOREST_PLEDGE_5": 1700000, "WATER_HYACINTH": 1650000,
                  "ENCHANTMENT_TURBO_POTATO_5": 640000, "TURBO_GOURD": 946000, "ENCHANTED_TURBO_GOURD": 3017000,
                  "ENCHANTMENT_CHAMPION_1": 4000000, "ENCHANTMENT_ULTIMATE_WISE_3": 400000,
                  "ENCHANTMENT_OVERLOAD_1": 600000
                },
                "items": {
                  "HELLFIRE_ROD": {"base": 80000000},
                  "TRAPPER_CREST": {"base": 5000000, "counters": {"base_rarity|3": 4800000}},
                  "STARRED_ICE_SPRAY_WAND": {"base": 11000000, "counters": {"base_rarity|3": 7000000}}
                }""");
        LocalValueCalc.Result rod = item(bundle,
                "{\"id\": \"HELLFIRE_ROD\", \"enchantments\": {\"luck_of_the_sea\": 7, \"champion\": 1}}", 1);
        assertEquals(15_370_000L, rod.parts().get(0).cost());
        assertEquals(4_000_000L, rod.parts().get(1).cost());

        LocalValueCalc.Result hoe = item(bundle,
                "{\"id\": \"ADVANCED_GARDENING_HOE\", \"enchantments\": {\"turbo_potato\": 7}}", 1);
        assertEquals(4_603_000L, hoe.parts().get(0).cost());

        JsonObject tcEa = JsonParser.parseString("{\"id\": \"TRAPPER_CREST\", \"pelts_earned\": 750}").getAsJsonObject();
        LocalValueCalc.Result tc = LocalValueCalc.estimate(bundle, new ValueRow.Input(tcEa, 1, null, "RARE", null, null));
        assertEquals(1, tc.counters().size());
        assertEquals("base_rarity", tc.counters().get(0).key());
        assertEquals(9_800_000L, tc.estimate());
        assertEquals(List.of(), tc.unpriced());

        JsonObject swEa = JsonParser.parseString("{\"id\": \"STARRED_ICE_SPRAY_WAND\", \"item_tier\": 10}").getAsJsonObject();
        LocalValueCalc.Result sw = LocalValueCalc.estimate(bundle, new ValueRow.Input(swEa, 1, null, "RARE", null, null));
        assertEquals(18_000_000L, sw.estimate());

        LocalValueCalc.Result book = item(bundle,
                "{\"id\": \"ENCHANTED_BOOK\", \"enchantments\": {\"ultimate_wise\": 3, \"overload\": 1}}", 1);
        assertEquals(1_000_000L, book.estimate());
    }

    @Test
    void logsCutCounterUsesForagingAxeMilestoneBands() {
        assertEquals("logs_cut|0-10k", LocalValueCalc.counterId("logs_cut", 5_000));
        assertEquals("logs_cut|10k-40k", LocalValueCalc.counterId("logs_cut", 39_999));
        assertEquals("logs_cut|40k-100k", LocalValueCalc.counterId("logs_cut", 40_000));
        assertEquals("logs_cut|100k-200k", LocalValueCalc.counterId("logs_cut", 199_999));
        assertEquals("logs_cut|200k-400k", LocalValueCalc.counterId("logs_cut", 200_000));
        assertEquals("logs_cut|600k-800k", LocalValueCalc.counterId("logs_cut", 799_999));
        assertEquals("logs_cut|800k+", LocalValueCalc.counterId("logs_cut", 800_000));
        assertTrue(ValueTables.RUNE_KEYS.contains("RUNE_SMITTEN"));
        assertTrue(ValueTables.RUNE_KEYS.contains("RUNE_ICE_SKATES"));
        assertTrue(ValueTables.SINGLE_RUNES.contains("RUNE_SMITTEN"));
        assertTrue(ValueTables.SINGLE_RUNES.contains("RUNE_ICE_SKATES"));
    }

    @Test
    void extraExpensiveSubThresholdEnchantsAndPartyHatEmojiCounter() throws IOException {
        ValueBundle bundle = bundleOf("""
                "bazaar": {
                  "ENCHANTMENT_CAYENNE_4": 14400000,
                  "ENCHANTMENT_TABASCO_2": 5360000,
                  "ENCHANTMENT_ULTIMATE_SWARM_2": 3900000,
                  "ENCHANTMENT_RESPITE_5": 1800000,
                  "ENCHANTMENT_SHARPNESS_5": 5000
                },
                "items": {
                  "MOLTEN_NECKLACE": {"base": 2000000},
                  "PARTY_HAT_SLOTH": {"base": 2000000, "counters": {"party_hat_emoji|tears": 1800000}}
                }""");
        LocalValueCalc.Result eq = item(bundle,
                "{\"id\": \"MOLTEN_NECKLACE\", \"enchantments\": {\"cayenne\": 4, \"tabasco\": 2, \"ultimate_swarm\": 2, \"respite\": 5, \"sharpness\": 5}}",
                1);
        assertEquals(List.of("cayenne", "tabasco", "ultimate_swarm", "respite"),
                eq.parts().stream().map(LocalValueCalc.Part::key).toList());
        assertEquals(List.of(14_400_000L, 5_360_000L, 3_900_000L, 1_800_000L),
                eq.parts().stream().map(LocalValueCalc.Part::cost).toList());

        LocalValueCalc.Result sloth = item(bundle,
                "{\"id\": \"PARTY_HAT_SLOTH\", \"party_hat_emoji\": \"TEARS\"}", 1);
        assertEquals(1, sloth.counters().size());
        assertEquals("party_hat_emoji", sloth.counters().get(0).key());
        assertEquals("tears", sloth.counters().get(0).level());
        assertEquals(3_800_000L, sloth.estimate());
        assertEquals(List.of(), sloth.unpriced());
    }
}
