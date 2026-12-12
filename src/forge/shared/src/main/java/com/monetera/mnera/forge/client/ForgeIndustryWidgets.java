package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.client.MneraUiWidgets.ButtonTheme;
import com.monetera.mnera.forge.client.MneraUiWidgets.CompactButton;
import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.IndustryPanel;
import com.monetera.mnera.village.IndustryPanel.Action;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Adapts the shared village industry panel to Forge's background, label and item layers. */
final class ForgeIndustryWidgets {
    private record Label(String value, int x, int y, int width, float scale, int color) {}
    private record Icon(ItemStack stack, int x, int y) {}

    private final IndustryPanel panel = new IndustryPanel();
    private final EnumMap<Action, CompactButton> buttons = new EnumMap<>(Action.class);
    private final List<Label> labels = new ArrayList<>();
    private final List<Icon> icons = new ArrayList<>();
    private final boolean remote;
    private int left;
    private int top;
    private boolean visible;
    private EditBox reserveInput;

    ForgeIndustryWidgets(boolean remote) {
        this.remote = remote;
    }

    void layout(int x, int y, int width, int height) {
        panel.layout(remote, x, y, width, height);
    }

    void init(int left, int top, Font font, Consumer<AbstractWidget> add, Consumer<String> send) {
        this.left = left;
        this.top = top;
        buttons.clear();
        for (Action action : Action.values()) {
            IndustryPanel.Bounds b = panel.bounds(action);
            ButtonTheme theme = switch (action) {
                case APPLY -> remote ? ButtonTheme.PDA_PRIMARY : ButtonTheme.HUB_PRIMARY;
                case STOP -> remote ? ButtonTheme.PDA_DANGER : ButtonTheme.HUB_DANGER;
                default -> remote ? ButtonTheme.PDA_ACTION : ButtonTheme.HUB_ACTION;
            };
            CompactButton button = new CompactButton(left + b.x(), top + b.y(), b.w(), b.h(),
                    Component.translatable(panel.buttonKey(action)), ignored -> {
                if (!visible || !panel.enabled(action)) return;
                String request = panel.click(action);
                if (request != null) send.accept(request);
                updateButtons();
            }, theme);
            buttons.put(action, button);
            add.accept(button);
        }
        IndustryPanel.Bounds field = panel.reserveBounds();
        reserveInput = new EditBox(font, left + field.x(), top + field.y(), field.w(), field.h(),
                Component.translatable("gui.mnera.industry.reserve"));
        reserveInput.setMaxLength(32);
        reserveInput.setResponder(panel::setReserveText);
        reserveInput.visible = false;
        add.accept(reserveInput);
    }

    boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (reserveInput == null || !reserveInput.visible || !reserveInput.isFocused()) return false;
        reserveInput.keyPressed(keyCode, scanCode, modifiers);
        return true;
    }

    void reset() {
        panel.reset();
        updateButtons();
    }

    void refresh(@Nullable S2CHubSyncPacket village, boolean show) {
        visible = show && village != null;
        panel.sync(village == null ? null : village.projects);
        updateButtons();
    }

    private void updateButtons() {
        if (reserveInput != null) {
            reserveInput.visible = visible && panel.editingReserve();
            if (!reserveInput.visible) ForgeUiCompat.setEditBoxFocused(reserveInput, false);
            else if (!reserveInput.getValue().equals(panel.reserveText())) reserveInput.setValue(panel.reserveText());
        }
        buttons.forEach((action, button) -> {
            button.visible = visible && panel.visible(action);
            button.active = visible && panel.enabled(action);
            if (visible) button.setMessage(Component.translatable(panel.buttonKey(action)));
        });
    }

    void background(ForgeUiGraphics g) {
        labels.clear();
        icons.clear();
        if (!visible) return;
        updateButtons();
        panel.draw(remote, new IndustryPanel.Display() {
            @Override
            public void rect(int x, int y, int width, int height, int color) {
                g.fill(left + x, top + y, left + x + width, top + y + height, color);
            }

            @Override
            public void text(String value, int x, int y, int width, float scale, int color) {
                labels.add(new Label(value, x, y, width, scale, color));
            }

            @Override
            public String translate(String key, Object... args) {
                return Component.translatable(key, args).getString();
            }

            @Override
            public String itemName(String id) {
                ItemStack stack = MneraIds.createBlockOrItemIcon(id);
                return stack.isEmpty() ? id : stack.getHoverName().getString();
            }

            @Override
            public void item(String id, int x, int y) {
                ItemStack stack = MneraIds.createBlockOrItemIcon(id);
                if (!stack.isEmpty()) icons.add(new Icon(stack, left + x, top + y));
            }
        });
    }

    void labels(ForgeUiGraphics g, Font font) {
        for (Label line : labels) {
            MneraUiWidgets.drawFittedStringScaled(g, font, line.value(), line.x(), line.y(), line.width(),
                    line.scale(), Math.min(line.scale(), 0.45F), line.color(), false);
        }
    }

    // The 1.19.2 item renderer expects screen coordinates even inside the translated label pass.
    ItemStack overlay(ForgeUiGraphics g, int mouseX, int mouseY) {
        ItemStack hovered = ItemStack.EMPTY;
        for (Icon icon : icons) {
            g.renderItem(icon.stack(), icon.x(), icon.y());
            if (mouseX >= icon.x() && mouseX < icon.x() + 16 && mouseY >= icon.y() && mouseY < icon.y() + 16) {
                hovered = icon.stack();
            }
        }
        return hovered;
    }
}
