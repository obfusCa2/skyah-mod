package net.skyah.mod;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Pure logic for in-game item/deal price reports sent over the WebSocket
 *  (works for both keyed and free-mode connections). */
public final class ModReportLogic {
    private static final Gson GSON = new Gson();
    static final int MAX_DETAILS = 300;
    static final int MAX_NAME = 120;
    static final long COOLDOWN_MS = 30_000L;

    public enum Reason {
        TOO_HIGH("too_high", "Price too high"),
        TOO_LOW("too_low", "Price too low"),
        WRONG_COMPS("wrong_comps", "Wrong comps"),
        OUTDATED("outdated", "Outdated price"),
        OTHER("other", "Other");

        public final String wire;
        public final String label;

        Reason(String wire, String label) {
            this.wire = wire;
            this.label = label;
        }
    }

    public record Ack(boolean ok, String code, String message) {
    }

    private static final Map<String, Long> RECENT = new LinkedHashMap<>();
    private static volatile Consumer<Ack> ackListener;

    private ModReportLogic() {
    }

    /** Normalizes a base item ID suitable for reporting ([A-Z0-9_:-], 1..80 chars), or null. */
    public static String cleanEaId(String raw) {
        if (raw == null) {
            return null;
        }
        String id = raw.trim().toUpperCase(Locale.ROOT);
        if (id.isEmpty() || id.length() > 80) {
            return null;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == ':' || c == '-';
            if (!ok) {
                return null;
            }
        }
        return id;
    }

    /** Strips control characters and caps length for user-entered or item display text. */
    public static String cleanText(String raw, int maxLen) {
        if (raw == null || maxLen <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), maxLen));
        boolean prevSpace = false;
        for (int i = 0; i < raw.length() && sb.length() < maxLen; i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                if ((c == '\n' || c == '\r' || c == '\t') && !prevSpace && sb.length() > 0) {
                    sb.append(' ');
                    prevSpace = true;
                }
                continue;
            }
            sb.append(c);
            prevSpace = c == ' ';
        }
        return sb.toString().trim();
    }

    public static String dedupeKey(String eaId, String auctionId) {
        String id = cleanEaId(eaId);
        String aid = auctionId == null ? "" : auctionId.trim().toLowerCase(Locale.ROOT);
        return (id == null ? "" : id) + "|" + aid;
    }

    public static synchronized boolean onCooldown(String eaId, String auctionId, long now) {
        String key = dedupeKey(eaId, auctionId);
        Long at = RECENT.get(key);
        return at != null && now - at < COOLDOWN_MS;
    }

    public static synchronized void markSent(String eaId, String auctionId, long now) {
        RECENT.entrySet().removeIf(e -> now - e.getValue() >= COOLDOWN_MS * 4L);
        RECENT.put(dedupeKey(eaId, auctionId), now);
    }

    /** Builds the compact JSON frame sent over the WebSocket, or null if required fields are invalid. */
    public static String buildFrame(String eaId, String itemName, Flip flip, Reason reason,
                                    String details, String modVersion) {
        String cleanId = cleanEaId(eaId);
        if (cleanId == null || reason == null) {
            return null;
        }
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "report");
        msg.put("v", 1);
        msg.put("ea_id", cleanId);
        msg.put("reason", reason.wire);
        String cleanName = cleanText(itemName, MAX_NAME);
        if (!cleanName.isEmpty()) {
            msg.put("item_name", cleanName);
        }
        if (flip != null) {
            if (flip.auctionId != null && !flip.auctionId.isBlank() && !"test".equalsIgnoreCase(flip.auctionId.trim())) {
                msg.put("auction_id", cleanText(flip.auctionId, 64));
            }
            if (flip.price > 0L) {
                msg.put("ask_price", flip.price);
            }
            if (flip.targetSellPrice != null && flip.targetSellPrice > 0L) {
                msg.put("target_price", flip.targetSellPrice);
            }
            if (flip.floor != null && flip.floor > 0L) {
                msg.put("floor_price", flip.floor);
            }
        }
        String cleanDetails = cleanText(details, MAX_DETAILS);
        if (!cleanDetails.isEmpty()) {
            msg.put("details", cleanDetails);
        }
        String ver = cleanText(modVersion, 24);
        if (!ver.isEmpty()) {
            msg.put("mod_version", ver);
        }
        return GSON.toJson(msg);
    }

    /** Parses {"type":"report_ack","ok":true|false,"code":"..."} from the server. */
    public static Ack parseAck(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonObject o = root.getAsJsonObject();
            boolean ok = o.has("ok") && o.get("ok").isJsonPrimitive() && o.get("ok").getAsBoolean();
            String code = o.has("code") && o.get("code").isJsonPrimitive() ? o.get("code").getAsString() : "";
            return new Ack(ok, code, messageFor(ok, code));
        } catch (Exception e) {
            return null;
        }
    }

    public static String messageFor(boolean ok, String code) {
        if (ok) {
            return "Report sent. Thank you!";
        }
        if (code == null) {
            return "Report could not be sent.";
        }
        return switch (code) {
            case "duplicate" -> "You already reported this item recently.";
            case "rate_limit", "busy" -> "Too many reports right now. Try again later.";
            case "disabled" -> "In-game reports are currently paused.";
            case "invalid" -> "Invalid report fields.";
            default -> "Report could not be sent.";
        };
    }

    static void setAckListener(Consumer<Ack> listener) {
        ackListener = listener;
    }

    /** Called on the WebSocket thread when {"type":"report_ack",...} arrives. */
    static void onServerAck(String json) {
        Ack ack = parseAck(json);
        if (ack == null) {
            return;
        }
        SkyAhLog.add("report ack: ok=" + ack.ok() + (ack.code().isEmpty() ? "" : " code=" + ack.code()));
        Consumer<Ack> l = ackListener;
        if (l != null) {
            l.accept(ack);
        }
    }

    static synchronized void resetForTests() {
        RECENT.clear();
        ackListener = null;
    }
}
