package net.skyah.mod;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MarketCheckLogic {
    private static final Pattern DECIMAL_COINS = Pattern.compile("([\\d,]+(?:\\.\\d+)?)");
    private static final Pattern FILLED_RE = Pattern.compile("(?i)Filled:\\s*([\\d,]+)\\s*/\\s*([\\d,]+)");

    enum State {
        TOP,
        UNDERCUT,
        UPGRADED,
        UNKNOWN
    }

    enum Side {
        BUY,
        SELL
    }

    record AhCheck(State state, long listedPrice, long liveLbin, long diff, long suggested) {
    }

    record BazaarOrder(Side side, double unitPrice, String productName) {
    }

    record BazaarCheck(State state, Side side, double orderPrice, double marketPrice, double diff, double suggested) {
    }

    private MarketCheckLogic() {
    }

    static boolean isManageAuctions(String title) {
        if (title == null) {
            return false;
        }
        String plain = AhSensor.plain(title).trim();
        return plain.contains("Manage Auctions") || plain.equals("Co-op Auction House");
    }

    static boolean isBazaarOrders(String title) {
        if (title == null) {
            return false;
        }
        return AhSensor.plain(title).trim().contains("Bazaar Orders");
    }

    static Long parseManageBin(List<String> lore) {
        if (lore == null || lore.isEmpty()) {
            return null;
        }
        Long binPrice = null;
        for (String raw : lore) {
            String line = AhSensor.plain(raw).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("Status:")) {
                String status = line.substring("Status:".length()).trim().toLowerCase();
                if (status.contains("sold") || status.contains("expired") || status.contains("ended")) {
                    return null;
                }
            }
            if (line.equalsIgnoreCase("Ended!") || line.startsWith("Click to collect")
                    || line.startsWith("Click to pick up")) {
                return null;
            }
            String after = AhSensor.after(line, "Buy it now:");
            if (after != null) {
                Long coins = AhSensor.coins(after);
                if (coins != null && coins > 0L) {
                    binPrice = coins;
                }
            }
        }
        return binPrice;
    }

    static AhCheck checkAhListing(long listedPrice, Long liveLbin) {
        if (listedPrice <= 0L || liveLbin == null || liveLbin <= 0L) {
            return new AhCheck(State.UNKNOWN, listedPrice, 0L, 0L, 0L);
        }
        if (listedPrice <= liveLbin) {
            return new AhCheck(State.TOP, listedPrice, liveLbin, 0L, liveLbin);
        }
        long diff = listedPrice - liveLbin;
        return new AhCheck(State.UNDERCUT, listedPrice, liveLbin, diff, HypixelFees.undercut(liveLbin));
    }

    static AhCheck checkUpgradedAh(long listedPrice, long estValue, long baseLbin) {
        if (listedPrice <= 0L || estValue <= 0L) {
            return new AhCheck(State.UNKNOWN, listedPrice, Math.max(0L, baseLbin), 0L, 0L);
        }
        return new AhCheck(State.UPGRADED, listedPrice, Math.max(0L, baseLbin), listedPrice - estValue, estValue);
    }

    static BazaarOrder parseBazaarOrder(String displayName, List<String> lore) {
        if (displayName == null || lore == null || lore.isEmpty()) {
            return null;
        }
        String plainName = AhSensor.plain(displayName).trim();
        Side side;
        if (plainName.regionMatches(true, 0, "BUY ", 0, 4)) {
            side = Side.BUY;
        } else if (plainName.regionMatches(true, 0, "SELL ", 0, 5)) {
            side = Side.SELL;
        } else {
            return null;
        }
        double unitPrice = -1.0;
        for (String raw : lore) {
            String line = AhSensor.plain(raw).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.contains("100%") || line.contains("100.0%")) {
                return null;
            }
            Matcher fm = FILLED_RE.matcher(line);
            if (fm.find()) {
                long filled = parseWhole(fm.group(1));
                long total = parseWhole(fm.group(2));
                if (total > 0L && filled >= total) {
                    return null;
                }
            }
            String after = AhSensor.after(line, "Price per unit:");
            if (after != null) {
                double v = parseDecimal(after);
                if (v > 0.0) {
                    unitPrice = v;
                }
            }
        }
        if (unitPrice <= 0.0) {
            return null;
        }
        return new BazaarOrder(side, unitPrice, PriceCache.cleanDisplayName(plainName));
    }

    static BazaarCheck checkBazaarOrder(BazaarOrder order, PriceCache.BazaarItem market) {
        if (order == null || market == null) {
            return new BazaarCheck(State.UNKNOWN, order == null ? Side.BUY : order.side(), 0.0, 0.0, 0.0, 0.0);
        }
        if (order.side() == Side.BUY) {
            double topBuy = market.sell();
            if (topBuy <= 0.0) {
                return new BazaarCheck(State.UNKNOWN, Side.BUY, order.unitPrice(), 0.0, 0.0, 0.0);
            }
            if (order.unitPrice() + 0.05 < topBuy) {
                double diff = topBuy - order.unitPrice();
                return new BazaarCheck(State.UNDERCUT, Side.BUY, order.unitPrice(), topBuy, diff, roundTenth(topBuy + 0.1));
            }
            return new BazaarCheck(State.TOP, Side.BUY, order.unitPrice(), topBuy, 0.0, order.unitPrice());
        }
        double topSell = market.buy();
        if (topSell <= 0.0) {
            return new BazaarCheck(State.UNKNOWN, Side.SELL, order.unitPrice(), 0.0, 0.0, 0.0);
        }
        if (order.unitPrice() - 0.05 > topSell) {
            double diff = order.unitPrice() - topSell;
            return new BazaarCheck(State.UNDERCUT, Side.SELL, order.unitPrice(), topSell, diff,
                    Math.max(0.1, roundTenth(topSell - 0.1)));
        }
        return new BazaarCheck(State.TOP, Side.SELL, order.unitPrice(), topSell, 0.0, order.unitPrice());
    }

    private static double roundTenth(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static long parseWhole(String s) {
        try {
            return Long.parseLong(s.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    static double parseDecimal(String text) {
        if (text == null) {
            return -1.0;
        }
        Matcher m = DECIMAL_COINS.matcher(text);
        if (!m.find()) {
            return -1.0;
        }
        try {
            return Double.parseDouble(m.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return -1.0;
        }
    }
}
