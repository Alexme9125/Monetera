package com.monetera.mnera.blockentity;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.core.FeInput;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.menu.AtmMachineMenu;
import com.monetera.mnera.platform.MneraBlockEntityBase;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.world.MneraWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * BlockEntity for the Industrial ATM ({@code mnera:atm_machine}).
 *
 * <p>Slots:
 * <ul>
 *   <li>{@code 0}: Coin Deposit slot</li>
 *   <li>{@code 1}: Coin Withdrawal output slot</li>
 *   <li>{@code 2}: Communication Terminal charging slot</li>
 *   <li>{@code 3}: Fuel / battery discharge slot</li>
 * </ul>
 */
public final class AtmMachineBlockEntity extends MneraBlockEntityBase
        implements WorldlyContainer, MenuProvider {

    public static final int SLOT_DEPOSIT = 0;
    public static final int SLOT_WITHDRAW = 1;
    public static final int SLOT_TERMINAL = 2;
    public static final int SLOT_FUEL = 3;
    public static final int INVENTORY_SIZE = 4;

    public static final int DATA_COUNT = 4;

    private static final int[] SLOTS_NONE = new int[0];

    private final NonNullList<ItemStack> items = NonNullList.withSize(INVENTORY_SIZE, ItemStack.EMPTY);
    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, value -> storedFe = value,
            () -> TriModePowerMath.ATM_BASE_CAPACITY_FE, () -> TriModePowerMath.ATM_BASE_MAX_INPUT_FE_PER_TICK);
    /** Every face accesses the same transaction journal. */
    public final MneraNative.FePort fePort = new MneraNative.FePort(input, this);
    private int fuelRemainingFe = 0;
    private int fuelTotalFe = 0;
    private boolean removalProcessed = false;

    private final ContainerData containerData = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> (int) storedFe;
                case 1 -> TriModePowerMath.ATM_BASE_CAPACITY_FE;
                case 2 -> fuelRemainingFe;
                case 3 -> fuelTotalFe;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> storedFe = Math.max(0, value);
                case 2 -> fuelRemainingFe = Math.max(0, value);
                case 3 -> fuelTotalFe = Math.max(0, value);
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    public AtmMachineBlockEntity(BlockPos pos, BlockState state) {
        super(MneraRegistries.ATM_MACHINE_BE.get(), pos, state);
    }

    public ContainerData containerData() {
        return containerData;
    }

    @Override
    protected NonNullList<ItemStack> inventoryItems() {
        return items;
    }

    @Override
    public void onLoad() {
        super.onLoad();
    }

    @Override
    protected void onBeforeRemove(ServerLevel level, BlockPos pos) {
        if (removalProcessed) {
            return;
        }
        removalProcessed = true;
        Containers.dropContents(level, pos, items);
        for (int i = 0; i < items.size(); i++) {
            items.set(i, ItemStack.EMPTY);
        }
    }

    /** Server-side tick: burns auxiliary fuel / discharges battery and charges Comm Terminal. */

    private boolean pullBattery(ItemStack stack) {
        if (level == null || stack.isEmpty() || stack.getItem() instanceof CommTerminalItem) {
            return false;
        }
        if ("mhera:single_use_battery".equals(MneraNative.itemId(stack))) {
            if (input.capacity() - storedFe < 4800) {
                return false;
            }
            stack.shrink(1);
            storedFe += 4800;
            return true;
        }
        return input.pull(level.getGameTime(),
                limit -> MneraNative.dischargeFeItem(this, SLOT_FUEL, limit)) > 0;
    }

    public void serverTick(ServerLevel level) {
        boolean changed = false;
        int maxCap = TriModePowerMath.ATM_BASE_CAPACITY_FE;

        if (fuelRemainingFe > 0 && storedFe < maxCap) {
            int gen = TriModePowerMath.computeFuelTickGenerationFe(
                    fuelRemainingFe, (int) storedFe, maxCap
            );
            if (gen > 0) {
                storedFe = Math.min(maxCap, storedFe + gen);
                fuelRemainingFe -= gen;
                changed = true;
            }
        }

        ItemStack fuelStack = items.get(SLOT_FUEL);
        if (!fuelStack.isEmpty() && storedFe < maxCap) {
            if (pullBattery(fuelStack)) {
                changed = true;
            } else if (fuelRemainingFe <= 0) {
                int yield = TriModePowerMath.getFuelEnergyFe(MneraNative.itemId(fuelStack), MneraNative::itemIdHasTag);
                if (yield > 0) {
                    fuelStack.shrink(1);
                    fuelRemainingFe = yield;
                    fuelTotalFe = yield;
                    changed = true;
                }
            }
        }

        ItemStack term = items.get(SLOT_TERMINAL);
        if (!term.isEmpty() && term.getItem() instanceof CommTerminalItem && storedFe >= 1.0) {
            long transfer = TriModePowerMath.computeChargeTransferFe(
                    (long) storedFe,
                    CommTerminalItem.getEnergyFe(term),
                    TriModePowerMath.TERMINAL_MAX_CAPACITY_FE,
                    TriModePowerMath.TERMINAL_CHARGE_RATE_FE_PER_TICK
            );
            if (transfer > 0L) {
                int accepted = CommTerminalItem.chargeFe(term, (int) transfer);
                if (accepted > 0) {
                    storedFe = Math.max(0L, storedFe - accepted);
                    changed = true;
                }
            }
        }

        if (changed) {
            setChanged();
        }
    }

    /** Sends an up-to-date ATM banking snapshot to {@code player}. */
    public void sendSyncTo(ServerPlayer player) {
        if (level instanceof ServerLevel serverLevel) {
            MneraWorldManager.sendAtmSync(player, serverLevel, worldPosition, this);
        }
    }

    /** Current unscaled FE balance. */
    public long storedFe() { return storedFe; }

    /** Includes the preserved balance when a storage upgrade is removed. */
    public long maxCapacityFe() { return input.capacity(); }

    // --- WorldlyContainer ---

    @Override
    public int[] getSlotsForFace(Direction side) {
        return SLOTS_NONE;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return false;
    }

    @Override
    public int getContainerSize() {
        return INVENTORY_SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) {
            if (!s.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack taken = ContainerHelper.removeItem(items, slot, amount);
        if (!taken.isEmpty()) {
            setChanged();
        }
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return level != null
                && level.getBlockEntity(worldPosition) == this
                && player.distanceToSqr(
                        worldPosition.getX() + 0.5,
                        worldPosition.getY() + 0.5,
                        worldPosition.getZ() + 0.5
                ) <= 64.0;
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == SLOT_WITHDRAW) {
            return false;
        }
        if (slot == SLOT_DEPOSIT) {
            return LegalTenderRegistry.global().isLegalTender(MneraNative.itemId(stack));
        }
        if (slot == SLOT_TERMINAL) {
            return stack.getItem() instanceof CommTerminalItem;
        }
        if (slot == SLOT_FUEL) {
            return TriModePowerMath.isFuelItem(MneraNative.itemId(stack), MneraNative::itemIdHasTag)
                    || "mhera:single_use_battery".equals(MneraNative.itemId(stack))
                    || MneraNative.canDischargeFeItem(stack);
        }
        return false;
    }

    // --- MenuProvider ---

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mnera.atm_machine");
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory playerInventory, Player player) {
        return new AtmMachineMenu(syncId, playerInventory, this, containerData);
    }

    // --- Persistence ---

    @Override
    protected void saveMachineTag(CompoundTag tag) {
        tag.putLong("fe", storedFe);
        tag.putInt("fuel_remaining_fe", fuelRemainingFe);
        tag.putInt("fuel_total_fe", fuelTotalFe);
    }

    @Override
    protected void loadMachineTag(CompoundTag tag) {
        storedFe = Math.max(0L, MneraNbt.getLong(tag, "fe", 0L));
        fuelRemainingFe = Math.max(0, MneraNbt.getInt(tag, "fuel_remaining_fe", 0));
        fuelTotalFe = Math.max(0, MneraNbt.getInt(tag, "fuel_total_fe", 0));
    }
}
