package net.skyah.mod;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuLayoutTest {
    private static final int[] HEIGHTS = {240, 270, 360};

    private static void fits(String page, int bottom, int height) {
        assertTrue(MenuLayout.fits(bottom, height), page + " ends at " + bottom + " on a screen " + height + " high");
    }

    @Test
    void sizesAsTheScreensAlwaysUsed() {
        assertEquals(18, MenuLayout.buttonH(240));
        assertEquals(21, MenuLayout.gap(240));
        assertEquals(20, MenuLayout.buttonH(300));
        assertEquals(24, MenuLayout.gap(300));
        assertEquals(395, MenuLayout.width(427));
        assertEquals(288, MenuLayout.width(320));
        assertEquals(400, MenuLayout.width(854));
    }

    @Test
    void homeFitsWithThreeProblemButtons() {
        for (int h : HEIGHTS) {
            fits("home", MenuLayout.home(h, List.of(true, true, true)).bottom(), h);
            fits("home", MenuLayout.home(h, List.of(false, true, false)).bottom(), h);
            fits("home", MenuLayout.home(h, List.of()).bottom(), h);
        }
        MenuLayout.Home none = MenuLayout.home(240, List.of());
        assertTrue(none.allSet() > 0);
        assertTrue(none.problems().isEmpty());
        MenuLayout.Home one = MenuLayout.home(240, List.of(true));
        assertEquals(-1, one.allSet());
        assertEquals(one.flipsLine() + 14, one.value());
        assertEquals(one.valueLine() + 14, one.tools());
        assertEquals(one.tools() + MenuLayout.gap(240), one.last());
    }

    @Test
    void valuePageFits() {
        for (int h : HEIGHTS) {
            fits("value", MenuLayout.value(h, 4).bottom(), h);
        }
    }

    @Test
    void toolsPageFits() {
        for (int h : HEIGHTS) {
            fits("tools", MenuLayout.tools(h, 3).bottom(), h);
        }
    }

    @Test
    void flipsPagesFit() {
        for (int h : HEIGHTS) {
            fits("flips", MenuLayout.flips(h).bottom(), h);

            fits("flips more", MenuLayout.flipsMore(h, 4).bottom(), h);
        }
    }

    @Test
    void settingsFits() {
        for (int h : HEIGHTS) {
            fits("settings", MenuLayout.settings(h, true, 3, 3).bottom(), h);
            fits("settings", MenuLayout.settings(h, false, 3, 3).bottom(), h);
        }
        MenuLayout.Settings s = MenuLayout.settings(240, false, 1, 1);
        assertEquals(-1, s.activate());
        assertTrue(s.website() > s.paste());
        assertTrue(s.options() > s.hint());
        assertTrue(s.last() > s.options());
    }
}
