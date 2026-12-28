package com.monetera.mnera.village;

import com.monetera.mnera.core.JsonLite;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.Map;
import java.util.UUID;

/** A survey post has no inventory and grants no remote trading permissions. */
public final class BeaconMenu extends AbstractContainerMenu {
    public final BlockPos pos;
    private final Level level;
    private final Block block;
    UUID selected;
    public MarketDesk market;

    /** Captured server context is inaccessible to client-supplied coordinates. */
    public BeaconMenu merchant(MarketDesk desk) {
        market = desk;
        return this;
    }
    private final RelocationService relocation = new RelocationService();

    /** The quote never outlives this physical menu. */
    public RelocationService relocation() {
        return relocation;
    }

    private Map<String, Object> snapshot = Map.of();

    public BeaconMenu(MenuType<?> type, int id, Level level, BlockPos pos, Block block) {
        super(type, id);
        this.pos = pos;
        this.level = level;
        this.block = block;
    }

    /** A portal cannot redirect a pending quote to another dimension. */
    public boolean inLevel(Level candidate) {
        return candidate == level;
    }

    /** Applies only to the physical post this menu was opened for. */
    public void sync(BlockPos source, String json) {
        if (pos.equals(source)) snapshot = JsonLite.parseObject(json);
    }

    /** Server-authoritative survey for the current viewer. */
    public Map<String, Object> snapshot() {
        return snapshot;
    }

    @Override
    public boolean stillValid(Player player) {
        return level == null
                || level.hasChunkAt(pos)
                        && level.getBlockState(pos).is(block)
                        && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5)
                                <= 64;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
