package net.skyah.mod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueBundleClientTest {
    private static final String BODY = "{\"schema\":2,\"updated\":%d,\"live_updated\":2,\"all\":{},\"across\":{},"
            + "\"bazaar\":{\"RECOMBOBULATOR_3000\":10000000},\"lookup\":{},\"upgrade_costs\":{},\"gemstone_slots\":{},"
            + "\"items\":{\"A\":{\"base\":5}},\"pets\":{}}";

    private static byte[] body(long updated) {
        return String.format(BODY, updated).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] gzip(byte[] plain) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(plain);
        }
        return out.toByteArray();
    }

    private static final class Later implements java.util.concurrent.Executor {
        final List<Runnable> tasks = new ArrayList<>();

        @Override
        public void execute(Runnable task) {
            tasks.add(task);
        }

        void run() {
            List<Runnable> now = new ArrayList<>(tasks);
            tasks.clear();
            now.forEach(Runnable::run);
        }
    }

    @Test
    void currentNeverLoadsOnTheCallingThread() {
        Later later = new Later();
        AtomicInteger fetches = new AtomicInteger();
        ValueBundleClient client = new ValueBundleClient(null, () -> {
            fetches.incrementAndGet();
            return body(1);
        }, () -> 1_000_000L, later, line -> { });
        assertNull(client.current());
        assertNull(client.current());
        assertEquals(0, fetches.get());

        assertEquals(1, later.tasks.size());
        later.run();
        assertEquals(1, fetches.get());
        ValueBundle bundle = client.current();
        assertNotNull(bundle);
        assertEquals(1, bundle.updated);
        assertEquals(10_000_000L, bundle.bazaar("RECOMBOBULATOR_3000"));
        assertEquals(0, later.tasks.size());
    }

    @Test
    void theBundleIsFetchedAgainAfterTheRefreshTimeAndGzipIsRead() throws IOException {
        Later later = new Later();
        AtomicLong now = new AtomicLong(1_000_000L);
        AtomicInteger fetches = new AtomicInteger();
        byte[] second = gzip(body(2));
        ValueBundleClient client = new ValueBundleClient(null,
                () -> fetches.incrementAndGet() == 1 ? body(1) : second, now::get, later, line -> { });
        client.current();
        later.run();
        ValueBundle first = client.current();
        now.addAndGet(ValueBundleClient.REFRESH_MS - 1);
        assertSame(first, client.current());
        assertEquals(0, later.tasks.size());
        now.addAndGet(1);

        assertSame(first, client.current());
        assertEquals(1, later.tasks.size());
        later.run();
        assertEquals(2, client.current().updated);
        assertEquals(2, fetches.get());
    }

    @Test
    void aFailedFetchKeepsTheOldBundleAndWaitsLongerEachTime() {
        Later later = new Later();
        AtomicLong now = new AtomicLong(1_000_000L);
        AtomicInteger fetches = new AtomicInteger();
        List<String> log = new ArrayList<>();
        ValueBundleClient client = new ValueBundleClient(null, () -> {
            if (fetches.incrementAndGet() > 1) {
                throw new IOException("HTTP 503");
            }
            return body(1);
        }, now::get, later, log::add);
        client.current();
        later.run();
        ValueBundle first = client.current();
        now.addAndGet(ValueBundleClient.REFRESH_MS);
        client.current();
        later.run();
        assertEquals(2, fetches.get());
        assertSame(first, client.current());
        assertEquals("IOException HTTP 503", client.lastError());

        assertEquals(0, later.tasks.size());
        now.addAndGet(ValueBundleClient.RETRY_MS - 1);
        client.current();
        assertEquals(0, later.tasks.size());
        now.addAndGet(1);
        client.current();
        later.run();
        assertEquals(3, fetches.get());

        now.addAndGet(ValueBundleClient.RETRY_MS);
        client.current();
        assertEquals(0, later.tasks.size());
        now.addAndGet(ValueBundleClient.RETRY_MS);
        client.current();
        later.run();
        assertEquals(4, fetches.get());

        assertEquals(1, log.size());

        now.set(1_000_000L + ValueBundleClient.MAX_AGE_MS);
        assertNull(client.current());
    }

    @Test
    void theDiskCopyIsThereRightAfterAStart(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("bundle.json.gz");
        Later later = new Later();
        AtomicLong now = new AtomicLong(50_000_000L);
        AtomicInteger fetches = new AtomicInteger();
        ValueBundleClient writer = new ValueBundleClient(file, () -> {
            fetches.incrementAndGet();
            return gzip(body(7));
        }, now::get, later, line -> { });
        writer.current();
        later.run();
        assertTrue(Files.isRegularFile(file));
        assertEquals(1, fetches.get());

        Files.setLastModifiedTime(file, FileTime.fromMillis(now.get()));
        now.addAndGet(5 * 60_000L);
        ValueBundleClient fresh = new ValueBundleClient(file, () -> {
            fetches.incrementAndGet();
            return body(8);
        }, now::get, later, line -> { });
        assertNull(fresh.current());
        later.run();
        assertEquals(7, fresh.current().updated);
        assertEquals(1, fetches.get());

        now.addAndGet(55 * 60_000L);
        ValueBundleClient hourLater = new ValueBundleClient(file, () -> {
            fetches.incrementAndGet();
            return body(9);
        }, now::get, later, line -> { });
        hourLater.current();
        later.run();
        assertEquals(9, hourLater.current().updated);
        assertEquals(2, fetches.get());

        Files.setLastModifiedTime(file, FileTime.fromMillis(now.get() - ValueBundleClient.MAX_AGE_MS));
        ValueBundleClient old = new ValueBundleClient(file, () -> {
            throw new IOException("offline");
        }, now::get, later, line -> { });
        old.current();
        later.run();
        assertNull(old.current());
    }

    @Test
    void aBodyThatIsNoBundleIsRefused() {
        assertThrows(IOException.class, () -> ValueBundle.parse("<html>".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> ValueBundle.parse("[1]".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> ValueBundle.parse(
                "{\"schema\":3,\"items\":{}}".getBytes(StandardCharsets.UTF_8)));
        Later later = new Later();
        ValueBundleClient client = new ValueBundleClient(null, () -> "{\"schema\":1}".getBytes(StandardCharsets.UTF_8),
                () -> 1L, later, line -> { });
        client.current();
        later.run();
        assertNull(client.current());
        assertTrue(client.lastError().contains("schema"), client.lastError());
    }

    @Test
    void theRefreshTimeIsBetween15And30Minutes() {
        assertTrue(ValueBundleClient.REFRESH_MS >= 15 * 60_000L && ValueBundleClient.REFRESH_MS <= 30 * 60_000L);
        assertTrue(ValueBundleClient.MAX_AGE_MS > ValueBundleClient.REFRESH_MS);
        assertTrue(ValueBundleClient.URL.startsWith("https://api.skyah.net/v1/beta/value/bundle.json"));
    }

    @Test
    void unpacksWithinEnforcesDecompressedLimit() throws IOException {
        byte[] payload = "a".repeat(20_000).getBytes(StandardCharsets.UTF_8);
        byte[] gz = gzip(payload);
        assertTrue(ValueBundleClient.unpacksWithin(gz, 20_000));
        assertTrue(!ValueBundleClient.unpacksWithin(gz, 19_999));
        assertTrue(ValueBundleClient.unpacksWithin(payload, 20_000));
        assertTrue(!ValueBundleClient.unpacksWithin(payload, 19_999));
    }

    @Test
    void conditionalEtag304KeepsBundleAndRefreshesTimestamp(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("bundle.json.gz");
        Later later = new Later();
        AtomicLong now = new AtomicLong(10_000_000L);
        List<String> sentEtags = new ArrayList<>();
        ValueBundleClient client = new ValueBundleClient(file, ifNoneMatch -> {
            sentEtags.add(ifNoneMatch);
            if (ifNoneMatch == null) {
                return new ValueBundleClient.FetchResult(false, gzip(body(42)), "W/\"abcd1234\"");
            }
            return new ValueBundleClient.FetchResult(true, null, "W/\"abcd1234\"");
        }, now::get, later, line -> { });

        client.current();
        later.run();
        ValueBundle first = client.current();
        assertNotNull(first);
        assertEquals(42, first.updated);
        assertNull(sentEtags.get(0));

        now.addAndGet(ValueBundleClient.REFRESH_MS);
        client.current();
        later.run();
        assertSame(first, client.current());
        assertEquals(now.get(), client.loadedAtMs());
        assertEquals("W/\"abcd1234\"", sentEtags.get(1));
        assertEquals("", client.lastError());
    }
}
