package net.skyah.mod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PanelScaleTest {
    @Test
    void settingIsClamped() {
        assertEquals(0.8, PanelScale.clamp(0.8), 1e-9);
        assertEquals(0.5, PanelScale.clamp(0.1), 1e-9);
        assertEquals(2.0, PanelScale.clamp(3.0), 1e-9);
        assertEquals(PanelScale.DEFAULT, PanelScale.clamp(Double.NaN), 1e-9);
        assertEquals(PanelScale.DEFAULT, PanelScale.clamp(Double.POSITIVE_INFINITY), 1e-9);
    }

    @Test
    void smoothEffectiveScaleAtEveryGuiScale() {
        for (int gui = 0; gui <= 6; gui++) {
            assertEquals(0.8f, PanelScale.effective(0.8, gui), 1e-6);
            assertEquals(0.5f, PanelScale.effective(0.5, gui), 1e-6);
            assertEquals(1.23f, PanelScale.effective(1.234, gui), 1e-6);
            assertEquals(2.0f, PanelScale.effective(2.0, gui), 1e-6);
        }
    }

    @Test
    void nudgeStepsByFivePercentWithoutWrap() {
        assertEquals(0.85, PanelScale.nudge(0.8, 1, 2), 1e-9);
        assertEquals(0.75, PanelScale.nudge(0.8, -1, 2), 1e-9);
        assertEquals(2.0, PanelScale.nudge(2.0, 1, 4), 1e-9);
        assertEquals(0.5, PanelScale.nudge(0.5, -1, 4), 1e-9);
        assertEquals(0.85, PanelScale.nudge(0.82, 1, 3), 1e-9);
        assertEquals(0.80, PanelScale.nudge(0.82, -1, 3), 1e-9);
    }

    @Test
    void canNudgeSaysWhenTheEndIsReached() {
        assertTrue(PanelScale.canNudge(0.8, -1, 1));
        assertTrue(PanelScale.canNudge(0.8, 1, 1));
        assertFalse(PanelScale.canNudge(0.5, -1, 2));
        assertFalse(PanelScale.canNudge(2.0, 1, 2));
        assertEquals("80%", PanelScale.percent(0.8f));
        assertEquals("125%", PanelScale.percent(1.25f));
    }
}
