package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class SkyAhToolsScreen extends SkyAhScreen {
    private boolean capturingGraphKey;

    public SkyAhToolsScreen(Screen parent) {
        super("Tools", parent);
    }

    @Override
    protected void build() {
        SkyAhConfig cfg = cfg();
        capturingGraphKey = false;
        List<String> others = otherUtilityMods();
        String noteText = others.isEmpty()
                ? "Press the Price graph key while hovering any Bazaar or AH item."
                : "Detected: " + String.join(", ", others)
                + ". Keep duplicate tooltips off if you already use theirs. Press the Price graph key on any AH/Bazaar item.";
        Component note = Component.literal(noteText).withStyle(ChatFormatting.GRAY);
        MenuLayout.Tools lay = MenuLayout.tools(this.height, lines(note, W));
        int[] r = lay.rows();

        step(X, r[0], half(), () -> buyOverlayLabel(cfg),
                "Click-anywhere overlay for BIN purchases. Off = vanilla AH, Bed only = Pre-API / red-bed flips with live countdown (+ Confirm), All BINs = all BIN buys & Claim. Never opens when listing your own auction.",
                () -> cycleBuyOverlay(cfg, 1), () -> cycleBuyOverlay(cfg, -1));
        toggle(right(), r[0], half(), "AH relist panel",
                "Shows your buy price, target sell, AH fee and net profit for tracked flips in Create BIN Auction, and SkyAH Est + Comps for upgraded items. Movable under Panels.",
                () -> cfg.isPanelShown(PanelLayout.RELIST), v -> cfg.setPanelShown(PanelLayout.RELIST, v));

        toggle(X, r[1], half(), "Undercut check",
                "Marks active BIN listings in Manage Auctions and open orders in Your Bazaar Orders green (top) or red (undercut/outbid) with live price differences.",
                () -> cfg.undercutCheck, v -> cfg.undercutCheck = v);
        toggle(right(), r[1], half(), "Price tooltips",
                "Shows Bazaar Buy/Sell/Stack prices and AH Base LBIN / 24h median from api.skyah.net in item tooltips without duplicating Item value.",
                () -> cfg.priceTooltips, v -> cfg.priceTooltips = v);

        button(X, r[2], half(), graphKeyLabel(),
                "Press while hovering any Bazaar or AH item to open its price history chart. Click to bind, left click cancels, ESC removes it.",
                b -> {
                    capturingGraphKey = true;
                    b.setMessage(graphKeyLabel());
                });
        toggle(right(), r[2], half(), "Session HUD",
                "Opt-in (off by default). Compact HUD bar with session buys, estimated profit, key timer and purse. Synced with Panels.",
                () -> cfg.isPanelShown(PanelLayout.SESSION), v -> cfg.setPanelShown(PanelLayout.SESSION, v));

        para(X, lay.note(), W, note);
        button(X, lay.last(), half(), "Recent buys...",
                "View your last tracked AH purchases, original deal target sell prices, live LBINs and copy sell prices. Same as /skyah buys.",
                b -> open(new SkyAhBuysScreen(this)));
        button(right(), lay.last(), half(), "Back", null, b -> onClose());
    }

    private static List<String> otherUtilityMods() {
        FabricLoader loader = FabricLoader.getInstance();
        List<String> found = new ArrayList<>();
        String[][] known = {
                {"skyhanni", "SkyHanni"},
                {"skyblocker", "Skyblocker"},
                {"firmament", "Firmament"}
        };
        for (String[] pair : known) {
            if (loader.isModLoaded(pair[0])) {
                found.add(pair[1]);
            }
        }
        return found;
    }

    private static final String[] BUY_OVERLAY_MODES = {"off", "bed", "all"};

    private static Component buyOverlayLabel(SkyAhConfig cfg) {
        String mode = cfg.effectiveBuyOverlayMode();
        String txt = switch (mode) {
            case "bed" -> "Bed only";
            case "all" -> "All BINs";
            default -> "Off";
        };
        ChatFormatting col = switch (mode) {
            case "bed" -> ChatFormatting.GOLD;
            case "all" -> ChatFormatting.GREEN;
            default -> ChatFormatting.RED;
        };
        return Component.literal("Buy overlay: ").append(Component.literal(txt).withStyle(col));
    }

    private static void cycleBuyOverlay(SkyAhConfig cfg, int delta) {
        String cur = cfg.effectiveBuyOverlayMode();
        int idx = 0;
        for (int i = 0; i < BUY_OVERLAY_MODES.length; i++) {
            if (BUY_OVERLAY_MODES[i].equals(cur)) {
                idx = i;
                break;
            }
        }
        int next = Math.floorMod(idx + delta, BUY_OVERLAY_MODES.length);
        cfg.setBuyOverlayMode(BUY_OVERLAY_MODES[next]);
    }

    private Component graphKeyLabel() {
        if (capturingGraphKey) {
            return Component.literal("> Press a key <").withStyle(ChatFormatting.YELLOW);
        }
        KeyMapping key = SkyAhMod.GRAPH_KEY;
        if (key == null || key.isUnbound()) {
            return valued("Price graph", "off");
        }
        return Component.literal("Price graph: ").append(
                key.getTranslatedKeyMessage().copy().withStyle(ChatFormatting.GREEN));
    }

    private void setGraphKey(InputConstants.Key key) {
        capturingGraphKey = false;
        if (key != null && SkyAhMod.GRAPH_KEY != null) {
            SkyAhMod.GRAPH_KEY.setKey(key);
            KeyMapping.resetMapping();
            this.minecraft.options.save();
            SkyAhLog.add("price graph key: " + SkyAhMod.GRAPH_KEY.saveString());
        }
        this.rebuildWidgets();
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (capturingGraphKey) {
            setGraphKey(e.key() == InputConstants.KEY_ESCAPE ? InputConstants.UNKNOWN : InputConstants.getKey(e));
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (capturingGraphKey) {
            setGraphKey(e.button() == InputConstants.MOUSE_BUTTON_LEFT ? null : InputConstants.Type.MOUSE.getOrCreate(e.button()));
            return true;
        }
        return super.mouseClicked(e, doubleClick);
    }
}
