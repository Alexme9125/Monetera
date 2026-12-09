package com.monetera.mnera.forge.client;

import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Forge 1.20.1 physical-client UI helper wrapping {@link GuiGraphics} and {@link AbstractWidget}
 * coordinate/focus accessors.
 */
public final class ForgeUiCompat {

    private ForgeUiCompat() {
    }

    /** Returns the widget's X screen coordinate. */
    public static int getX(AbstractWidget widget) {
        return widget.getX();
    }

    /** Returns the widget's Y screen coordinate. */
    public static int getY(AbstractWidget widget) {
        return widget.getY();
    }

    /** Updates the widget's X screen coordinate. */
    public static void setX(AbstractWidget widget, int x) {
        widget.setX(x);
    }

    /** Updates the widget's Y screen coordinate. */
    public static void setY(AbstractWidget widget, int y) {
        widget.setY(y);
    }

    /** Sets focus state on an {@link EditBox}. */
    public static void setEditBoxFocused(EditBox box, boolean focused) {
        box.setFocused(focused);
    }

    /** Wraps a 1.20.1 {@link GuiGraphics} behind {@link ForgeUiGraphics}. */
    public static ForgeUiGraphics wrap(GuiGraphics guiGraphics) {
        return new GuiGraphicsUiAdapter(guiGraphics);
    }

    private static final class GuiGraphicsUiAdapter implements ForgeUiGraphics {
        private final GuiGraphics g;

        GuiGraphicsUiAdapter(GuiGraphics g) {
            this.g = g;
        }

        @Override
        public void blit(
                ResourceLocation texture,
                int x,
                int y,
                int u,
                int v,
                int width,
                int height,
                int texWidth,
                int texHeight
        ) {
            if (width <= 0 || height <= 0) {
                return;
            }
            g.blit(texture, x, y, (float) u, (float) v, width, height, texWidth, texHeight);
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argbColor) {
            g.fill(x1, y1, x2, y2, argbColor);
        }

        @Override
        public void drawString(Font font, String text, int x, int y, int color, boolean shadow) {
            g.drawString(font, text, x, y, color, shadow);
        }

        @Override
        public void drawString(Font font, Component text, int x, int y, int color, boolean shadow) {
            g.drawString(font, text, x, y, color, shadow);
        }

        @Override
        public void drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
            g.drawString(font, text, x, y, color, shadow);
        }

        @Override
        public void pushPose() {
            g.pose().pushPose();
        }

        @Override
        public void translate(float x, float y, float z) {
            g.pose().translate(x, y, z);
        }

        @Override
        public void scale(float sx, float sy, float sz) {
            g.pose().scale(sx, sy, sz);
        }

        @Override
        public void popPose() {
            g.pose().popPose();
        }

        @Override
        public void renderItem(ItemStack stack, int x, int y) {
            if (stack != null && !stack.isEmpty()) {
                g.renderItem(stack, x, y);
            }
        }

        @Override
        public void renderItemDecorations(Font font, ItemStack stack, int x, int y) {
            if (stack != null && !stack.isEmpty()) {
                g.renderItemDecorations(font, stack, x, y);
            }
        }

        @Override
        public void renderItemTooltip(Font font, ItemStack stack, int mouseX, int mouseY) {
            if (stack != null && !stack.isEmpty()) {
                g.renderTooltip(font, stack, mouseX, mouseY);
            }
        }

        @Override
        public void renderTooltip(Font font, Component text, int mouseX, int mouseY) {
            if (text != null) {
                g.renderTooltip(font, text, mouseX, mouseY);
            }
        }

        @Override
        public void renderComponentTooltip(Font font, List<Component> lines, int mouseX, int mouseY) {
            if (lines != null && !lines.isEmpty()) {
                g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
            }
        }

        @Override
        public void renderFormattedTooltip(
                Font font, List<? extends FormattedCharSequence> lines, int mouseX, int mouseY
        ) {
            if (lines != null && !lines.isEmpty()) {
                g.renderTooltip(font, lines, mouseX, mouseY);
            }
        }
    }
}
