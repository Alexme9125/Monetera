package com.monetera.mnera.forge.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Forge 1.20.1 base button bridging {@link Button#renderWidget(GuiGraphics, int, int, float)} to
 * {@link ForgeUiGraphics}.
 */
public abstract class ForgeCompatButton extends Button {

    protected ForgeCompatButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    /** Returns the button's current X coordinate. */
    public final int widgetX() {
        return this.getX();
    }

    /** Returns the button's current Y coordinate. */
    public final int widgetY() {
        return this.getY();
    }

    /** Updates the button's X coordinate. */
    public final void setWidgetX(int x) {
        this.setX(x);
    }

    /** Updates the button's Y coordinate. */
    public final void setWidgetY(int y) {
        this.setY(y);
    }

    @Override
    protected final void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        renderStyled(ForgeUiCompat.wrap(guiGraphics), mouseX, mouseY, partialTick);
    }

    protected abstract void renderStyled(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick);
}
