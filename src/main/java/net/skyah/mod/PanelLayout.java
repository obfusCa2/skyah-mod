package net.skyah.mod;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PanelLayout {
    static final String DEAL = "deal";

    static final String RELIST = "relist";

    static final String SESSION = "session";

    static final List<String> IDS = List.of(DEAL, RELIST, SESSION);

    static final int EDGE = 2;

    public static final class Place {
        public boolean shown = true;
        public double scale = PanelScale.DEFAULT;
        public Double x = null;
        public Double y = null;

        public Place() {
        }

        Place(boolean shown, double scale, Double x, Double y) {
            this.shown = shown;
            this.scale = scale;
            this.x = x;
            this.y = y;
        }

        boolean moved() {
            return x != null || y != null;
        }

        Place copy() {
            return new Place(shown, scale, x, y);
        }
    }

    private PanelLayout() {
    }

    static String name(String id) {
        if (DEAL.equals(id)) {
            return "Deal panel";
        }
        if (RELIST.equals(id)) {
            return "Relist panel";
        }
        if (SESSION.equals(id)) {
            return "Session HUD";
        }
        return id;
    }

    static Place sanitize(Place p) {
        if (p == null) {
            return new Place();
        }
        return new Place(p.shown, PanelScale.clamp(p.scale), fraction(p.x), fraction(p.y));
    }

    private static Double fraction(Double v) {
        if (v == null || !Double.isFinite(v)) {
            return null;
        }
        return clamp01(v);
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    static Map<String, Place> migrate(Map<String, Place> panels, Double legacyScale) {
        Map<String, Place> out = new LinkedHashMap<>();
        if (panels != null) {
            for (Map.Entry<String, Place> e : panels.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    out.put(e.getKey(), sanitize(e.getValue()));
                }
            }
        }
        if (legacyScale != null && !out.containsKey(DEAL)) {
            Place p = new Place();
            p.scale = PanelScale.clamp(legacyScale);
            out.put(DEAL, p);
        }
        return out;
    }

    static Place get(Map<String, Place> panels, String id) {
        Place p = panels == null ? null : panels.get(id);
        return p == null ? new Place() : p;
    }

    static Place edit(Map<String, Place> panels, String id) {
        return panels.computeIfAbsent(id, k -> new Place());
    }

    static int clamp(int pos, int size, int screen) {
        int hi = screen - size - EDGE;
        if (hi < EDGE) {
            return Math.max(0, (screen - size) / 2);
        }
        return Math.max(EDGE, Math.min(hi, pos));
    }

    static int pos(double frac, int size, int screen) {
        int free = Math.max(0, screen - size - 2 * EDGE);
        return clamp(EDGE + (int) Math.round(clamp01(frac) * free), size, screen);
    }

    static double frac(int pos, int size, int screen) {
        int free = screen - size - 2 * EDGE;
        if (free <= 0) {
            return 0.5;
        }
        return clamp01((pos - EDGE) / (double) free);
    }

    static int[] place(Place p, int screenW, int screenH, int w, int h, int defX, int defY) {
        int x = p != null && p.x != null ? pos(p.x, w, screenW) : clamp(defX, w, screenW);
        int y = p != null && p.y != null ? pos(p.y, h, screenH) : clamp(defY, h, screenH);
        return new int[] {x, y};
    }

    static void moveTo(Place p, int x, int y, int screenW, int screenH, int w, int h) {
        p.x = frac(x, w, screenW);
        p.y = frac(y, h, screenH);
    }

    static int[] dealDefault(int screenW, int screenH, int rows, float scale, int w) {
        int r = Math.max(1, Math.min(6, rows));
        int cw = 176;
        int ch = 114 + r * 18;
        int cx = (screenW - cw) / 2;
        int cy = (screenH - ch) / 2;
        int left = (int) Math.floor(cx / scale);
        int right = (int) Math.ceil((cx + cw) / scale);
        int x = right + 6;
        if (x + w > (int) Math.floor(screenW / scale) - 4) {
            x = left - w - 6;
        }
        if (x < 4) {
            x = 4;
        }
        int y = Math.max(4, (int) Math.ceil(cy / scale));
        return new int[] {x, y};
    }

    static int[] relistDefault(int screenW, int screenH, int rows, float scale, int w) {
        int r = Math.max(1, Math.min(6, rows));
        int cw = 176;
        int ch = 114 + r * 18;
        int cx = (screenW - cw) / 2;
        int cy = (screenH - ch) / 2;
        int left = (int) Math.floor(cx / scale);
        int right = (int) Math.ceil((cx + cw) / scale);
        int x = left - w - 6;
        if (x < 4) {
            x = right + 6;
        }
        int maxX = (int) Math.floor(screenW / scale) - w - 4;
        if (x > maxX) {
            x = Math.max(4, maxX);
        }
        int y = Math.max(4, (int) Math.ceil(cy / scale));
        return new int[] {x, y};
    }

    static int[] sessionDefault() {
        return new int[] {6, 6};
    }

    static String describe(Map<String, Place> panels) {
        StringBuilder sb = new StringBuilder();
        for (String id : IDS) {
            Place p = get(panels, id);
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(id).append(p.shown ? " shown " : " hidden ")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", p.scale))
                    .append(p.moved() ? String.format(java.util.Locale.ROOT, " x %.2f y %.2f",
                            p.x == null ? -1.0 : p.x, p.y == null ? -1.0 : p.y) : " default place");
        }
        return sb.toString();
    }

    static int units(int gui, float scale) {
        return (int) Math.floor(gui / scale);
    }

    enum Corner {
        NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;

        boolean anchorLeft() {
            return this == TOP_RIGHT || this == BOTTOM_RIGHT;
        }

        boolean anchorTop() {
            return this == BOTTOM_LEFT || this == BOTTOM_RIGHT;
        }
    }

    static final int CORNER_HIT = 12;

    static Corner cornerAt(double mx, double my, int l, int t, int r, int b) {
        if (mx < l - 3 || mx > r + 3 || my < t - 3 || my > b + 3) {
            return Corner.NONE;
        }
        int sz = Math.max(6, Math.min(CORNER_HIT, Math.min(r - l, b - t) / 3));
        boolean left = mx <= l + sz;
        boolean right = mx >= r - sz;
        boolean top = my <= t + sz;
        boolean bottom = my >= b - sz;
        if (left && top) {
            return Corner.TOP_LEFT;
        }
        if (right && top) {
            return Corner.TOP_RIGHT;
        }
        if (left && bottom) {
            return Corner.BOTTOM_LEFT;
        }
        if (right && bottom) {
            return Corner.BOTTOM_RIGHT;
        }
        return Corner.NONE;
    }

    static void resizeFromCorner(Place p, Corner corner, double mx, double my,
                                 double anchorX, double anchorY,
                                 int screenW, int screenH, int w, int h, int guiScale) {
        if (p == null || corner == Corner.NONE || w <= 0 || h <= 0) {
            return;
        }
        double dx = corner.anchorLeft() ? (mx - anchorX) : (anchorX - mx);
        double dy = corner.anchorTop() ? (my - anchorY) : (anchorY - my);
        double rawScale = 0.5 * (Math.max(1.0, dx) / w + Math.max(1.0, dy) / h);
        double clamped = PanelScale.clamp(rawScale);
        float eff = PanelScale.effective(clamped, guiScale);
        p.scale = eff;
        double newLeft = corner.anchorLeft() ? anchorX : anchorX - w * eff;
        double newTop = corner.anchorTop() ? anchorY : anchorY - h * eff;
        int ux = (int) Math.round(newLeft / eff);
        int uy = (int) Math.round(newTop / eff);
        moveTo(p, ux, uy, units(screenW, eff), units(screenH, eff), w, h);
    }
}
