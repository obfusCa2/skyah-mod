package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class McGuiChrome {
    private static final int BLACK = 0xFF000000;

    private static final int L_BODY = 0xFFC6C6C6;
    private static final int L_HI = 0xFFFFFFFF;
    private static final int L_SH = 0xFF555555;
    private static final int L_TAB_OFF = 0xFF9E9E9E;
    private static final int L_TAB_HOV = 0xFFB0B0B0;
    private static final int L_TAB_OFF_HI = 0xFFC2C2C2;
    private static final int L_SLOT_DARK = 0xFF555555;
    private static final int L_SLOT_LIGHT = 0xFFF2F2F2;
    private static final int L_SLOT_CORNER = 0xFF9E9E9E;
    private static final int L_BTN_FACE = 0xFFA8A8A8;
    private static final int L_BTN_HOV = 0xFFBABABA;
    private static final int L_BTN_HI = 0xFFE2E2E2;
    private static final int L_BTN_ACT_FACE = 0xFF7D7D7D;
    private static final int L_BTN_ACT_DARK = 0xFF424242;
    private static final int L_BTN_ACT_HI = 0xFFD8D8D8;
    private static final int L_INK = 0xFF222222;
    private static final int L_INK_MUTED = 0xFF4F4F4F;
    private static final int L_INK_DIS = 0xFF7B7B7B;

    private static final int D_BODY = 0xFF2B2C32;
    private static final int D_HI = 0xFF4B4D57;
    private static final int D_SH = 0xFF141519;
    private static final int D_TAB_OFF = 0xFF1F2026;
    private static final int D_TAB_HOV = 0xFF272930;
    private static final int D_TAB_OFF_HI = 0xFF393B44;
    private static final int D_SLOT_DARK = 0xFF101115;
    private static final int D_SLOT_LIGHT = 0xFF4B4D57;
    private static final int D_SLOT_CORNER = 0xFF2B2C32;
    private static final int D_BTN_FACE = 0xFF3A3C45;
    private static final int D_BTN_HOV = 0xFF494C58;
    private static final int D_BTN_HI = 0xFF5D606D;
    private static final int D_INK = 0xFFF0F2F5;
    private static final int D_INK_MUTED = 0xFF9AA0AD;
    private static final int D_INK_DIS = 0xFF5B606B;

    static final int ITEM_SLOT_BG = 0xFF8B8B8B;
    static final int ITEM_SLOT_BG_DARK = 0xFF1C1D22;
    static final int MONITOR_BG = 0xFF111216;
    static final int STRIP_BG = 0xFF1A1B20;
    static final int LIST_BG = 0xFF16171C;

    private McGuiChrome() {
    }

    static int ink(boolean dark) {
        return dark ? D_INK : L_INK;
    }

    static int mutedInk(boolean dark) {
        return dark ? D_INK_MUTED : L_INK_MUTED;
    }

    static int itemSlotBg(boolean dark) {
        return dark ? ITEM_SLOT_BG_DARK : ITEM_SLOT_BG;
    }

    static int stripBg(boolean dark) {
        return dark ? STRIP_BG : 0xFFB2B2B2;
    }

    static int stripSep(boolean dark) {
        return dark ? 0x2AFFFFFF : 0x45404040;
    }

    static int monitorBg(boolean dark) {
        return dark ? MONITOR_BG : 0xFFD9D5C9;
    }

    static int listBg(boolean dark) {
        return dark ? LIST_BG : 0xFFB8B8B8;
    }

    static int loreBg(boolean dark) {
        return dark ? 0xFF15171D : 0xFF2D2F36;
    }

    static int gridH(boolean dark) {
        return dark ? 0x16FFFFFF : 0x223D3930;
    }

    static int gridV(boolean dark) {
        return dark ? 0x14FFFFFF : 0x1A3D3930;
    }

    static int axisLine(boolean dark) {
        return dark ? 0x42FFFFFF : 0x553D3930;
    }

    static int crosshair(boolean dark) {
        return dark ? 0x55FFFFFF : 0x66222222;
    }

    static int trendRgb(boolean dark) {
        return dark ? 0xFFAA00 : 0xB86700;
    }

    static int buyRgb(boolean dark) {
        return dark ? 0x55FFFF : 0x027690;
    }

    static int sellRgb(boolean dark) {
        return dark ? 0xFFAA00 : 0xB86700;
    }

    static int dotRgb(long sellTimeSec, boolean dark) {
        if (sellTimeSec > 0L && sellTimeSec <= 3L * 3600L) {
            return dark ? 0x55FF88 : 0x15803D;
        }
        if (sellTimeSec > 0L && sellTimeSec <= 12L * 3600L) {
            return dark ? 0x55EEFF : 0x0284C7;
        }
        return dark ? 0x9AA6BA : 0x5B6472;
    }

    static int dotBorder(boolean dark) {
        return dark ? 0xCC101113 : 0xB0FFFFFF;
    }

    static int bandFill(boolean dark) {
        return dark ? 0x0B55FFFF : 0x160E7490;
    }

    static int bandBorder(boolean dark) {
        return dark ? 0x1A55FFFF : 0x330E7490;
    }

    static int refLine(boolean dark) {
        return dark ? 0xB055FFFF : 0xCC0E7490;
    }

    static int refTagBg(boolean dark) {
        return dark ? 0xE0101113 : 0xE8D9D5C9;
    }

    static int refTagInk(boolean dark) {
        return dark ? 0xFF55FFFF : 0xFF0A5E73;
    }

    static int statLabel(boolean dark) {
        return dark ? 0xFF9AA0AD : 0xFF454545;
    }

    static int statSub(boolean dark) {
        return dark ? 0xFF6B7280 : 0xFF5A5A5A;
    }

    static int statPrimary(boolean dark) {
        return dark ? 0xFFFFFFFF : 0xFF1A1A1A;
    }

    static int statGold(boolean dark) {
        return dark ? 0xFFFFAA00 : 0xFF8F5200;
    }

    static int statAqua(boolean dark) {
        return dark ? 0xFF55FFFF : 0xFF006478;
    }

    static int statGreen(boolean dark) {
        return dark ? 0xFF55FF55 : 0xFF0D7524;
    }

    static int statRed(boolean dark) {
        return dark ? 0xFFFF5555 : 0xFFA81C1C;
    }

    static int formatColor(ChatFormatting cf, boolean dark) {
        if (cf == null) {
            return statGreen(dark);
        }
        if (!dark) {
            return switch (cf) {
                case DARK_GREEN, GREEN -> 0xFF0D7524;
                case AQUA, DARK_AQUA -> 0xFF006478;
                case GOLD, YELLOW -> 0xFF8F5200;
                case LIGHT_PURPLE, DARK_PURPLE -> 0xFF7A1FA2;
                case RED, DARK_RED -> 0xFFA81C1C;
                case GRAY, DARK_GRAY -> 0xFF4F4F4F;
                default -> 0xFF1A1A1A;
            };
        }
        return switch (cf) {
            case DARK_GREEN -> 0xFF00AA00;
            case GREEN -> 0xFF55FF55;
            case AQUA -> 0xFF55FFFF;
            case DARK_AQUA -> 0xFF00AAAA;
            case GOLD -> 0xFFFFAA00;
            case YELLOW -> 0xFFFFFF55;
            case LIGHT_PURPLE -> 0xFFFF55FF;
            case DARK_PURPLE -> 0xFFAA00AA;
            case RED -> 0xFFFF5555;
            case DARK_RED -> 0xFFAA0000;
            case GRAY -> 0xFFAAAAAA;
            case DARK_GRAY -> 0xFF6B7280;
            default -> 0xFFFFFFFF;
        };
    }

    static void drawText(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color, boolean dark) {
        g.text(font, Component.literal(text), x, y, color, dark);
    }

    static void drawText(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, boolean dark) {
        g.text(font, text, x, y, color, dark);
    }

    static void drawScaledText(GuiGraphicsExtractor g, Font font, String text, float x, float y,
                               float scale, int color, boolean dark) {
        if (Math.abs(scale - 1.0f) < 0.01f) {
            g.text(font, Component.literal(text), Math.round(x), Math.round(y), color, dark);
            return;
        }
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        g.text(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, dark);
        g.pose().popMatrix();
    }

    static void drawScaledText(GuiGraphicsExtractor g, Font font, Component text, float x, float y,
                               float scale, int color, boolean dark) {
        if (Math.abs(scale - 1.0f) < 0.01f) {
            g.text(font, text, Math.round(x), Math.round(y), color, dark);
            return;
        }
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        g.text(font, text, Math.round(x / scale), Math.round(y / scale), color, dark);
        g.pose().popMatrix();
    }

    static void drawPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean dark) {
        if (w < 8 || h < 8) {
            return;
        }
        int body = dark ? D_BODY : L_BODY;
        int hi = dark ? D_HI : L_HI;
        int sh = dark ? D_SH : L_SH;

        g.fill(x + 2, y, x + w - 2, y + 1, BLACK);
        g.fill(x + 2, y + h - 1, x + w - 2, y + h, BLACK);
        g.fill(x, y + 2, x + 1, y + h - 2, BLACK);
        g.fill(x + w - 1, y + 2, x + w, y + h - 2, BLACK);
        g.fill(x + 1, y + 1, x + 2, y + 2, BLACK);
        g.fill(x + w - 2, y + 1, x + w - 1, y + 2, BLACK);
        g.fill(x + 1, y + h - 2, x + 2, y + h - 1, BLACK);
        g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, BLACK);

        g.fill(x + 1, y + 2, x + w - 1, y + h - 2, body);
        g.fill(x + 2, y + 1, x + w - 2, y + h - 1, body);

        g.fill(x + 2, y + 1, x + w - 2, y + 3, hi);
        g.fill(x + 1, y + 2, x + 3, y + h - 2, hi);

        g.fill(x + 2, y + h - 3, x + w - 2, y + h - 1, sh);
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 2, sh);

        g.fill(x + w - 3, y + 2, x + w - 2, y + 3, body);
        g.fill(x + 2, y + h - 3, x + 3, y + h - 2, body);
    }

    static void drawTopTab(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                           String label, boolean active, boolean hovered, boolean disabled, boolean dark) {
        if (w < 8 || h < 8) {
            return;
        }
        int body = active
                ? (dark ? D_BODY : L_BODY)
                : (hovered && !disabled ? (dark ? D_TAB_HOV : L_TAB_HOV) : (dark ? D_TAB_OFF : L_TAB_OFF));
        int hi = active ? (dark ? D_HI : L_HI) : (dark ? D_TAB_OFF_HI : L_TAB_OFF_HI);
        int sh = dark ? D_SH : L_SH;
        int topY = active ? y : y + 2;
        int botY = active ? y + h + 3 : y + h;

        g.fill(x + 2, topY, x + w - 2, topY + 1, BLACK);
        g.fill(x + 1, topY + 1, x + 2, topY + 2, BLACK);
        g.fill(x + w - 2, topY + 1, x + w - 1, topY + 2, BLACK);
        g.fill(x, topY + 2, x + 1, botY - (active ? 2 : 0), BLACK);
        g.fill(x + w - 1, topY + 2, x + w, botY - (active ? 2 : 0), BLACK);

        g.fill(x + 2, topY + 1, x + w - 2, botY, body);
        g.fill(x + 1, topY + 2, x + w - 1, botY, body);
        g.fill(x + 2, topY + 1, x + w - 2, topY + 2, hi);
        g.fill(x + 1, topY + 2, x + 2, botY - (active ? 1 : 0), hi);
        g.fill(x + w - 2, topY + 2, x + w - 1, botY - (active ? 2 : 0), sh);
        if (active) {
            g.fill(x + 2, y + h, x + w - 2, y + h + 3, body);
            g.fill(x + 1, y + h, x + 2, y + h + 3, hi);
            g.fill(x + w - 2, y + h, x + w - 1, y + h + 1, sh);
            g.fill(x + w - 2, y + h + 1, x + w - 1, y + h + 3, body);
        }

        int col = disabled
                ? (dark ? D_INK_DIS : L_INK_DIS)
                : (active ? (dark ? D_INK : L_INK) : (hovered ? (dark ? D_INK : 0xFF181818) : (dark ? D_INK_MUTED : L_INK_MUTED)));
        int tx = x + (w - font.width(label)) / 2;
        int ty = topY + (h - (active ? 8 : 9)) / 2 + 1;
        g.text(font, Component.literal(label), tx, ty, col, dark);
    }

    static void drawSlot(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, boolean dark) {
        if (w < 4 || h < 4) {
            return;
        }
        int tl = dark ? D_SLOT_DARK : L_SLOT_DARK;
        int br = dark ? D_SLOT_LIGHT : L_SLOT_LIGHT;
        int corner = dark ? D_SLOT_CORNER : L_SLOT_CORNER;

        g.fill(x, y, x + w - 1, y + 1, tl);
        g.fill(x, y, x + 1, y + h - 1, tl);
        g.fill(x + 1, y + h - 1, x + w, y + h, br);
        g.fill(x + w - 1, y + 1, x + w, y + h, br);
        g.fill(x + w - 1, y, x + w, y + 1, corner);
        g.fill(x, y + h - 1, x + 1, y + h, corner);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    static void drawButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                           String label, boolean active, boolean hovered, int activeColor, boolean dark) {
        if (w < 6 || h < 6) {
            return;
        }
        g.fill(x, y, x + w, y + h, BLACK);
        if (active) {
            int face = dark ? 0xFF1F2127 : L_BTN_ACT_FACE;
            int tl = dark ? 0xFF0E0F12 : L_BTN_ACT_DARK;
            int br = dark ? 0xFF5A5E6A : L_BTN_ACT_HI;
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, face);
            g.fill(x + 1, y + 1, x + w - 1, y + 2, tl);
            g.fill(x + 1, y + 1, x + 2, y + h - 1, tl);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, br);
            g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, br);
            int tx = x + (w - font.width(label)) / 2;
            int ty = y + (h - 8) / 2 + 1;
            int txtCol = dark ? activeColor : 0xFFFFFFFF;
            g.text(font, Component.literal(label), tx, ty, txtCol, true);
        } else {
            int face = hovered ? (dark ? D_BTN_HOV : L_BTN_HOV) : (dark ? D_BTN_FACE : L_BTN_FACE);
            int hi = dark ? D_BTN_HI : L_BTN_HI;
            int sh = dark ? D_SH : L_SH;
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, face);
            g.fill(x + 1, y + 1, x + w - 2, y + 2, hi);
            g.fill(x + 1, y + 1, x + 2, y + h - 2, hi);
            g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, sh);
            g.fill(x + w - 2, y + 2, x + w - 1, y + h - 1, sh);
            int tx = x + (w - font.width(label)) / 2;
            int ty = y + (h - 8) / 2 + 1;
            int col = dark ? (hovered ? 0xFFFFFFFF : D_INK) : (hovered ? 0xFF111111 : L_INK);
            g.text(font, Component.literal(label), tx, ty, col, dark);
        }
    }

    static void drawTintedButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                                 String label, boolean bold, boolean hovered, boolean disabled,
                                 int faceArgb, int hoverArgb, int hiArgb, int shArgb,
                                 boolean dark, double progress, int progressArgb) {
        if (w < 8 || h < 8) {
            return;
        }
        g.fill(x, y, x + w, y + h, BLACK);
        int face = disabled ? (dark ? 0xFF282A31 : 0xFF8C8C8C) : (hovered ? hoverArgb : faceArgb);
        int hi = disabled ? (dark ? 0xFF393C46 : 0xFFA6A6A6) : hiArgb;
        int sh = disabled ? (dark ? 0xFF15161B : 0xFF555555) : shArgb;

        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, face);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, hi);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, hi);
        g.fill(x + 2, y + h - 3, x + w - 1, y + h - 1, sh);
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 1, sh);

        if (progress > 0.0 && progressArgb != 0) {
            int pw = Math.max(1, (int) Math.round((w - 4) * Math.min(1.0, progress)));
            g.fill(x + 2, y + h - 4, x + 2 + pw, y + h - 2, progressArgb);
        }

        Component comp = bold ? Component.literal(label).withStyle(ChatFormatting.BOLD) : Component.literal(label);
        int tx = x + (w - font.width(comp)) / 2;
        int ty = y + (h - 8) / 2;
        int txtCol = disabled ? (dark ? 0xFF7B8190 : 0xFF4F4F4F) : 0xFFFFFFFF;
        g.text(font, comp, tx, ty, txtCol, !disabled || dark);
    }

    static void drawBadge(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                          String label, int textArgb, int fillArgb, boolean dark) {
        drawSlot(g, x, y, w, h, fillArgb, dark);
        int lw = Math.round(font.width(label) * 0.85f);
        drawScaledText(g, font, label, x + (w - lw) / 2.0f, y + (h - 7) / 2.0f, 0.85f, textArgb, dark);
    }
}
