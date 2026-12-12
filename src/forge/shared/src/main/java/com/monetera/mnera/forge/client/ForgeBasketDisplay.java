package com.monetera.mnera.forge.client;

import com.monetera.mnera.forge.network.S2CHubSyncPacket;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.village.BasketPanel;
import com.monetera.mnera.village.IndustryPanel;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Draws the bank settlement editor in absolute coordinates on both Forge versions. */
record ForgeBasketDisplay(ForgeUiGraphics g, Font font, int left, int top) implements IndustryPanel.Display {
    static void sync(BasketPanel panel, S2CHubSyncPacket village, boolean power) {
        if (village == null) {
            panel.close();
        } else if (panel.active()) {
            var rows = village.orders.stream().map(o -> new BasketPanel.Entry(o.orderId(), o.isVillageBuy(),
                    o.itemId(), o.enchantSpec(), o.remainingQty(), o.unitPrice(), o.optionalTag())).toList();
            panel.sync(village.villageId.toString(), rows, village.villageBalance, village.activeBankBalance, power);
        }
    }

    @Override
    public void rect(int x, int y, int width, int height, int color) {
        g.fill(left + x, top + y, left + x + width, top + y + height, color);
    }

    @Override
    public void text(String value, int x, int y, int width, float scale, int color) {
        MneraUiWidgets.drawFittedStringScaled(g, font, value, left + x, top + y, width,
                scale, Math.min(0.42F, scale), color, false);
    }

    @Override
    public String translate(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @Override
    public String itemName(String id) {
        return MneraIds.localizedItemName(id, null);
    }

    @Override
    public void item(String id, int x, int y) {
        ItemStack icon = MneraIds.createBlockOrItemIcon(id);
        if (!icon.isEmpty()) g.renderItem(icon, left + x, top + y);
    }
}
