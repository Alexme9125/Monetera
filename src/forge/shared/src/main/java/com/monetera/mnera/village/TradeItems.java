package com.monetera.mnera.village;

import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.compat.MheraBridge;

/** Platform-specific stack identity and non-currency mint seals. */
final class TradeItems {
    private TradeItems() {}
    static int charge(net.minecraft.server.level.ServerPlayer player, int max) {
        var stack = player.getMainHandItem();
        if (max <= 0 || stack.getCount() != 1) return 0;
        return stack.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ENERGY)
                .map(energy -> energy.canExtract() ? Math.max(0,Math.min(max,energy.extractEnergy(max,false))) : 0)
                .orElse(0);
    }
    static String id(ItemStack stack) { return MneraIds.itemId(stack); }
    static String block(net.minecraft.world.level.block.Block block) { return MneraIds.blockId(block); }
    static ItemStack item(String id) { return MneraIds.createStack(id, 1, null, null); }
    static com.monetera.mnera.core.GoodsCatalog catalog() {
        return com.monetera.mnera.forge.data.MneraRuntimeData.goodsCatalog();
    }
    static boolean clean(ItemStack stack) {
        return MheraBridge.tradeConditionOk(stack) && !MneraIds.hasTradeCargo(stack);
    }
    static String value(CompoundTag tag, String key) { return tag.getString(key); }
    static String text(ItemStack stack, String key) {
        return stack.hasTag() ? stack.getTag().getString(key) : "";
    }
    static ItemStack seal(String id, String stamp) {
        ItemStack stack = item(id);
        CompoundTag tag = new CompoundTag();
        tag.putString("mnera_commission", stamp);
        stack.setTag(tag);
        return stack;
    }
}
