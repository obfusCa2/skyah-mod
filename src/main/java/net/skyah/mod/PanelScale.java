package net.skyah.mod;

final class PanelScale {
    static final double MIN = 0.5;
    static final double MAX = 2.0;
    static final double DEFAULT = 0.8;
    static final double STEP = 0.05;

    private PanelScale() {
    }

    static double clamp(double v) {
        if (!Double.isFinite(v)) {
            return DEFAULT;
        }
        double clamped = Math.max(MIN, Math.min(MAX, v));
        return Math.round(clamped * 100.0) / 100.0;
    }

    static float effective(double setting, int guiScale) {
        return (float) clamp(setting);
    }

    static double nudge(double setting, int dir, int guiScale) {
        int d = Integer.signum(dir);
        if (d == 0) {
            return clamp(setting);
        }
        double cur = clamp(setting);
        double snapped = d > 0
                ? (Math.floor(cur / STEP + 1e-6) + 1.0) * STEP
                : (Math.ceil(cur / STEP - 1e-6) - 1.0) * STEP;
        return clamp(snapped);
    }

    static boolean canNudge(double setting, int dir, int guiScale) {
        return Math.abs(effective(nudge(setting, dir, guiScale), guiScale) - effective(setting, guiScale)) > 1e-5f;
    }

    static String percent(float drawn) {
        return Math.round(drawn * 100) + "%";
    }
}
