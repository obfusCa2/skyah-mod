package net.skyah.mod;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

/** Checks WebSocket URLs passed to /skyah url so an untrusted command cannot
 *  quietly redirect the player's API key header to a third-party host. */
final class UrlGuard {
    static final long CONFIRM_TTL_MS = 30_000L;
    private static final SecureRandom RNG = new SecureRandom();

    private static String pendingUrl;
    private static String pendingToken;
    private static long pendingExpiresAt;

    private UrlGuard() {
    }

    /** Normalized lowercase host without trailing dots, or null if invalid. */
    static String extractHost(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("wss") && !scheme.equalsIgnoreCase("ws"))) {
                return null;
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            while (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            return host.isEmpty() ? null : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True only for wss://*.skyah.net and local loopback addresses. */
    static boolean isTrusted(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String host = extractHost(raw);
        if (host == null) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
        boolean wss = "wss".equalsIgnoreCase(uri.getScheme());
        if (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]")) {
            return true;
        }
        return wss && (host.equals("skyah.net") || host.endsWith(".skyah.net"));
    }

    /** Stores an untrusted URL for 30s and returns its one-time confirm token. */
    static synchronized String arm(String url, long now) {
        byte[] bytes = new byte[18];
        RNG.nextBytes(bytes);
        pendingUrl = url.trim();
        pendingToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        pendingExpiresAt = now + CONFIRM_TTL_MS;
        return pendingToken;
    }

    /** Result of confirming a pending untrusted URL. */
    record Confirm(String url, String error) {
    }

    static synchronized Confirm confirm(String token, long now) {
        if (pendingToken == null || pendingUrl == null) {
            return new Confirm(null, "No pending URL change to confirm.");
        }
        if (now > pendingExpiresAt) {
            clear();
            return new Confirm(null, "Confirmation expired. Run /skyah url again if you still want to switch.");
        }
        if (token == null || !pendingToken.equals(token.trim())) {
            return new Confirm(null, "Invalid confirmation token. Run /skyah url again.");
        }
        String url = pendingUrl;
        clear();
        return new Confirm(url, null);
    }

    static synchronized void clear() {
        pendingUrl = null;
        pendingToken = null;
        pendingExpiresAt = 0L;
    }
}
