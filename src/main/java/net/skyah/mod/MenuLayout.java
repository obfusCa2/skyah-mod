package net.skyah.mod;

import java.util.ArrayList;
import java.util.List;

final class MenuLayout {
    static final int TOP = 24;

    static final int MARGIN = 2;

    static final int LINE = 10;

    private MenuLayout() {
    }

    static int buttonH(int height) {
        return height < 300 ? 18 : 20;
    }

    static int gap(int height) {
        return buttonH(height) + (height < 300 ? 3 : 4);
    }

    static int width(int screenWidth) {
        return Math.min(400, screenWidth - 32);
    }

    static boolean fits(int bottom, int height) {
        return bottom <= height - MARGIN;
    }

    record Home(int status, int allSet, List<Integer> problems, int flips, int flipsLine,
                int value, int valueLine, int tools, int last, int bottom) {
    }

    static Home home(int height, List<Boolean> problemButtons) {
        int h = buttonH(height);
        int g = gap(height);
        int y = TOP;
        int status = y;
        y += 14;
        int allSet = -1;
        List<Integer> problems = new ArrayList<>();
        if (problemButtons.isEmpty()) {
            allSet = y;
            y += 14;
        }
        for (boolean button : problemButtons) {
            problems.add(y);
            y += button ? g : 14;
        }
        y += 6;
        int flips = y;
        y += h + 3;
        int flipsLine = y;
        y += 14;
        int value = y;
        y += h + 3;
        int valueLine = y;
        y += 14;
        int tools = y;
        y += g;
        return new Home(status, allSet, problems, flips, flipsLine, value, valueLine, tools, y, y + h);
    }

    record Flips(int coverage, int[] rows, int hint, int risk, int last, int bottom) {
    }

    static Flips flips(int height) {
        int h = buttonH(height);
        int g = gap(height);
        int y = TOP + 16;
        int[] rows = {y, y + g, y + 2 * g, y + 3 * g};
        y = rows[3] + h + 4;
        int hint = y;
        y += 12;
        int risk = y;
        y += 16;
        return new Flips(TOP, rows, hint, risk, y, y + h);
    }

    record FlipsMore(int[] rows, int help, int last, int bottom) {
    }

    static FlipsMore flipsMore(int height, int helpLines) {
        int h = buttonH(height);
        int g = gap(height);
        int first = TOP;
        int second = TOP + g;
        int help = second + h + 6;
        int last = help + helpLines * LINE + 6;
        return new FlipsMore(new int[] {first, second}, help, last, last + h);
    }

    record Value(int status, int msg, int row1, int row2, int help, int last, int bottom) {
    }

    static Value value(int height, int helpLines) {
        int h = buttonH(height);
        int g = gap(height);
        int y = TOP;
        int status = y;
        y += 13;
        int msg = y;
        y += 14;
        int row1 = y;
        y += g;
        int row2 = y;
        y += h + 8;
        int help = y;
        y += helpLines * LINE + 8;
        int last = y;
        return new Value(status, msg, row1, row2, help, last, last + h);
    }

    record Settings(int status, int msg, int activate, int paste, int website, int hint, int options, int last,
                    int keys, int bottom) {
    }

    static Settings settings(int height, boolean activate, int hintLines, int keysLines) {
        int h = buttonH(height);
        int g = gap(height);
        int y = TOP;
        int status = y;
        y += 13;
        int msg = y;
        y += 14;
        int act = -1;
        if (activate) {
            act = y;
            y += g;
        }
        int paste = y;
        y += g;
        int website = -1;
        if (!activate) {
            website = y;
            y += g;
        }
        y += 2;
        int hint = y;
        y += hintLines * LINE + 8;
        int options = y;
        y += g;
        int last = y;
        y += g + 2;
        int keys = y;
        return new Settings(status, msg, act, paste, website, hint, options, last, keys,
                Math.max(last + h, keys + keysLines * LINE - 2));
    }

    record Tools(int[] rows, int note, int last, int bottom) {
    }

    static Tools tools(int height, int noteLines) {
        int h = buttonH(height);
        int g = gap(height);
        int[] rows = {TOP, TOP + g, TOP + 2 * g};
        int note = rows[2] + h + 6;
        int last = note + noteLines * LINE + 6;
        return new Tools(rows, note, last, last + h);
    }
}
