package net.skyah.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** In-game report dialog for an opened deal or AH item. Works for both keyed and
 *  free-mode connections over the active WebSocket without closing the auction menu. */
public class SkyAhReportScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BG = 0xE812151C;
    private static final int BORDER = 0xFF475264;
    private static final int GOLD = 0xFFFFAA00;

    private final Screen parent;
    private final AbstractContainerMenu parentMenu;
    private final String eaId;
    private final String itemName;
    private final Flip flip;

    private ModReportLogic.Reason selected = ModReportLogic.Reason.TOO_HIGH;
    private String noteText = "";
    private EditBox noteBox;
    private Button sendButton;
    private String status = "";
    private ChatFormatting statusColor = ChatFormatting.GRAY;
    private boolean sending = false;
    private boolean sentOk = false;

    private int cardX, cardY, cardW, cardH;

    public SkyAhReportScreen(Screen parent, AbstractContainerMenu parentMenu,
                             String eaId, String itemName, Flip flip) {
        super(Component.literal("Report item"));
        this.parent = parent;
        this.parentMenu = parentMenu;
        this.eaId = eaId == null ? "" : eaId;
        this.itemName = (itemName == null || itemName.isBlank()) ? this.eaId : AhSensor.plain(itemName).trim();
        this.flip = flip;
    }

    @Override
    protected void init() {
        int h = MenuLayout.buttonH(this.height);
        int gap = h + 4;
        cardW = Math.min(310, this.width - 24);
        cardH = Math.min(224, this.height - 16);
        cardX = (this.width - cardW) / 2;
        cardY = (this.height - cardH) / 2;

        int pad = 10;
        int innerW = cardW - pad * 2;
        int half = (innerW - 4) / 2;
        int x = cardX + pad;
        int y = cardY + 38;

        ModReportLogic.Reason[] reasons = ModReportLogic.Reason.values();
        for (int i = 0; i < reasons.length; i++) {
            ModReportLogic.Reason r = reasons[i];
            int bx = (i == 4) ? x : (i % 2 == 0 ? x : x + half + 4);
            int bw = (i == 4) ? innerW : half;
            int by = y + (i / 2) * gap;
            boolean picked = r == selected;
            Component label = picked
                    ? Component.literal("> " + r.label).withStyle(ChatFormatting.YELLOW)
                    : Component.literal(r.label);
            addRenderableWidget(Button.builder(label, b -> {
                selected = r;
                rebuildWidgets();
            }).bounds(bx, by, bw, h).build());
        }

        int noteY = y + 3 * gap + 4;
        noteBox = new EditBox(this.font, x, noteY, innerW, h, Component.literal("Optional note"));
        noteBox.setMaxLength(ModReportLogic.MAX_DETAILS);
        noteBox.setValue(noteText);
        noteBox.setHint(Component.literal("Optional note (max 300 chars)").withStyle(ChatFormatting.DARK_GRAY));
        noteBox.setResponder(v -> noteText = v);
        addRenderableWidget(noteBox);

        int btnY = cardY + cardH - pad - h;
        sendButton = addRenderableWidget(Button.builder(
                Component.literal(sentOk ? "Sent" : (sending ? "Sending..." : "Send report"))
                        .withStyle(sentOk ? ChatFormatting.GREEN : ChatFormatting.WHITE),
                b -> submit()).bounds(x, btnY, half, h).build());
        sendButton.active = !sending && !sentOk && ModReportLogic.cleanEaId(eaId) != null;

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(x + half + 4, btnY, half, h).build());

        ModReportLogic.setAckListener(ack -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return;
            }
            mc.execute(() -> {
                if (McCompat.screen(mc) != this) {
                    return;
                }
                sending = false;
                sentOk = ack.ok();
                status = ack.message();
                statusColor = ack.ok() ? ChatFormatting.GREEN
                        : ("duplicate".equals(ack.code()) ? ChatFormatting.YELLOW : ChatFormatting.RED);
                rebuildWidgets();
            });
        });
    }

    private void submit() {
        if (sending || sentOk) {
            return;
        }
        String aid = flip != null ? flip.auctionId : null;
        long now = System.currentTimeMillis();
        if (ModReportLogic.onCooldown(eaId, aid, now)) {
            status = "You already reported this item recently.";
            statusColor = ChatFormatting.YELLOW;
            return;
        }
        FlipsSocket socket = SkyAhMod.SOCKET;
        if (socket == null || !socket.isOpen()) {
            status = "Not connected to SkyAH. Wait a moment and try again.";
            statusColor = ChatFormatting.RED;
            return;
        }
        String frame = ModReportLogic.buildFrame(eaId, itemName, flip, selected, noteText, SkyAhMod.VERSION);
        if (frame == null) {
            status = "Item ID could not be read.";
            statusColor = ChatFormatting.RED;
            return;
        }
        if (socket.send(frame)) {
            ModReportLogic.markSent(eaId, aid, now);
            sending = true;
            status = "Sending report...";
            statusColor = ChatFormatting.YELLOW;
            SkyAhLog.add("report sent: " + eaId + " (" + selected.wire + ")");
            rebuildWidgets();
        } else {
            status = "Send failed (offline).";
            statusColor = ChatFormatting.RED;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, 0x88000000);
        g.fill(cardX, cardY, cardX + cardW, cardY + cardH, BG);
        frame(g, cardX, cardY, cardX + cardW, cardY + cardH, GOLD);

        int x = cardX + 10;
        int maxW = cardW - 20;
        String header = "Report: " + itemName;
        if (this.font.width(header) > maxW) {
            header = this.font.plainSubstrByWidth(header, Math.max(10, maxW - 10)) + "...";
        }
        g.text(this.font, Component.literal(header).withStyle(ChatFormatting.GOLD), x, cardY + 10, WHITE);

        String sub = eaId;
        if (flip != null && flip.price > 0L) {
            sub += " | Buy " + FlipChat.fmt(flip.price);
            if (flip.targetSellPrice != null && flip.targetSellPrice > 0L) {
                sub += " -> " + FlipChat.fmt(flip.targetSellPrice);
            }
        }
        if (this.font.width(sub) > maxW) {
            sub = this.font.plainSubstrByWidth(sub, Math.max(10, maxW - 10)) + "...";
        }
        g.text(this.font, Component.literal(sub).withStyle(ChatFormatting.GRAY), x, cardY + 22, WHITE);

        super.extractRenderState(g, mouseX, mouseY, delta);

        if (!status.isEmpty()) {
            int sy = cardY + cardH - MenuLayout.buttonH(this.height) - 24;
            String s = this.font.width(status) > maxW
                    ? this.font.plainSubstrByWidth(status, Math.max(10, maxW - 10)) + "..."
                    : status;
            g.text(this.font, Component.literal(s).withStyle(statusColor), x, sy, WHITE);
        }
    }

    @Override
    public void removed() {
        ModReportLogic.setAckListener(null);
        super.removed();
    }

    @Override
    public void onClose() {
        ModReportLogic.setAckListener(null);
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && parent != null
                && (parentMenu == null || (mc.player != null && mc.player.containerMenu == parentMenu))) {
            mc.setScreenAndShow(parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void frame(GuiGraphicsExtractor g, int l, int t, int r, int b, int col) {
        g.fill(l, t, r, t + 1, col);
        g.fill(l, b - 1, r, b, col);
        g.fill(l, t, l + 1, b, col);
        g.fill(r - 1, t, r, b, col);
    }
}
