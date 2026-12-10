package net.skyah.mod;

/** In-memory session counters shown on the optional Session HUD. */
final class SessionStats {
    record Snapshot(int buys, long spent, long estProfit, long startedAt) {
    }

    private int buys = 0;
    private long spent = 0L;
    private long estProfit = 0L;
    private long startedAt = System.currentTimeMillis();

    synchronized void recordBuy(long buyPrice, Long targetSell) {
        if (buyPrice <= 0L) {
            return;
        }
        buys++;
        spent += buyPrice;
        if (targetSell != null && targetSell > 0L) {
            estProfit += HypixelFees.netProfit(buyPrice, targetSell);
        }
    }

    synchronized Snapshot snapshot() {
        return new Snapshot(buys, spent, estProfit, startedAt);
    }

    synchronized void reset() {
        buys = 0;
        spent = 0L;
        estProfit = 0L;
        startedAt = System.currentTimeMillis();
    }
}
