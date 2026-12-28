package com.monetera.mnera.village;

import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.compat.MheraSoftBridge;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;

/** Platform-specific stack identity and non-currency mint seals. */
final class TradeItems {
    private TradeItems() {}
    static int charge(net.minecraft.server.level.ServerPlayer player, int max) {
        var stack = player.getMainHandItem();
        if (max <= 0 || stack.getCount() != 1) return 0;
        int slot = -1;
        for (int i = 0; i < 9; i++) if (player.getInventory().getItem(i) == stack) slot = i;
        return slot < 0 ? 0 : MneraNative.dischargeFeItem(player.getInventory(), slot, max);
    }
    static String id(ItemStack stack) { return MneraNative.itemId(stack); }
    static String block(net.minecraft.world.level.block.Block block) { return MneraNative.blockId(block); }
    static ItemStack item(String id) { return MneraNative.stack(id, 1); }
    static com.monetera.mnera.core.GoodsCatalog catalog() {
        return com.monetera.mnera.world.MneraDataLoader.goodsCatalog();
    }
    static boolean clean(ItemStack stack) {
        return MheraSoftBridge.tradeConditionOk(stack) && !MneraNative.hasTradeCargo(stack);
    }
    static String value(CompoundTag tag, String key) { return MneraNbt.getString(tag,key,""); }
    static String text(ItemStack stack, String key) {
        return MneraNbt.getString(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag(), key, "");
    }
    static ItemStack seal(String id, String stamp) {
        ItemStack stack = item(id);
        CompoundTag tag = new CompoundTag();
        tag.putString("mnera_commission", stamp);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }
}
