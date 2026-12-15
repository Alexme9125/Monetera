package com.monetera.mnera.forge.gui;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.network.S2CAtmSyncPacket;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraIds;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for {@code mnera:atm_machine} matching {@code gui/atm_machine.png} (220x214).
 */
public class AtmMachineMenu extends AbstractContainerMenu {
    private final boolean serverSide;

    private LegalTenderRegistry tenders() {
        return serverSide ? LegalTenderRegistry.global() : MneraRuntimeData.clientLegalTenders();
    }


    private final Container container;
    private final ContainerData data;
    private final BlockPos atmPos;
    @Nullable
    private final AtmMachineBlockEntity blockEntity;
    @Nullable
    private S2CAtmSyncPacket latestSync;

    public AtmMachineMenu(int containerId, Inventory playerInv, FriendlyByteBuf extraData) {
        this(containerId, playerInv, extraData.readBlockPos());
    }

    private AtmMachineMenu(int containerId, Inventory playerInv, BlockPos pos) {
        this(containerId, playerInv, resolveBe(playerInv, pos), pos);
    }

    public AtmMachineMenu(int containerId, Inventory playerInv, AtmMachineBlockEntity be) {
        this(containerId, playerInv, be, be.getBlockPos());
    }

    private AtmMachineMenu(
            int containerId,
            Inventory playerInv,
            @Nullable AtmMachineBlockEntity be,
            BlockPos pos
    ) {
        super(MneraForgeRegistries.ATM_MACHINE_MENU.get(), containerId);
        this.serverSide = playerInv.player instanceof net.minecraft.server.level.ServerPlayer;
        this.blockEntity = be;
        this.atmPos = pos;
        this.container = be != null ? be : new SimpleContainer(AtmMachineBlockEntity.TOTAL_SLOTS);
        this.data = be != null ? be.dataAccess : new SimpleContainerData(3);

        // Deposit slot (11,60)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_DEPOSIT, 11, 60) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return tenders().isDepositable(MneraIds.itemId(stack));
            }
        });

        // Withdraw slot (11,96) — extract only
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_WITHDRAW, 11, 96) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });

        // Terminal charge slot (301,98)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_TERMINAL, 301, 98) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof CommTerminalItem;
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });

        // Auxiliary fuel / battery slot (301,118)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_FUEL, 301, 118) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return AtmMachineBlockEntity.isValidFuelOrBattery(stack);
            }
        });

        // Player inventory (83,154) + hotbar (83,210)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInv, col + row * 9 + 9, 83 + col * 18, 154 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInv, col, 83 + col * 18, 210));
        }

        addDataSlots(this.data);
    }

    @Nullable
    private static AtmMachineBlockEntity resolveBe(Inventory inv, BlockPos pos) {
        if (ForgeCompat.level(inv.player) != null
                && ForgeCompat.level(inv.player).getBlockEntity(pos) instanceof AtmMachineBlockEntity be) {
            return be;
        }
        return null;
    }

    public BlockPos getAtmPos() {
        return atmPos;
    }

    @Nullable
    public AtmMachineBlockEntity getBlockEntity() {
        return blockEntity;
    }

    public int getStoredFe() {
        return (data.get(0) & 0xFFFF);
    }

    public int getMaxFe() {
        return Math.max(1, (data.get(1) & 0xFFFF));
    }

    public int getFuelRemaining() {
        return (data.get(2) & 0xFFFF);
    }

    @Nullable
    public S2CAtmSyncPacket getLatestSync() {
        return latestSync;
    }

    public void setLatestSync(S2CAtmSyncPacket sync) {
        this.latestSync = sync;
    }

    @Override
    public boolean stillValid(Player player) {
        return blockEntity == null || blockEntity.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        int atmSlots = AtmMachineBlockEntity.TOTAL_SLOTS;
        if (index < atmSlots) {
            if (!moveItemStackTo(stack, atmSlots, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (stack.getItem() instanceof CommTerminalItem) {
                if (!moveItemStackTo(stack, AtmMachineBlockEntity.SLOT_TERMINAL, AtmMachineBlockEntity.SLOT_TERMINAL + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (tenders().isDepositable(MneraIds.itemId(stack))) {
                if (!moveItemStackTo(stack, AtmMachineBlockEntity.SLOT_DEPOSIT, AtmMachineBlockEntity.SLOT_DEPOSIT + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (AtmMachineBlockEntity.isValidFuelOrBattery(stack)) {
                if (!moveItemStackTo(stack, AtmMachineBlockEntity.SLOT_FUEL, AtmMachineBlockEntity.SLOT_FUEL + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else {
                return ItemStack.EMPTY;
            }
        }
        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }
}
