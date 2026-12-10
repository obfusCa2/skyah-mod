package net.skyah.mod;

import java.util.List;
import java.util.Locale;

final class BinOverlayLogic {
    static final int ITEM_SLOT = 13;
    static final int BUY_SLOT = 31;
    static final int GO_BACK_SLOT = 49;
    static final int CONFIRM_SLOT = 11;
    static final int CONFIRM_CANCEL_SLOT = 15;
    static final int OWN_CLAIM_SLOT = 31;
    static final int OWN_CANCEL_SLOT = 33;

    enum State {
        INIT,
        BUYING,
        WAITING,
        CANT_AFFORD,
        SOLD,
        CONFIRMING,
        OWN_CLAIM,
        OWN_CANCEL
    }

    private BinOverlayLogic() {
    }

    static boolean isCreateListingTitle(String title) {
        if (title == null) {
            return false;
        }
        String plain = AhSensor.plain(title).trim();
        return plain.equalsIgnoreCase("Create BIN Auction")
                || plain.equalsIgnoreCase("Create Auction")
                || plain.equalsIgnoreCase("Confirm BIN Auction")
                || plain.equalsIgnoreCase("Confirm Auction");
    }

    static boolean shouldSkipOverlay(State slotState) {
        return slotState == State.OWN_CANCEL;
    }

    static boolean isBedFlipSignal(boolean preApiFlip, boolean lockedFlip, State slotState) {
        return slotState == State.WAITING || preApiFlip || lockedFlip;
    }

    static State detectScreen(String title, int containerSlots) {
        if (title == null) {
            return null;
        }
        String plain = AhSensor.plain(title).trim();
        if (plain.contains("BIN Auction View") && containerSlots == 54) {
            return State.INIT;
        }
        if (plain.equals("Confirm Purchase") && containerSlots == 27) {
            return State.CONFIRMING;
        }
        return null;
    }

    static int actionSlotFor(State state) {
        return state == State.CONFIRMING ? CONFIRM_SLOT : BUY_SLOT;
    }

    static State classifyAction(String itemId, String customName, List<String> lore, State current) {
        if (itemId == null || itemId.isEmpty()) {
            return current;
        }
        String id = itemId.toLowerCase(Locale.ROOT);
        String name = AhSensor.plain(customName).trim();
        String lowerName = name.toLowerCase(Locale.ROOT);
        String joinedLore = lore == null ? "" : AhSensor.plain(String.join("\n", lore));
        String lowerLore = joinedLore.toLowerCase(Locale.ROOT);

        if (id.endsWith("black_stained_glass_pane")
                || lowerLore.contains("your own auction")
                || lowerLore.contains("own auction")) {
            return State.OWN_CANCEL;
        }
        if (id.endsWith("_bed")) {
            return State.WAITING;
        }
        if (lowerLore.contains("cannot afford")
                || lowerLore.contains("can't afford")
                || lowerLore.contains("not enough coins")
                || lowerName.contains("cannot afford")) {
            return State.CANT_AFFORD;
        }
        boolean isPoisonPotato = id.endsWith(":poisonous_potato") || id.equals("poisonous_potato");
        boolean isAnyPotato = isPoisonPotato
                || id.endsWith(":potato") || id.endsWith(":baked_potato")
                || id.equals("potato") || id.equals("baked_potato");
        if (isAnyPotato) {
            boolean looksSold = lowerLore.contains("someone else purchased")
                    || lowerLore.contains("buyer:")
                    || lowerLore.contains("already ended")
                    || lowerLore.contains("auction ended")
                    || lowerName.contains("collect auction");
            if (isPoisonPotato && !looksSold && name.equals("Buy Item Right Now")) {
                return State.CANT_AFFORD;
            }
            return State.SOLD;
        }
        if (name.equals("Buy Item Right Now")) {
            return State.BUYING;
        }
        if (name.equals("Collect Auction")) {
            if (joinedLore.contains("Someone else purchased")) {
                return State.SOLD;
            }
            if (joinedLore.contains("Click to collect") || joinedLore.contains("Click to pick up")) {
                return State.OWN_CLAIM;
            }
        }
        if (name.equals("Confirm")) {
            return State.CONFIRMING;
        }
        return current;
    }

    static int primarySlot(State state) {
        if (state == null) {
            return -1;
        }
        return switch (state) {
            case INIT, BUYING, WAITING -> BUY_SLOT;
            case CONFIRMING -> CONFIRM_SLOT;
            case OWN_CLAIM -> OWN_CLAIM_SLOT;
            case OWN_CANCEL -> GO_BACK_SLOT;
            case CANT_AFFORD, SOLD -> -1;
        };
    }

    static int secondarySlot(State state) {
        if (state == State.CONFIRMING) {
            return CONFIRM_CANCEL_SLOT;
        }
        if (state == State.OWN_CANCEL) {
            return OWN_CANCEL_SLOT;
        }
        return GO_BACK_SLOT;
    }

    static boolean secondaryCancelsOwn(State state) {
        return state == State.OWN_CANCEL;
    }

    static String buyerFromLore(List<String> lore) {
        if (lore == null) {
            return null;
        }
        for (String line : lore) {
            String v = AhSensor.after(AhSensor.plain(line).trim(), "Buyer:");
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }
}
