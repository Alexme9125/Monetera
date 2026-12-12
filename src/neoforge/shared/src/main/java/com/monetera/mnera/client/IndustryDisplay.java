package com.monetera.mnera.client;

import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.IndustryPanel;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Maps the common production controls onto the NeoForge screen canvas. */
record IndustryDisplay(ScreenCanvas canvas, boolean usePreferredScale) implements IndustryPanel.Display {
    IndustryDisplay(ScreenCanvas canvas) {
        this(canvas, false);
    }

    static EditBox reserveInput(IndustryPanel panel, Font font, int left, int top, boolean remote) {
        var field = panel.reserveBounds();
        EditBox input = new EditBox(font, left + field.x(), top + field.y(), field.w(), field.h(),
                Component.translatable("gui.mnera.industry.reserve"));
        input.setMaxLength(32);
        input.setResponder(panel::setReserveText);
        input.visible = false;
        return input;
    }

    static void syncReserve(IndustryPanel panel, EditBox input) {
        if (input == null) return;
        input.visible = panel.editingReserve();
        if (!input.visible) input.setFocused(false);
        else if (!input.getValue().equals(panel.reserveText())) input.setValue(panel.reserveText());
    }

    @Override
    public void rect(int x, int y, int width, int height, int color) {
        canvas.fill(x, y, x + width, y + height, color);
    }

    @Override
    public void text(String value, int x, int y, int width, float scale, int color) {
        if (usePreferredScale) {
            // Chart labels share a baseline. Fit the entire value inside its allocated row.
            float fit = (width - 0.01F) / Math.max(1, canvas.textWidth(value));
            canvas.drawScaledString(value, x, y, width, Math.min(scale, Math.max(.42F, fit)), color);
        } else {
            MneraTheme.drawFitString(canvas, value, x, y, width, scale, color);
        }
    }

    @Override
    public String translate(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @Override
    public String itemName(String id) {
        ItemStack stack = MneraNative.stack(id, 1);
        return stack.isEmpty() ? id : stack.getHoverName().getString();
    }

    @Override
    public void item(String id, int x, int y) {
        ItemStack stack = MneraNative.stack(id, 1);
        if (!stack.isEmpty()) canvas.drawItem(stack, x, y);
    }
}
