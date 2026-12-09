package com.monetera.mnera.forge.client;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Version-neutral 2D UI drawing surface bridging Forge 1.19.2 ({@code PoseStack} / {@code GuiComponent})
 * and Forge 1.20.1 ({@code GuiGraphics}).
 */
public interface ForgeUiGraphics {

    /** Draws a textured rectangle from a 256x256 texture atlas. */
    default void blit(ResourceLocation texture, int x, int y, int u, int v, int width, int height) {
        blit(texture, x, y, u, v, width, height, 256, 256);
    }

    /** Draws a textured rectangle from a texture atlas with explicit dimensions. */
    void blit(ResourceLocation texture, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight);

    /** Fills a solid or translucent rectangle {@code [x1, y1) .. [x2, y2)} with an ARGB color. */
    void fill(int x1, int y1, int x2, int y2, int argbColor);

    /** Draws a plain string at {@code (x, y)} with optional drop shadow. */
    void drawString(Font font, String text, int x, int y, int color, boolean shadow);

    /** Draws a {@link Component} at {@code (x, y)} with optional drop shadow. */
    void drawString(Font font, Component text, int x, int y, int color, boolean shadow);

    /** Draws a {@link FormattedCharSequence} at {@code (x, y)} with optional drop shadow. */
    void drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow);

    /** Pushes the current transformation matrix stack. */
    void pushPose();

    /** Translates the current transformation matrix. */
    void translate(float x, float y, float z);

    /** Scales the current transformation matrix. */
    void scale(float sx, float sy, float sz);

    /** Pops the current transformation matrix stack. */
    void popPose();

    /** Renders an {@link ItemStack} icon at screen coordinates {@code (x, y)}. */
    void renderItem(ItemStack stack, int x, int y);

    /** Renders count/durability decorations for an {@link ItemStack} at screen coordinates {@code (x, y)}. */
    void renderItemDecorations(Font font, ItemStack stack, int x, int y);

    /** Renders an {@link ItemStack}'s full item tooltip at {@code (mouseX, mouseY)}. */
    void renderItemTooltip(Font font, ItemStack stack, int mouseX, int mouseY);

    /** Renders a single-line tooltip at {@code (mouseX, mouseY)}. */
    void renderTooltip(Font font, Component text, int mouseX, int mouseY);

    /** Renders a multi-line {@link Component} tooltip at {@code (mouseX, mouseY)}. */
    void renderComponentTooltip(Font font, List<Component> lines, int mouseX, int mouseY);

    /** Renders a multi-line {@link FormattedCharSequence} tooltip at {@code (mouseX, mouseY)}. */
    void renderFormattedTooltip(Font font, List<? extends FormattedCharSequence> lines, int mouseX, int mouseY);
}
