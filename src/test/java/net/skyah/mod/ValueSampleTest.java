package net.skyah.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ValueSampleTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "SKYAH_VALUE_SAMPLE", matches = ".+")
    void theSampleAgreesWithTheServer() throws Exception {
        Path dir = Path.of(System.getenv("SKYAH_VALUE_SAMPLE"));
        ValueBundle bundle;
        try (Reader reader = Files.newBufferedReader(dir.resolve("bundle.json"), StandardCharsets.UTF_8)) {
            bundle = ValueBundle.parse(reader);
        }
        List<String> report = new ArrayList<>();
        Map<String, Integer> kinds = new TreeMap<>();
        Map<String, Integer> known = new TreeMap<>();
        int cases = 0;
        int wrong = 0;
        int priced = 0;
        List<ValueRow.Input> inputs = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(dir.resolve("cases.json"), StandardCharsets.UTF_8)) {
            for (JsonElement e : JsonParser.parseReader(reader).getAsJsonArray()) {
                JsonObject c = e.getAsJsonObject();
                JsonObject want = c.getAsJsonObject("answer");
                cases++;
                List<String> diff;
                try {
                    ValueRow.Input input = ValueCases.input(c);
                    inputs.add(input);
                    LocalValueCalc.Result got = LocalValueCalc.estimate(bundle, input);
                    if (got.estimate() != null) {
                        priced++;
                    }
                    diff = ValueCases.differences(got, want);
                    String reason = diff.isEmpty() ? null : known(c, got, want);
                    if (reason != null) {
                        known.merge(reason, 1, Integer::sum);
                        diff = List.of();
                    }
                } catch (RuntimeException ex) {
                    diff = List.of("threw " + ex);
                }
                if (!diff.isEmpty()) {
                    wrong++;
                    report.add(c.get("id").getAsString() + " " + want.get("item").getAsString());
                    for (String line : diff) {
                        report.add("    " + line);
                        kinds.merge(line.replaceAll("[0-9]+", "#").split(" != ")[0], 1, Integer::sum);
                    }
                }
            }
        }

        long nanos = 0;
        for (int pass = 0; pass < 40; pass++) {
            long start = System.nanoTime();
            for (ValueRow.Input input : inputs) {
                LocalValueCalc.estimate(bundle, input);
            }
            nanos = System.nanoTime() - start;
        }
        report.add(0, cases + " cases, " + priced + " with an estimate, " + wrong + " differ, "
                + (inputs.isEmpty() ? 0 : nanos / inputs.size() / 1000) + " us per item");
        report.add(1, "by kind: " + kinds);
        report.add(2, "differences of the server's own, not counted: " + known);
        Files.write(dir.resolve("report.txt"), report, StandardCharsets.UTF_8);
        assertEquals(0, wrong, wrong + " of " + cases + " cases differ, see report.txt");
    }

    private static String known(JsonObject c, LocalValueCalc.Result got, JsonObject want) {
        String item = want.get("item").getAsString();

        if (got.pet() && ValueCases.tierBoosted(c) && item.equals(ValueCases.loweredKey(c))
                && !item.equals(got.item())) {
            return "tier-boosted pet keyed one rarity too low";
        }

        if (item.equals("CROWN_OF_AVARICE") && want.get("unpriced").toString().contains("\"collected_coins\"")
                && !got.unpriced().contains("collected_coins")) {
            List<String> gotParts = new ArrayList<>();
            for (LocalValueCalc.Part part : got.parts()) {
                if (!part.kind().equals("crown_coins")) {
                    gotParts.add(part.kind() + "|" + part.key() + "|" + part.cost());
                }
            }
            List<String> wantParts = new ArrayList<>();
            for (JsonElement e : want.getAsJsonArray("parts")) {
                JsonObject part = e.getAsJsonObject();
                wantParts.add(part.get("kind").getAsString() + "|" + part.get("key").getAsString() + "|"
                        + part.get("cost").getAsLong());
            }
            if (gotParts.equals(wantParts)) {
                return "crown row without its coin field";
            }
        }
        return null;
    }
}
