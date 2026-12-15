package com.monetera.mnera.menu;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.world.MneraDataLoader;
import java.util.Collections;
import java.util.Map;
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
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Container menu for the Industrial ATM ({@code mnera:atm_machine}),
 * aligned pixel-for-pixel with {@code gui/atm_machine.png} (220x214).
 */
public final class AtmMachineMenu extends AbstractContainerMenu {
    private final boolean serverSide;

    private LegalTenderRegistry tenders() {
        return serverSide ? LegalTenderRegistry.global() : MneraDataLoader.clientLegalTenders();
    }


    private final Container container;
    private final ContainerData data;
    private final BlockPos pos;
    private Map<String, Object> syncedSnapshot = Collections.emptyMap();
    private int syncRevision = 0;

    /** Client-side constructor from extra menu buffer. */
    public AtmMachineMenu(int syncId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(syncId, playerInventory, resolveContainer(playerInventory, buf.readBlockPos()), new SimpleContainerData(AtmMachineBlockEntity.DATA_COUNT));
    }

    /** Server-side constructor backed by live {@link AtmMachineBlockEntity}. */
    public AtmMachineMenu(
            int syncId,
            Inventory playerInventory,
            Container container,
            ContainerData data
    ) {
        super(MneraRegistries.ATM_MACHINE_MENU.get(), syncId);
        this.serverSide = playerInventory.player instanceof net.minecraft.server.level.ServerPlayer;
        this.container = container;
        this.data = data;
        this.pos = container instanceof BlockEntity be ? be.getBlockPos() : BlockPos.ZERO;
        addDataSlots(data);

        // Slot 0: Coin Deposit (11, 60)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_DEPOSIT, 11, 60) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return tenders().isDepositable(MneraNative.itemId(stack));
            }
        });

        // Slot 1: Coin Withdrawal output (11, 96)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_WITHDRAW, 11, 96) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });

        // Slot 2: Terminal charging (301, 98)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_TERMINAL, 301, 98) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof CommTerminalItem;
            }
        });

        // Slot 3: Fuel / battery (301, 118)
        addSlot(new Slot(container, AtmMachineBlockEntity.SLOT_FUEL, 301, 118) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return container.canPlaceItem(AtmMachineBlockEntity.SLOT_FUEL, stack);
            }
        });

        // Player Inventory (83, 154) + Hotbar (83, 210)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9, 83 + col * 18, 154 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 83 + col * 18, 210));
        }
    }

    private static Container resolveContainer(Inventory inv, BlockPos pos) {
        if (inv.player != null && inv.player.level().getBlockEntity(pos) instanceof AtmMachineBlockEntity be) {
            return be;
        }
        return new SimpleContainer(AtmMachineBlockEntity.INVENTORY_SIZE);
    }

    public BlockPos blockPos() {
        return pos;
    }

    public int storedFe() {
        return (data.get(0) & 0xFFFF);
    }

    public int maxFe() {
        return Math.max(1, (data.get(1) & 0xFFFF));
    }

    public Map<String, Object> snapshot() {
        return syncedSnapshot;
    }

    public int syncRevision() {
        return syncRevision;
    }

    public void applyClientSync(String json) {
        try {
            this.syncedSnapshot = JsonLite.parseObject(json);
            this.syncRevision++;
        } catch (Exception ignored) {
            // Keep prior snapshot
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return container.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        int machineSlots = AtmMachineBlockEntity.INVENTORY_SIZE;

        if (index < machineSlots) {
            if (!moveItemStackTo(stack, machineSlots, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (tenders().isDepositable(MneraNative.itemId(stack))) {
                if (!moveItemStackTo(stack, AtmMachineBlockEntity.SLOT_DEPOSIT, AtmMachineBlockEntity.SLOT_DEPOSIT + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (stack.getItem() instanceof CommTerminalItem) {
                if (!moveItemStackTo(stack, AtmMachineBlockEntity.SLOT_TERMINAL, AtmMachineBlockEntity.SLOT_TERMINAL + 1, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (container.canPlaceItem(AtmMachineBlockEntity.SLOT_FUEL, stack)) {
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
