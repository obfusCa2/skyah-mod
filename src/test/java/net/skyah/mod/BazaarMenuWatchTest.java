package net.skyah.mod;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class BazaarMenuWatchTest {
    private static final long T0 = 1_763_000_000_000L;
    private static final String MENU = "Confirm Buy Order";

    private static List<Map<String, Object>> slots(String... names) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            Map<String, Object> slot = new LinkedHashMap<>();
            slot.put("i", i);
            slot.put("name", names[i]);
            out.add(slot);
        }
        return out;
    }

    @Test
    void recordsAStateOnceItStayedTheSame() {
        BazaarMenuWatch w = new BazaarMenuWatch();
        assertNull(w.look(MENU, slots("Go Back"), T0));
        assertNull(w.look(MENU, slots("Go Back", "Buy Order"), T0 + 50));
        assertNull(w.look(MENU, slots("Go Back", "Buy Order"), T0 + 200));
        BazaarMenuWatch.Shot shot = w.look(MENU, slots("Go Back", "Buy Order"), T0 + 300);
        assertNotNull(shot);
        assertEquals(2, shot.slots().size());
        assertEquals(T0 + 50, shot.at());
        assertNull(w.look(MENU, slots("Go Back", "Buy Order"), T0 + 900));
        assertNull(w.close());
    }

    @Test
    void keepsTheFullerStateWhenAClickComesBeforeItSettled() {
        BazaarMenuWatch w = new BazaarMenuWatch();
        assertNull(w.look(MENU, slots("Go Back"), T0));
        assertNull(w.look(MENU, slots("Go Back", "Buy Order"), T0 + 50));
        // The click 100 ms later takes the order item out of the menu.
        BazaarMenuWatch.Shot shot = w.look(MENU, slots("Go Back"), T0 + 150);
        assertNotNull(shot);
        assertEquals(2, shot.slots().size());
        assertEquals(T0 + 50, shot.at());
        BazaarMenuWatch.Shot last = w.close();
        assertNotNull(last);
        assertEquals(1, last.slots().size());
    }

    @Test
    void aMenuThatStillFillsInIsNotRecordedHalfway() {
        BazaarMenuWatch w = new BazaarMenuWatch();
        assertNull(w.look(MENU, slots("Go Back"), T0));
        assertNull(w.look(MENU, slots("Go Back", "Close"), T0 + 50));
        assertNull(w.look(MENU, slots("Go Back", "Close", "Buy Order"), T0 + 100));
        BazaarMenuWatch.Shot last = w.close();
        assertNotNull(last);
        assertEquals(3, last.slots().size());
    }

    @Test
    void anotherMenuStartsFresh() {
        BazaarMenuWatch w = new BazaarMenuWatch();
        assertNull(w.look(MENU, slots("Go Back", "Buy Order"), T0));
        // A new title is a new menu: the state before it is not taken for a clicked one.
        assertNull(w.look("Order options", slots("Go Back"), T0 + 50));
        BazaarMenuWatch.Shot last = w.close();
        assertNotNull(last);
        assertEquals("Order options", last.title());
        assertNull(w.close());
    }
}
