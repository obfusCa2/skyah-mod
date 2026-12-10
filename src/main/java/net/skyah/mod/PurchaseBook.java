package net.skyah.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

final class PurchaseBook {
    static final int MAX_ENTRIES = 120;
    static final int MAX_LISTED = 60;
    static final long MAX_AGE_MS = 14L * 86_400_000L;
    private static final int MAX_VIEWED = 24;
    private static final long VIEW_TTL_MS = 5 * 60_000L;
    private static final long RECENT_CONSUME_GUARD_MS = 10 * 60_000L;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    static final class Entry {
        public String itemUuid;
        public String eaId;
        public String name;
        public String nameFormatted;
        public long buyPrice;
        public Long targetSell;
        public Long floor;
        public String auctionId;
        public long boughtAt;
        public String source;
        public boolean listed;
        public long listedAt;

        Entry() {
        }

        Entry(String itemUuid, String eaId, String name, long buyPrice, Long targetSell, Long floor,
              String auctionId, long boughtAt, String source) {
            this(itemUuid, eaId, name, null, buyPrice, targetSell, floor, auctionId, boughtAt, source);
        }

        Entry(String itemUuid, String eaId, String name, String nameFormatted, long buyPrice,
              Long targetSell, Long floor, String auctionId, long boughtAt, String source) {
            this.itemUuid = normUuid(itemUuid);
            this.eaId = cleanId(eaId);
            this.name = name == null ? "" : AhSensor.plain(name).trim();
            this.nameFormatted = nameFormatted != null && !nameFormatted.isBlank() ? nameFormatted : null;
            this.buyPrice = buyPrice;
            this.targetSell = targetSell;
            this.floor = floor;
            this.auctionId = auctionId;
            this.boughtAt = boughtAt;
            this.source = source == null ? "mod" : source;
            this.listed = false;
            this.listedAt = 0L;
        }
    }

    record Match(Entry entry, int sameItemCount, boolean byUuid, boolean fromListed) {
        Match(Entry entry, int sameItemCount, boolean byUuid) {
            this(entry, sameItemCount, byUuid, false);
        }
    }

    record MatchList(List<Entry> entries, boolean byUuid, boolean fromListed) {
        MatchList(List<Entry> entries, boolean byUuid) {
            this(entries, byUuid, false);
        }

        boolean isEmpty() {
            return entries == null || entries.isEmpty();
        }
    }

    record Viewed(String itemUuid, String eaId, String name, long price, Flip flip, long seenAt) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> recentListed = new ArrayList<>();
    private final Deque<Viewed> viewed = new ArrayDeque<>();
    private final Path file;

    PurchaseBook(Path file) {
        this.file = file;
    }

    static String normUuid(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.replace("-", "").trim().toLowerCase(Locale.ROOT);
        return s.matches("^[0-9a-f]{32}$") ? s : null;
    }

    static String cleanId(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    synchronized void load() {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file));
            if (!root.isJsonArray()) {
                return;
            }
            entries.clear();
            recentListed.clear();
            long now = System.currentTimeMillis();
            for (JsonElement el : root.getAsJsonArray()) {
                Entry e = GSON.fromJson(el, Entry.class);
                if (e != null && e.buyPrice > 0L && now - e.boughtAt <= MAX_AGE_MS) {
                    e.itemUuid = normUuid(e.itemUuid);
                    e.eaId = cleanId(e.eaId);
                    e.name = e.name == null ? "" : AhSensor.plain(e.name).trim();
                    if (e.source == null) {
                        e.source = "mod";
                    }
                    if (e.listed) {
                        recentListed.add(e);
                    } else {
                        entries.add(e);
                    }
                }
            }
            trim();
        } catch (Exception ignored) {
        }
    }

    synchronized void save() {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            List<Entry> combined = new ArrayList<>(entries.size() + recentListed.size());
            combined.addAll(entries);
            combined.addAll(recentListed);
            Files.writeString(file, GSON.toJson(combined));
        } catch (Exception ignored) {
        }
    }

    synchronized void rememberViewed(String itemUuid, String eaId, String name, long price, Flip flip, long now) {
        String plain = name == null ? "" : AhSensor.plain(name).trim();
        if (plain.isEmpty() && itemUuid == null && eaId == null) {
            return;
        }
        String u = normUuid(itemUuid);
        String id = cleanId(eaId);

        Flip keptFlip = flip;
        Iterator<Viewed> it = viewed.iterator();
        while (it.hasNext()) {
            Viewed v = it.next();
            if (now - v.seenAt > VIEW_TTL_MS) {
                it.remove();
            } else if (u != null && u.equals(v.itemUuid)) {
                if (keptFlip == null && v.flip != null) {
                    keptFlip = v.flip;
                }
                it.remove();
            }
        }
        viewed.addFirst(new Viewed(u, id, plain, price, keptFlip, now));
        while (viewed.size() > MAX_VIEWED) {
            viewed.removeLast();
        }
    }

    synchronized Viewed findViewed(String purchasedName, long price, long now) {
        return lookupViewed(purchasedName, price, now, false);
    }

    synchronized Viewed takeViewed(String purchasedName, long price, long now) {
        return lookupViewed(purchasedName, price, now, true);
    }

    private Viewed lookupViewed(String purchasedName, long price, long now, boolean remove) {
        String want = SkyAhPanel.normalized(purchasedName);
        Viewed exactHit = null;
        Viewed nameHit = null;
        for (Viewed v : viewed) {
            if (now - v.seenAt > VIEW_TTL_MS) {
                continue;
            }
            String got = SkyAhPanel.normalized(v.name);
            boolean nameMatch = !want.isEmpty() && (want.equals(got)
                    || (want.length() >= 6 && got.length() >= 6 && (want.contains(got) || got.contains(want))));
            if (!nameMatch) {
                continue;
            }
            if (price > 0L && v.price == price) {
                exactHit = v;
                break;
            }
            if (nameHit == null) {
                nameHit = v;
            }
        }
        Viewed chosen = exactHit != null ? exactHit : nameHit;
        if (remove && chosen != null) {
            viewed.remove(chosen);
        }
        return chosen;
    }

    synchronized Entry recordModBuy(String itemUuid, String eaId, String name, long buyPrice,
                                    Long targetSell, Long floor, String auctionId, long now) {
        return recordModBuy(itemUuid, eaId, name, null, buyPrice, targetSell, floor, auctionId, now);
    }

    synchronized Entry recordModBuy(String itemUuid, String eaId, String name, String nameFormatted,
                                    long buyPrice, Long targetSell, Long floor, String auctionId, long now) {
        Entry e = new Entry(itemUuid, eaId, name, nameFormatted, buyPrice, targetSell, floor, auctionId, now, "mod");
        upsert(e);
        prune(now);
        save();
        return e;
    }

    synchronized int mergeServerJson(String json, long now) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return 0;
            }
            JsonObject obj = root.getAsJsonObject();
            JsonArray arr = obj.has("items") && obj.get("items").isJsonArray() ? obj.getAsJsonArray("items") : null;
            if (arr == null) {
                return 0;
            }
            List<Entry> incoming = new ArrayList<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                long price = optLong(o, "buy_price", optLong(o, "price", 0L));
                if (price <= 0L) {
                    continue;
                }
                String uuid = optStr(o, "item_uuid");
                String eaId = optStr(o, "ea_id");
                String name = optStr(o, "name");
                Long target = optLongObj(o, "target_sell_price");
                Long floor = optLongObj(o, "floor");
                String aid = optStr(o, "auction_id");
                long at = optLong(o, "bought_at_ms", now);
                if (at <= 0L) {
                    at = now;
                }
                incoming.add(new Entry(uuid, eaId, name, price, target, floor, aid, at, "server"));
            }
            mergeServer(incoming, now);
            save();
            return incoming.size();
        } catch (Exception e) {
            return 0;
        }
    }

    synchronized void mergeServer(List<Entry> serverEntries, long now) {
        List<Entry> keptLocal = new ArrayList<>();
        for (Entry existing : entries) {
            if ("mod".equals(existing.source)) {
                keptLocal.add(existing);
            }
        }
        entries.clear();
        for (Entry s : serverEntries) {
            boolean recentlyConsumed = false;
            for (Entry listed : recentListed) {
                if (sameRecord(s, listed)) {
                    carryMetadata(s, listed);
                    if (listed.listedAt > 0L && now - listed.listedAt <= RECENT_CONSUME_GUARD_MS) {
                        recentlyConsumed = true;
                    }
                    break;
                }
            }
            if (recentlyConsumed) {
                continue;
            }

            for (Entry local : keptLocal) {
                if (sameRecord(s, local)) {
                    carryMetadata(s, local);
                    break;
                }
            }
            upsert(s);
        }

        for (Entry local : keptLocal) {
            boolean covered = false;
            for (Entry s : entries) {
                if (sameRecord(s, local)) {
                    covered = true;
                    break;
                }
            }
            if (!covered && now - local.boughtAt <= MAX_AGE_MS) {
                entries.add(local);
            }
        }
        prune(now);
    }

    private static void carryMetadata(Entry dst, Entry src) {
        if (dst.targetSell == null) {
            dst.targetSell = src.targetSell;
        }
        if (dst.floor == null) {
            dst.floor = src.floor;
        }
        if (dst.itemUuid == null) {
            dst.itemUuid = src.itemUuid;
        }
        if (dst.eaId == null || "PET".equals(dst.eaId) || "ENCHANTED_BOOK".equals(dst.eaId)) {
            if (src.eaId != null && !"PET".equals(src.eaId) && !"ENCHANTED_BOOK".equals(src.eaId)) {
                dst.eaId = src.eaId;
            } else if (dst.eaId == null) {
                dst.eaId = src.eaId;
            }
        }
        if (dst.name.isEmpty()) {
            dst.name = src.name;
        }
        if (dst.nameFormatted == null) {
            dst.nameFormatted = src.nameFormatted;
        }
    }

    synchronized Match match(String itemUuid, String eaId, String displayName) {
        MatchList list = matchAll(itemUuid, eaId, displayName);
        if (list.isEmpty()) {
            return null;
        }
        return new Match(list.entries().get(0), list.entries().size(), list.byUuid(), false);
    }

    synchronized MatchList matchAll(String itemUuid, String eaId, String displayName) {
        return matchIn(entries, itemUuid, eaId, displayName, false);
    }

    synchronized MatchList matchForRelist(String itemUuid, String eaId, String displayName) {
        MatchList open = matchIn(entries, itemUuid, eaId, displayName, false);
        if (!open.isEmpty()) {
            return open;
        }
        MatchList listed = matchIn(recentListed, itemUuid, eaId, displayName, true);
        if (listed.isEmpty()) {
            return listed;
        }

        List<Entry> reversed = new ArrayList<>(listed.entries());
        java.util.Collections.reverse(reversed);
        return new MatchList(reversed, listed.byUuid(), true);
    }

    synchronized Match matchIncludingListed(String itemUuid, String eaId, String displayName) {
        Match open = match(itemUuid, eaId, displayName);
        if (open != null) {
            return open;
        }
        MatchList listed = matchIn(recentListed, itemUuid, eaId, displayName, true);
        if (listed.isEmpty()) {
            return null;
        }
        return new Match(listed.entries().get(listed.entries().size() - 1),
                listed.entries().size(), listed.byUuid(), true);
    }

    private static MatchList matchIn(List<Entry> pool, String itemUuid, String eaId,
                                     String displayName, boolean fromListed) {
        String u = normUuid(itemUuid);
        if (u != null) {
            for (int i = pool.size() - 1; i >= 0; i--) {
                Entry e = pool.get(i);
                if (u.equals(e.itemUuid)) {
                    return new MatchList(List.of(e), true, fromListed);
                }
            }
        }
        String id = cleanId(eaId);
        if (id != null && !"PET".equals(id) && !"ENCHANTED_BOOK".equals(id)) {
            List<Entry> hits = new ArrayList<>();
            for (Entry e : pool) {
                if (id.equals(e.eaId)) {
                    hits.add(e);
                }
            }
            if (!hits.isEmpty()) {
                return new MatchList(hits, false, fromListed);
            }
        }
        String want = SkyAhPanel.normalized(displayName);
        if (!want.isEmpty()) {
            List<Entry> hits = new ArrayList<>();
            for (Entry e : pool) {
                String got = SkyAhPanel.normalized(e.name);
                if (!got.isEmpty() && (want.equals(got)
                        || (want.length() >= 6 && got.length() >= 6 && (want.contains(got) || got.contains(want))))) {
                    hits.add(e);
                }
            }
            if (!hits.isEmpty()) {
                return new MatchList(hits, false, fromListed);
            }
        }
        return new MatchList(List.of(), false, fromListed);
    }

    synchronized boolean consume(Entry entry) {
        if (entry == null) {
            return false;
        }
        boolean removed = entries.remove(entry);
        if (!removed && entry.itemUuid != null) {
            removed = entries.removeIf(e -> entry.itemUuid.equals(e.itemUuid));
        }
        if (removed) {
            entry.listed = true;
            entry.listedAt = System.currentTimeMillis();
            if (entry.itemUuid != null) {
                recentListed.removeIf(e -> entry.itemUuid.equals(e.itemUuid));
            }
            recentListed.add(entry);
            trim();
            save();
        }
        return removed;
    }

    synchronized boolean restoreOpen(Entry entry) {
        if (entry == null) {
            return false;
        }
        boolean removed = recentListed.remove(entry);
        if (!removed && entry.itemUuid != null) {
            removed = recentListed.removeIf(e -> entry.itemUuid.equals(e.itemUuid));
        }
        if (removed) {
            entry.listed = false;
            entry.listedAt = 0L;
            entries.add(entry);
            trim();
            save();
        }
        return removed;
    }

    synchronized boolean remove(Entry entry) {
        if (entry == null) {
            return false;
        }
        boolean removed = entries.remove(entry) || recentListed.remove(entry);
        if (!removed && entry.itemUuid != null) {
            boolean r1 = entries.removeIf(e -> entry.itemUuid.equals(e.itemUuid));
            boolean r2 = recentListed.removeIf(e -> entry.itemUuid.equals(e.itemUuid));
            removed = r1 || r2;
        }
        if (removed) {
            save();
        }
        return removed;
    }

    synchronized List<Entry> recentOpen(int limit) {
        return sortedCopy(entries, limit);
    }

    synchronized List<Entry> recentListed(int limit) {
        return sortedCopy(recentListed, limit);
    }

    synchronized List<Entry> recentAll(int limit) {
        List<Entry> open = sortedCopy(entries, 0);
        List<Entry> listed = sortedCopy(recentListed, 0);
        List<Entry> out = new ArrayList<>(open.size() + listed.size());
        out.addAll(open);
        out.addAll(listed);
        if (limit > 0 && out.size() > limit) {
            return new ArrayList<>(out.subList(0, limit));
        }
        return out;
    }

    private static List<Entry> sortedCopy(List<Entry> src, int limit) {
        List<Entry> out = new ArrayList<>(src);
        out.sort(Comparator.comparingLong((Entry e) -> e.boughtAt).reversed());
        if (limit > 0 && out.size() > limit) {
            return new ArrayList<>(out.subList(0, limit));
        }
        return out;
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized int listedCount() {
        return recentListed.size();
    }

    synchronized int totalCount() {
        return entries.size() + recentListed.size();
    }

    private void upsert(Entry e) {
        for (int i = 0; i < entries.size(); i++) {
            Entry cur = entries.get(i);
            if (sameRecord(cur, e)) {
                carryMetadata(e, cur);
                entries.set(i, e);
                return;
            }
        }
        entries.add(e);
    }

    private static boolean sameRecord(Entry a, Entry b) {
        if (a.itemUuid != null && b.itemUuid != null) {
            return a.itemUuid.equals(b.itemUuid);
        }
        if (a.auctionId != null && !a.auctionId.isEmpty()
                && b.auctionId != null && !b.auctionId.isEmpty()) {
            return a.auctionId.equals(b.auctionId);
        }

        boolean crossSource = a.source != null && b.source != null && !a.source.equals(b.source);
        if (crossSource && a.buyPrice == b.buyPrice && Math.abs(a.boughtAt - b.boughtAt) <= 5 * 60_000L) {
            if (a.eaId != null && !"PET".equals(a.eaId) && !"ENCHANTED_BOOK".equals(a.eaId)
                    && a.eaId.equals(b.eaId)) {
                return true;
            }
            String na = SkyAhPanel.normalized(a.name);
            String nb = SkyAhPanel.normalized(b.name);
            return !na.isEmpty() && na.equals(nb);
        }
        return false;
    }

    private void prune(long now) {
        entries.removeIf(e -> now - e.boughtAt > MAX_AGE_MS);
        recentListed.removeIf(e -> now - e.boughtAt > MAX_AGE_MS);
        trim();
    }

    private void trim() {
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
        }
        while (recentListed.size() > MAX_LISTED) {
            recentListed.remove(0);
        }
    }

    private static String optStr(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        try {
            String s = o.get(key).getAsString().trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static long optLong(JsonObject o, String key, long fallback) {
        Long v = optLongObj(o, key);
        return v == null ? fallback : v;
    }

    private static Long optLongObj(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        try {
            return o.get(key).getAsLong();
        } catch (Exception e) {
            return null;
        }
    }
}
