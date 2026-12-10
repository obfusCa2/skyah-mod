package net.skyah.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class StepButton extends Button.Plain {
    private final Runnable back;

    StepButton(int x, int y, int w, int h, Component label, OnPress press, Runnable back) {
        super(x, y, w, h, label, press, DEFAULT_NARRATION);
        this.back = back;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == InputConstants.MOUSE_BUTTON_RIGHT && back != null && this.active && this.visible && this.isMouseOver(e.x(), e.y())) {
            this.playDownSound(Minecraft.getInstance().getSoundManager());
            back.run();
            return true;
        }
        return super.mouseClicked(e, doubleClick);
    }
}
