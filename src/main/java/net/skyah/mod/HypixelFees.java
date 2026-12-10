package net.skyah.mod;

final class HypixelFees {
    static final double BAZAAR_TAX = 0.0125;

    private HypixelFees() {
    }

    static double bazaarNetSpread(double buyOffer, double sellOrder) {
        return buyOffer * (1.0 - BAZAAR_TAX) - sellOrder;
    }

    static long listingFee(long price) {
        if (price <= 0L) {
            return 0L;
        }
        if (price < 10_000_000L) {
            return Math.round(price * 0.01);
        }
        if (price < 100_000_000L) {
            return Math.round(price * 0.02);
        }
        return Math.round(price * 0.025);
    }

    static long claimTax(long price) {
        if (price <= 1_000_000L) {
            return 0L;
        }
        return Math.min(Math.round(price * 0.01), price - 1_000_000L);
    }

    static long durationFee(int hours) {
        if (hours <= 0) {
            return 0L;
        }
        if (hours <= 1) {
            return 20L;
        }
        if (hours <= 6) {
            return 45L;
        }
        if (hours <= 12) {
            return 100L;
        }
        if (hours <= 24) {
            return 200L;
        }
        if (hours <= 48) {
            return 400L;
        }
        if (hours <= 72) {
            return 600L;
        }
        return 1_200L;
    }

    static long totalTax(long price) {
        return listingFee(price) + claimTax(price);
    }

    static long totalTax(long price, int durationHours) {
        return price <= 0L ? 0L : listingFee(price) + durationFee(durationHours) + claimTax(price);
    }

    static long netProfit(long buyPrice, long sellPrice) {
        return sellPrice - buyPrice - totalTax(sellPrice);
    }

    static boolean isBaseLbinIncompatible(String itemKey, Long targetSell, Long liveLbin) {
        return isBaseLbinIncompatible(itemKey, targetSell, liveLbin, false, null);
    }

    static boolean isBaseLbinIncompatible(String itemKey, Long targetSell, Long liveLbin,
                                          boolean itemHasUpgrades, Long localEst) {
        if (itemHasUpgrades) {
            return true;
        }
        if (itemKey != null) {
            String up = itemKey.toUpperCase(java.util.Locale.ROOT);
            if (up.equals("PET") || up.startsWith("PET_")) {
                return true;
            }
        }
        if (liveLbin != null && liveLbin > 0L) {
            if (targetSell != null && targetSell > 0L && targetSell > Math.round(liveLbin * 1.35)) {
                return true;
            }
            if (localEst != null && localEst > 0L && localEst > Math.round(liveLbin * 1.25)) {
                return true;
            }
        }
        return false;
    }

    static long recommendedPrice(Long targetSell, Long liveLbin, Long median) {
        return recommendedPrice(null, targetSell, liveLbin, median, false, null);
    }

    static long recommendedPrice(String itemKey, Long targetSell, Long liveLbin, Long median) {
        return recommendedPrice(itemKey, targetSell, liveLbin, median, false, null);
    }

    static long recommendedPrice(String itemKey, Long targetSell, Long liveLbin, Long median,
                                 boolean itemHasUpgrades, Long localEst) {
        Long best = null;
        boolean lbinMismatch = isBaseLbinIncompatible(itemKey, targetSell, liveLbin, itemHasUpgrades, localEst);
        if (targetSell != null && targetSell > 0L && liveLbin != null && liveLbin > 0L) {
            best = lbinMismatch ? targetSell : Math.min(targetSell, undercut(liveLbin));
        } else if (targetSell != null && targetSell > 0L) {
            best = targetSell;
        } else if (lbinMismatch) {
            return 0L;
        } else if (liveLbin != null && liveLbin > 0L) {
            best = undercut(liveLbin);
        } else if (median != null && median > 0L) {
            best = undercut(median);
        }
        return best == null ? 0L : Math.max(1L, best);
    }

    static long undercut(long ref) {
        if (ref <= 1_000L) {
            return Math.max(1L, ref - 1L);
        }
        if (ref < 100_000L) {
            return Math.max(1L, ref - 1_000L);
        }
        if (ref < 1_000_000L) {
            return Math.max(1L, ref - 5_000L);
        }
        if (ref < 10_000_000L) {
            return Math.max(1L, ref - 50_000L);
        }
        if (ref < 100_000_000L) {
            return Math.max(1L, ref - 100_000L);
        }
        return Math.max(1L, ref - 500_000L);
    }
}
