package net.skyah.mod;

import java.util.List;
import java.util.Map;

/** Decides which states of an open bazaar menu are recorded, free of game
 *  classes so it can be tested.
 *
 *  A menu fills in after its screen opens, so a state counts once its slots
 *  stayed the same for SETTLE_MS. A click takes items out of the menu again:
 *  when a state loses items before it settled, the fuller state is kept, since
 *  it is the one the click was made on. The last state of a closing screen is
 *  kept as well. */
final class BazaarMenuWatch {
    /** One menu state to record: taken at {@code at}. */
    record Shot(String title, List<Map<String, Object>> slots, long at) {
    }

    static final long SETTLE_MS = 250L;

    private String title;
    private List<Map<String, Object>> slots;
    private String key;
    private String sentKey;
    private long changedAt;

    /** One look at the open menu. Returns the state to record now, or null. */
    Shot look(String t, List<Map<String, Object>> read, long now) {
        String k = t + "|" + read;
        if (!k.equals(key)) {
            Shot before = null;
            if (key != null && !key.equals(sentKey) && t.equals(title) && read.size() < slots.size()) {
                before = shot();
            }
            title = t;
            slots = read;
            key = k;
            changedAt = now;
            return before;
        }
        if (now - changedAt >= SETTLE_MS && !k.equals(sentKey)) {
            return shot();
        }
        return null;
    }

    /** The screen closed or changed: its last state if it was not recorded yet. */
    Shot close() {
        Shot last = key != null && !key.equals(sentKey) ? shot() : null;
        forget();
        return last;
    }

    void forget() {
        title = null;
        slots = null;
        key = null;
        sentKey = null;
        changedAt = 0L;
    }

    private Shot shot() {
        sentKey = key;
        return slots == null || slots.isEmpty() ? null : new Shot(title, slots, changedAt);
    }
}
