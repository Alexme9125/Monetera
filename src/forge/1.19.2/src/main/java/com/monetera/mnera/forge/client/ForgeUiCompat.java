package com.monetera.mnera.forge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * Forge 1.19.2 physical-client UI helper wrapping {@link PoseStack} / {@link GuiComponent}
 * and {@link AbstractWidget} coordinate/focus accessors.
 */
public final class ForgeUiCompat {

    private ForgeUiCompat() {
    }

    /** Returns the widget's X screen coordinate. */
    public static int getX(AbstractWidget widget) {
        return widget.x;
    }

    /** Returns the widget's Y screen coordinate. */
    public static int getY(AbstractWidget widget) {
        return widget.y;
    }

    /** Updates the widget's X screen coordinate. */
    public static void setX(AbstractWidget widget, int x) {
        widget.x = x;
    }

    /** Updates the widget's Y screen coordinate. */
    public static void setY(AbstractWidget widget, int y) {
        widget.y = y;
    }

    /** Sets focus state on an {@link EditBox}. */
    public static void setEditBoxFocused(EditBox box, boolean focused) {
        box.setFocus(focused);
    }

    /** Wraps a 1.19.2 {@link PoseStack} for widget rendering (blit/fill/text/pose). */
    public static ForgeUiGraphics wrap(PoseStack poseStack) {
        return new PoseStackUiGraphics(poseStack, null);
    }

    /** Wraps a 1.19.2 {@link PoseStack} with screen item/tooltip callbacks. */
    static ForgeUiGraphics wrap(PoseStack poseStack, ForgeContainerScreen<?> screen) {
        return new PoseStackUiGraphics(poseStack, screen);
    }

    private static final class PoseStackUiGraphics implements ForgeUiGraphics {
        private final PoseStack poseStack;
        private final ForgeContainerScreen<?> screen;

        PoseStackUiGraphics(PoseStack poseStack, ForgeContainerScreen<?> screen) {
            this.poseStack = poseStack;
            this.screen = screen;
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
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.setShaderTexture(0, texture);
            GuiComponent.blit(poseStack, x, y, 0, (float) u, (float) v, width, height, texWidth, texHeight);
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argbColor) {
            GuiComponent.fill(poseStack, x1, y1, x2, y2, argbColor);
        }

        @Override
        public void drawString(Font font, String text, int x, int y, int color, boolean shadow) {
            if (shadow) {
                font.drawShadow(poseStack, text, x, y, color);
            } else {
                font.draw(poseStack, text, x, y, color);
            }
        }

        @Override
        public void drawString(Font font, Component text, int x, int y, int color, boolean shadow) {
            if (shadow) {
                font.drawShadow(poseStack, text, x, y, color);
            } else {
                font.draw(poseStack, text, x, y, color);
            }
        }

        @Override
        public void drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
            if (shadow) {
                font.drawShadow(poseStack, text, x, y, color);
            } else {
                font.draw(poseStack, text, x, y, color);
            }
        }

        @Override
        public void pushPose() {
            poseStack.pushPose();
        }

        @Override
        public void translate(float x, float y, float z) {
            poseStack.translate(x, y, z);
        }

        @Override
        public void scale(float sx, float sy, float sz) {
            poseStack.scale(sx, sy, sz);
        }

        @Override
        public void popPose() {
            poseStack.popPose();
        }

        @Override
        public void renderItem(ItemStack stack, int x, int y) {
            if (screen != null && stack != null && !stack.isEmpty()) {
                screen.renderItem1192(stack, x, y);
            }
        }

        @Override
        public void renderItemDecorations(Font font, ItemStack stack, int x, int y) {
            if (screen != null && stack != null && !stack.isEmpty()) {
                screen.renderItemDecorations1192(font, stack, x, y);
            }
        }

        @Override
        public void renderItemTooltip(Font font, ItemStack stack, int mouseX, int mouseY) {
            if (screen != null && stack != null && !stack.isEmpty()) {
                screen.renderItemTooltip1192(poseStack, stack, mouseX, mouseY);
            }
        }

        @Override
        public void renderTooltip(Font font, Component text, int mouseX, int mouseY) {
            if (screen != null && text != null) {
                screen.renderSingleTooltip1192(poseStack, text, mouseX, mouseY);
            }
        }

        @Override
        public void renderComponentTooltip(Font font, List<Component> lines, int mouseX, int mouseY) {
            if (screen != null && lines != null && !lines.isEmpty()) {
                screen.renderComponentTooltip1192(poseStack, lines, mouseX, mouseY);
            }
        }

        @Override
        public void renderFormattedTooltip(
                Font font, List<? extends FormattedCharSequence> lines, int mouseX, int mouseY
        ) {
            if (screen != null && lines != null && !lines.isEmpty()) {
                screen.renderFormattedTooltip1192(poseStack, lines, mouseX, mouseY);
            }
        }
    }
}
