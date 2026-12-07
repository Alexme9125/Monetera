package com.monetera.mnera.forge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Forge 1.19.2 base button bridging {@link Button#renderButton(PoseStack, int, int, float)} to
 * {@link ForgeUiGraphics}.
 */
public abstract class ForgeCompatButton extends Button {

    protected ForgeCompatButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress);
    }

    /** Returns the button's current X coordinate. */
    public final int widgetX() {
        return this.x;
    }

    /** Returns the button's current Y coordinate. */
    public final int widgetY() {
        return this.y;
    }

    /** Updates the button's X coordinate. */
    public final void setWidgetX(int x) {
        this.x = x;
    }

    /** Updates the button's Y coordinate. */
    public final void setWidgetY(int y) {
        this.y = y;
    }

    @Override
    public final void renderButton(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        renderStyled(ForgeUiCompat.wrap(poseStack), mouseX, mouseY, partialTick);
    }

    protected abstract void renderStyled(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick);
}
