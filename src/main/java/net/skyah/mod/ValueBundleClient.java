package net.skyah.mod;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.zip.GZIPInputStream;

final class ValueBundleClient {
    static final String URL = "https://api.skyah.net/v1/beta/value/bundle.json";

    static final long REFRESH_MS = 20 * 60_000L;

    static final long MAX_AGE_MS = 2 * 60 * 60_000L;

    static final long RETRY_MS = 60_000L;
    static final long RETRY_MAX_MS = 10 * 60_000L;

    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_UNPACKED_BYTES = 64 * 1024 * 1024;

    record FetchResult(boolean notModified, byte[] body, String etag) {
    }

    @FunctionalInterface
    interface Fetcher {
        FetchResult fetch(String ifNoneMatch) throws Exception;
    }

    private final Path cacheFile;
    private final Fetcher fetcher;
    private final LongSupplier clock;
    private final Executor executor;
    private final Consumer<String> log;
    private final AtomicBoolean loading = new AtomicBoolean();

    private record Loaded(ValueBundle bundle, long atMs) {
    }

    private volatile Loaded loaded;
    private volatile String cachedEtag;
    private volatile long retryAtMs;
    private volatile long retryWaitMs = RETRY_MS;
    private volatile boolean diskTried;
    private volatile String lastError = "";

    ValueBundleClient(Path cacheFile, Callable<byte[]> fetch, LongSupplier clock, Executor executor,
                      Consumer<String> log) {
        this(cacheFile, ifNoneMatch -> new FetchResult(false, fetch.call(), null), clock, executor, log);
    }

    ValueBundleClient(Path cacheFile, Fetcher fetcher, LongSupplier clock, Executor executor,
                      Consumer<String> log) {
        this.cacheFile = cacheFile;
        this.fetcher = fetcher;
        this.clock = clock;
        this.executor = executor;
        this.log = log;
    }

    static ValueBundleClient create(Path cacheFile, String userAgent, Consumer<String> log) {
        HttpClient http = PriceCache.http();
        Executor executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "skyah-value-bundle");
            thread.setDaemon(true);
            return thread;
        });
        return new ValueBundleClient(cacheFile,
                ifNoneMatch -> download(http, userAgent, ifNoneMatch), System::currentTimeMillis, executor, log);
    }

    ValueBundle current() {
        long now = clock.getAsLong();
        Loaded held = loaded;
        long age = held == null ? Long.MAX_VALUE : now - held.atMs();
        boolean due = held == null || age >= REFRESH_MS;
        if (due && (now >= retryAtMs || !diskTried) && loading.compareAndSet(false, true)) {
            try {
                executor.execute(this::load);
            } catch (RuntimeException e) {
                loading.set(false);
            }
        }
        return held != null && age < MAX_AGE_MS ? held.bundle() : null;
    }

    ValueBundle peek() {
        Loaded held = loaded;
        if (held == null) {
            return null;
        }
        long age = clock.getAsLong() - held.atMs();
        return age < MAX_AGE_MS ? held.bundle() : null;
    }

    long loadedAtMs() {
        Loaded held = loaded;
        return held == null ? 0L : held.atMs();
    }

    boolean refreshNow() {
        retryAtMs = 0L;
        if (!loading.compareAndSet(false, true)) {
            return false;
        }
        try {
            executor.execute(() -> {
                try {
                    fetchNow();
                } finally {
                    loading.set(false);
                }
            });
            return true;
        } catch (RuntimeException e) {
            loading.set(false);
            return false;
        }
    }

    String lastError() {
        return lastError;
    }

    private void load() {
        try {
            if (!diskTried) {
                diskTried = true;
                readDisk();
            }
            long now = clock.getAsLong();
            Loaded held = loaded;
            if ((held == null || now - held.atMs() >= REFRESH_MS) && now >= retryAtMs) {
                fetchNow();
            }
        } finally {
            loading.set(false);
        }
    }

    private void readDisk() {
        if (cacheFile == null || !Files.isRegularFile(cacheFile)) {
            return;
        }
        try {
            long writtenAt = Files.getLastModifiedTime(cacheFile).toMillis();
            long age = clock.getAsLong() - writtenAt;
            if (age < 0 || age >= MAX_AGE_MS) {
                return;
            }
            byte[] body = Files.readAllBytes(cacheFile);
            if (!unpacksWithin(body, MAX_UNPACKED_BYTES)) {
                return;
            }
            ValueBundle read = ValueBundle.parse(body);
            loaded = new Loaded(read, writtenAt);
            Path etagPath = etagFile();
            if (etagPath != null && Files.isRegularFile(etagPath)) {
                String saved = Files.readString(etagPath, StandardCharsets.UTF_8).trim();
                if (!saved.isEmpty() && saved.length() <= 128) {
                    cachedEtag = saved;
                }
            }
        } catch (IOException | RuntimeException e) {
            log.accept("value bundle: disk copy not read (" + e.getClass().getSimpleName() + ")");
        }
    }

    private Path etagFile() {
        return cacheFile == null ? null : cacheFile.resolveSibling(cacheFile.getFileName() + ".etag");
    }

    private void fetchNow() {
        try {
            Loaded held = loaded;
            String sendEtag = held != null ? cachedEtag : null;
            FetchResult res = fetcher.fetch(sendEtag);
            long now = clock.getAsLong();
            if (res.notModified()) {
                if (held == null) {
                    throw new IOException("HTTP 304 without cached bundle");
                }
                loaded = new Loaded(held.bundle(), now);
                if (res.etag() != null && !res.etag().isBlank()) {
                    cachedEtag = res.etag().trim();
                    writeEtag(cachedEtag);
                }
                touchDisk(now);
                retryAtMs = 0;
                retryWaitMs = RETRY_MS;
                if (!lastError.isEmpty()) {
                    log.accept("value bundle: loaded again");
                }
                lastError = "";
                return;
            }
            byte[] body = res.body();
            if (body == null || !unpacksWithin(body, MAX_UNPACKED_BYTES)) {
                throw new IOException("body too large");
            }
            ValueBundle read = ValueBundle.parse(body);
            loaded = new Loaded(read, now);
            cachedEtag = res.etag() != null && !res.etag().isBlank() ? res.etag().trim() : null;
            retryAtMs = 0;
            retryWaitMs = RETRY_MS;
            if (!lastError.isEmpty()) {
                log.accept("value bundle: loaded again");
            }
            lastError = "";
            writeDisk(body);
            writeEtag(cachedEtag);
        } catch (Exception e) {
            String error = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage());
            if (!error.equals(lastError)) {
                log.accept("value bundle: not loaded (" + error + ")");
            }
            lastError = error;
            retryAtMs = clock.getAsLong() + retryWaitMs;
            retryWaitMs = Math.min(RETRY_MAX_MS, retryWaitMs * 2);
        }
    }

    private void touchDisk(long nowMs) {
        if (cacheFile == null || !Files.isRegularFile(cacheFile)) {
            return;
        }
        try {
            Files.setLastModifiedTime(cacheFile, FileTime.fromMillis(nowMs));
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private void writeEtag(String etag) {
        Path etagPath = etagFile();
        if (etagPath == null) {
            return;
        }
        try {
            if (etag == null || etag.isBlank()) {
                Files.deleteIfExists(etagPath);
            } else {
                Files.createDirectories(etagPath.toAbsolutePath().getParent());
                Files.writeString(etagPath, etag, StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private void writeDisk(byte[] body) {
        if (cacheFile == null) {
            return;
        }
        try {
            Files.createDirectories(cacheFile.toAbsolutePath().getParent());
            Path part = cacheFile.resolveSibling(cacheFile.getFileName() + ".part");
            Files.write(part, body);
            Files.move(part, cacheFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            log.accept("value bundle: disk copy not written (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static FetchResult download(HttpClient http, String userAgent, String ifNoneMatch)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(URL))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", userAgent);
        if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
            builder.header("If-None-Match", ifNoneMatch);
        }
        HttpResponse<InputStream> response = http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            String etag = response.headers().firstValue("ETag").orElse(null);
            if (response.statusCode() == 304) {
                return new FetchResult(true, null, etag);
            }
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            byte[] body = in.readNBytes(MAX_BYTES + 1);
            if (body.length > MAX_BYTES) {
                throw new IOException("body too large");
            }
            return new FetchResult(false, body, etag);
        }
    }

    static boolean unpacksWithin(byte[] body, int limit) {
        if (body.length < 2 || (body[0] & 0xFF) != 0x1F || (body[1] & 0xFF) != 0x8B) {
            return body.length <= limit;
        }
        byte[] buf = new byte[8192];
        long total = 0;
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > limit) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
