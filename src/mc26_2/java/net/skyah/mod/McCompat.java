package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class McCompat {
    private McCompat() {
    }

    @FunctionalInterface
    interface ScreenDraw {
        void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY);
    }

    @FunctionalInterface
    interface SimpleScreenDraw {
        void draw(Screen screen, GuiGraphicsExtractor g);
    }

    static void systemMessage(Minecraft mc, Component message, boolean overlay) {
        mc.gui.chatListener().handleSystemMessage(message, overlay);
    }

    static Screen screen(Minecraft mc) {
        return mc.gui.screen();
    }

    static boolean titlesReady(Minecraft mc) {
        return mc.gui != null && mc.gui.hud != null;
    }

    static void setTitleTimes(Minecraft mc, int fadeIn, int stay, int fadeOut) {
        mc.gui.hud.setTimes(fadeIn, stay, fadeOut);
    }

    static void setTitle(Minecraft mc, Component title) {
        mc.gui.hud.setTitle(title);
    }

    static void setSubtitle(Minecraft mc, Component subtitle) {
        mc.gui.hud.setSubtitle(subtitle);
    }

    static void afterScreenDraw(Screen screen, ScreenDraw draw) {
        ScreenEvents.afterForeground(screen).register(
                (s, g, mouseX, mouseY, delta) -> draw.draw(s, g, mouseX, mouseY));
    }

    static void afterScreenDraw(Screen screen, SimpleScreenDraw draw) {
        ScreenEvents.afterForeground(screen).register(
                (s, g, mouseX, mouseY, delta) -> draw.draw(s, g));
    }

    static boolean isMouseButtonDown(Minecraft mc, int button) {
        if (mc == null || mc.getWindow() == null || !mc.isWindowActive() || button < 0) {
            return false;
        }
        return GLFW.glfwGetMouseButton(mc.getWindow().handle(), button) == GLFW.GLFW_PRESS;
    }

    static boolean isRightMouseDown(Minecraft mc) {
        return isMouseButtonDown(mc, GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    }

    static int guiScale(Minecraft mc) {
        return mc.getWindow() == null ? 0 : mc.getWindow().getGuiScale();
    }

    static void pushScale(GuiGraphicsExtractor g, float s) {
        g.pose().pushMatrix();
        g.pose().scale(s, s);
    }

    static void popScale(GuiGraphicsExtractor g) {
        g.pose().popMatrix();
    }

    static boolean isDown(Minecraft mc, InputConstants.Key key) {
        if (key == null || key.getValue() < 0) {
            return false;
        }
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(mc.getWindow().handle(), key.getValue()) == GLFW.GLFW_PRESS;
        }
        return key.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(mc.getWindow(), key.getValue());
    }

    static List<String> lore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        List<String> out = new ArrayList<>();
        if (lore != null) {
            for (Component line : lore.lines()) {
                out.add(line.getString());
            }
        }
        return out;
    }

    static List<Component> loreComponents(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        ItemLore lore = stack.get(DataComponents.LORE);
        return lore == null ? List.of() : lore.lines();
    }

    static List<String> loreUnobfuscated(ItemStack stack) {
        List<Component> lines = loreComponents(stack);
        if (lines.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(lines.size());
        for (Component line : lines) {
            StringBuilder sb = new StringBuilder();
            line.visit((style, text) -> {
                if (!style.isObfuscated()) {
                    sb.append(text);
                }
                return java.util.Optional.empty();
            }, net.minecraft.network.chat.Style.EMPTY);
            out.add(sb.toString());
        }
        return out;
    }

    static String skyblockId(ItemStack stack) {
        return customString(stack, "id");
    }

    static String skyblockUuid(ItemStack stack) {
        return customString(stack, "uuid");
    }

    private static String customString(ItemStack stack, String key) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) {
            return null;
        }
        String value = data.copyTag().getStringOr(key, "");
        return value.isEmpty() ? null : value;
    }

    static String serverAddress(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        return server == null ? null : server.ip;
    }

    static boolean isCtrlDown(Minecraft mc) {
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_LCONTROL)
                || InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_RCONTROL);
    }

    static boolean isShiftDown(Minecraft mc) {
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(mc.getWindow(), InputConstants.KEY_RSHIFT);
    }

    static void clickSlot(Minecraft mc, int containerId, int slotId) {
        if (mc != null && mc.gameMode != null && mc.player != null) {
            mc.gameMode.handleContainerInput(containerId, slotId, 0, ContainerInput.PICKUP, mc.player);
        }
    }

    static void drawItem(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        if (stack != null && !stack.isEmpty()) {
            g.item(stack, x, y);
        }
    }

    static String petInfo(ItemStack stack) {
        return customString(stack, "petInfo");
    }

    static Map<String, Integer> enchantments(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) {
            return Collections.emptyMap();
        }
        CompoundTag root = data.copyTag();
        CompoundTag extra = root.getCompound("ExtraAttributes").orElse(root);
        CompoundTag ench = extra.getCompoundOrEmpty("enchantments");
        if (ench.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Integer> out = new HashMap<>();
        for (String key : ench.keySet()) {
            int lvl = ench.getIntOr(key, 0);
            if (lvl > 0) {
                out.put(key, lvl);
            }
        }
        return out;
    }

    static double mouseGuiX(Minecraft mc) {
        if (mc == null || mc.mouseHandler == null || mc.getWindow() == null || mc.getWindow().getScreenWidth() <= 0) {
            return -1;
        }
        return mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
    }

    static double mouseGuiY(Minecraft mc) {
        if (mc == null || mc.mouseHandler == null || mc.getWindow() == null || mc.getWindow().getScreenHeight() <= 0) {
            return -1;
        }
        return mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
    }

    private static volatile java.lang.reflect.Field containerLeftPos;
    private static volatile java.lang.reflect.Field containerTopPos;
    private static volatile boolean containerPosFailed;

    static int[] containerOrigin(AbstractContainerScreen<?> screen) {
        if (screen != null && !containerPosFailed) {
            try {
                if (containerLeftPos == null) {
                    java.lang.reflect.Field lf = AbstractContainerScreen.class.getDeclaredField("leftPos");
                    lf.setAccessible(true);
                    java.lang.reflect.Field tf = AbstractContainerScreen.class.getDeclaredField("topPos");
                    tf.setAccessible(true);
                    containerLeftPos = lf;
                    containerTopPos = tf;
                }
                return new int[] {containerLeftPos.getInt(screen), containerTopPos.getInt(screen)};
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                containerPosFailed = true;
            }
        }
        int imageW = 176;
        int imageH = 166;
        if (screen instanceof ContainerScreen cs) {
            int rows = Math.max(1, cs.getMenu().getContainer().getContainerSize() / 9);
            imageH = 114 + rows * 18;
        }
        int left = screen == null ? 0 : (screen.width - imageW) / 2;
        int top = screen == null ? 0 : (screen.height - imageH) / 2;
        return new int[] {left, top};
    }

    static Slot slotAt(AbstractContainerScreen<?> screen, double mx, double my) {
        if (screen == null || screen.getMenu() == null) {
            return null;
        }
        int[] origin = containerOrigin(screen);
        int left = origin[0];
        int top = origin[1];
        for (Slot s : screen.getMenu().slots) {
            if (!s.isActive()) {
                continue;
            }
            int sx = left + s.x;
            int sy = top + s.y;
            if (mx >= sx - 1 && mx < sx + 17 && my >= sy - 1 && my < sy + 17) {
                return s;
            }
        }
        return null;
    }

    @FunctionalInterface
    interface ScreenOverlayDraw {
        void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY);
    }

    static void afterScreenExtract(Screen screen, ScreenOverlayDraw draw) {
        ScreenEvents.afterExtract(screen).register((s, g, mouseX, mouseY, delta) -> draw.draw(s, g, mouseX, mouseY));
    }

    private static volatile java.lang.reflect.Field signMessages;
    private static volatile java.lang.reflect.Field signField;

    static boolean isSignInput(Screen screen) {
        return screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
    }

    private static java.lang.reflect.Field signFieldOf(String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen.class
                .getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static List<String> signLines(Screen screen) {
        if (!isSignInput(screen)) {
            return null;
        }
        try {
            if (signMessages == null) {
                signMessages = signFieldOf("messages");
            }
            String[] lines = (String[]) signMessages.get(screen);
            if (lines == null) {
                return null;
            }
            List<String> out = new ArrayList<>(lines.length);
            for (String l : lines) {
                out.add(l == null ? "" : l);
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    static boolean signFill(Screen screen, String text) {
        if (!isSignInput(screen)) {
            return false;
        }
        try {
            if (signField == null) {
                signField = signFieldOf("signField");
            }
            net.minecraft.client.gui.font.TextFieldHelper field =
                    (net.minecraft.client.gui.font.TextFieldHelper) signField.get(screen);
            if (field == null) {
                return false;
            }
            field.selectAll();
            field.insertText(text);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    static void signConfirm(Screen screen) {
        screen.onClose();
    }
}
