package com.monetera.mnera.forge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Forge 1.19.2 {@link AbstractContainerScreen} bridge exposing version-neutral
 * {@link ForgeUiGraphics} hooks to all shared Monetera container screens.
 */
public abstract class ForgeContainerScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> {

    private PoseStack activeRenderPose;

    protected ForgeContainerScreen(M menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected final void renderBg(PoseStack poseStack, float partialTick, int mouseX, int mouseY) {
        renderBgUi(ForgeUiCompat.wrap(poseStack, this), partialTick, mouseX, mouseY);
    }

    @Override
    protected final void renderLabels(PoseStack poseStack, int mouseX, int mouseY) {
        renderLabelsUi(ForgeUiCompat.wrap(poseStack, this), mouseX, mouseY);
    }

    @Override
    public final void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        this.activeRenderPose = poseStack;
        try {
            renderBackground(poseStack);
            super.render(poseStack, mouseX, mouseY, partialTick);
            renderOverlayUi(ForgeUiCompat.wrap(poseStack, this), mouseX, mouseY, partialTick);
        } finally {
            this.activeRenderPose = null;
        }
    }

    /** Returns localized tooltip lines for {@code stack}. */
    protected final List<Component> itemTooltipLines(ItemStack stack) {
        return this.getTooltipFromItem(stack);
    }

    /** Renders the vanilla hovered inventory slot tooltip. */
    protected final void renderSlotTooltip(ForgeUiGraphics g, int mouseX, int mouseY) {
        if (this.activeRenderPose != null) {
            this.renderTooltip(this.activeRenderPose, mouseX, mouseY);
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

    void renderItem1192(ItemStack stack, int x, int y) {
        this.itemRenderer.renderAndDecorateItem(stack, x, y);
    }

    void renderItemDecorations1192(Font font, ItemStack stack, int x, int y) {
        this.itemRenderer.renderGuiItemDecorations(font, stack, x, y);
    }

    void renderItemTooltip1192(PoseStack poseStack, ItemStack stack, int mouseX, int mouseY) {
        this.renderTooltip(poseStack, stack, mouseX, mouseY);
    }

    void renderSingleTooltip1192(PoseStack poseStack, Component text, int mouseX, int mouseY) {
        this.renderTooltip(poseStack, text, mouseX, mouseY);
    }

    void renderComponentTooltip1192(PoseStack poseStack, List<Component> lines, int mouseX, int mouseY) {
        this.renderComponentTooltip(poseStack, lines, mouseX, mouseY);
    }

    void renderFormattedTooltip1192(
            PoseStack poseStack, List<? extends FormattedCharSequence> lines, int mouseX, int mouseY
    ) {
        this.renderTooltip(poseStack, lines, mouseX, mouseY);
    }
}
