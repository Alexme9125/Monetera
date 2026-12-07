package com.monetera.mnera.forge.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Forge 1.20.1 {@link AbstractContainerScreen} bridge exposing version-neutral
 * {@link ForgeUiGraphics} hooks to all shared Monetera container screens.
 */
public abstract class ForgeContainerScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> {

    private GuiGraphics activeRenderGraphics;

    protected ForgeContainerScreen(M menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected final void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        renderBgUi(ForgeUiCompat.wrap(guiGraphics), partialTick, mouseX, mouseY);
    }

    @Override
    protected final void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        renderLabelsUi(ForgeUiCompat.wrap(guiGraphics), mouseX, mouseY);
    }

    @Override
    public final void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.activeRenderGraphics = guiGraphics;
        try {
            renderBackground(guiGraphics);
            super.render(guiGraphics, mouseX, mouseY, partialTick);
            renderOverlayUi(ForgeUiCompat.wrap(guiGraphics), mouseX, mouseY, partialTick);
        } finally {
            this.activeRenderGraphics = null;
        }
    }

    /** Returns localized tooltip lines for {@code stack}. */
    protected final List<Component> itemTooltipLines(ItemStack stack) {
        return Screen.getTooltipFromItem(this.minecraft, stack);
    }

    /** Renders the vanilla hovered inventory slot tooltip. */
    protected final void renderSlotTooltip(ForgeUiGraphics g, int mouseX, int mouseY) {
        if (this.activeRenderGraphics != null) {
            this.renderTooltip(this.activeRenderGraphics, mouseX, mouseY);
        }
    }

    protected abstract void renderBgUi(ForgeUiGraphics g, float partialTick, int mouseX, int mouseY);

    protected void renderLabelsUi(ForgeUiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, 0x404040, false);
        g.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0x404040, false);
    }

    protected void renderOverlayUi(ForgeUiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderSlotTooltip(g, mouseX, mouseY);
    }
}
