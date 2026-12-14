package com.monetera.mnera.forge.block;

import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.FeInput;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.gui.AtmMachineMenu;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;

/**
 * Industrial ATM {@link BlockEntity} providing Personal & Guild/Company banking, 1:1 coin
 * deposit/withdrawal/exchange, player/company transfers, and a Tri-Mode powered Comm Terminal
 * charging dock (FE via optional subclass, Forge FE, or Vanilla fuel fallback).
 */
public class AtmMachineBlockEntity extends BlockEntity implements WorldlyContainer, MenuProvider {

    public static final int SLOT_DEPOSIT = 0;
    public static final int SLOT_WITHDRAW = 1;
    public static final int SLOT_TERMINAL = 2;
    public static final int SLOT_FUEL = 3;
    public static final int TOTAL_SLOTS = 4;
    private static final int[] SLOTS_NONE = new int[0];

    private final NonNullList<ItemStack> items = NonNullList.withSize(TOTAL_SLOTS, ItemStack.EMPTY);
    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, value -> storedFe = value,
            () -> TriModePowerMath.ATM_BASE_CAPACITY_FE, () -> TriModePowerMath.ATM_BASE_MAX_INPUT_FE_PER_TICK);
    private int fuelRemainingFe = 0;

    private LazyOptional<IEnergyStorage> feHandler;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> (int) storedFe;
                case 1 -> TriModePowerMath.ATM_BASE_CAPACITY_FE;
                case 2 -> fuelRemainingFe;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> storedFe = value;
                case 2 -> fuelRemainingFe = value;
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return 3;
        }
    };

    public AtmMachineBlockEntity(BlockPos pos, BlockState state) {
        super(MneraForgeRegistries.ATM_MACHINE_BE.get(), pos, state);
        this.feHandler = LazyOptional.of(this::createFeAdapter);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        feHandler.invalidate();
    }

    @Override
    public void reviveCaps() {
        super.reviveCaps();
        feHandler = LazyOptional.of(this::createFeAdapter);
    }


    private boolean pullBattery(ItemStack stack) {
        if (level == null || stack.isEmpty() || stack.getItem() instanceof CommTerminalItem) {
            return false;
        }
        if ("mhera:single_use_battery".equals(MneraIds.itemId(stack))) {
            if (input.capacity() - storedFe < 4800) {
                return false;
            }
            stack.shrink(1);
            storedFe += 4800;
            return true;
        }
        IEnergyStorage energy = stack.getCapability(ForgeCapabilities.ENERGY).orElse(null);
        return energy != null && energy.canExtract()
                && input.pull(level.getGameTime(), limit -> energy.extractEnergy(limit, false)) > 0;
    }

    public void serverTick(ServerLevel level) {
        int maxCap = TriModePowerMath.ATM_BASE_CAPACITY_FE;
        if (fuelRemainingFe > 0 && storedFe < maxCap) {
            int gen = TriModePowerMath.computeFuelTickGenerationFe(fuelRemainingFe, (int) storedFe, maxCap);
            if (gen > 0) {
                fuelRemainingFe -= gen;
                storedFe = Math.min(maxCap, storedFe + gen);
                setChanged();
            }
        }

        ItemStack fuelStack = items.get(SLOT_FUEL);
        if (!fuelStack.isEmpty() && storedFe < maxCap) {
            if (pullBattery(fuelStack)) {
                setChanged();
            } else if (fuelRemainingFe <= 0) {
                int yield = TriModePowerMath.getFuelEnergyFe(MneraIds.itemId(fuelStack), MneraIds.ITEM_TAG_MATCHER);
                if (yield > 0) {
                    fuelStack.shrink(1);
                    fuelRemainingFe = yield;
                    setChanged();
                }
            }
        }

        ItemStack term = items.get(SLOT_TERMINAL);
        if (!term.isEmpty() && term.getItem() instanceof CommTerminalItem && storedFe >= 1.0) {
            int charged = CommTerminalItem.chargeFe(term, storedFe);
            if (charged > 0.0) {
                storedFe = Math.max(0L, storedFe - charged);
                setChanged();
            }
        }
    }

    // --- Banking Operations ---

    /** Deposits coins currently placed in {@link #SLOT_DEPOSIT} into the player's active account. */
    public Component handleDepositSlot(ServerPlayer player) {
        ItemStack stack = items.get(SLOT_DEPOSIT);
        long value = MneraIds.coinStackValue(stack);
        if (value <= 0L) {
            return Component.translatable("status.mnera.atm.invalid_amount");
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long tick = player.getServer().overworld().getGameTime();
        BankAccountManager.BankResult res = data.bank().deposit(player.getUUID(), value, tick, "ATM Deposit");
        if (!res.success()) {
            return Component.translatable(res.errorKey());
        }
        items.set(SLOT_DEPOSIT, ItemStack.EMPTY);
        data.economy().recordCashDepositedToBank(value);
        data.syncMacroAccountTotals();
        data.setDirty();
        setChanged();
        return Component.translatable("status.mnera.atm.deposited", value, describeActiveAccount(data, player));
    }

    /** Deposits all legal-tender coins from {@link #SLOT_DEPOSIT} AND {@code player}'s inventory. */
    public Component handleDepositAll(ServerPlayer player) {
        long total = 0L;
        ItemStack dep = items.get(SLOT_DEPOSIT);
        long depVal = MneraIds.coinStackValue(dep);
        if (depVal > 0L) {
            total += depVal;
        }
        Inventory inv = player.getInventory();
        List<Integer> coinSlots = new java.util.ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            long v = MneraIds.coinStackValue(st);
            if (v > 0L) {
                total += v;
                coinSlots.add(i);
            }
        }
        if (total <= 0L) {
            return Component.translatable("status.mnera.atm.invalid_amount");
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long tick = player.getServer().overworld().getGameTime();
        BankAccountManager.BankResult res = data.bank().deposit(player.getUUID(), total, tick, "ATM Deposit All");
        if (!res.success()) {
            return Component.translatable(res.errorKey());
        }
        if (depVal > 0L) {
            items.set(SLOT_DEPOSIT, ItemStack.EMPTY);
        }
        for (int idx : coinSlots) {
            inv.setItem(idx, ItemStack.EMPTY);
        }
        data.economy().recordCashDepositedToBank(total);
        data.syncMacroAccountTotals();
        data.setDirty();
        setChanged();
        return Component.translatable("status.mnera.atm.deposited", total, describeActiveAccount(data, player));
    }

    /** Withdraws an arbitrary IC amount in optimal high-to-low denominations into withdraw slot / player inventory. */
    public Component handleWithdrawAmount(ServerPlayer player, long amount) {
        if (amount <= 0L) {
            return Component.translatable("status.mnera.atm.invalid_amount");
        }
        if (!CurrencyDenomination.isWithinSingleWithdrawalLimit(amount)) {
            return Component.translatable(
                    "status.mnera.atm.withdraw_limit", CurrencyDenomination.MAX_SINGLE_WITHDRAWAL_UC
            );
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long tick = player.getServer().overworld().getGameTime();
        BankAccountManager.BankResult res = data.bank().withdraw(player.getUUID(), amount, tick, "ATM Withdraw");
        if (!res.success()) {
            return Component.translatable(res.errorKey());
        }
        dispenseCoins(player, MneraIds.createCoinStacks(amount, MheraBridge.isLoaded()));
        data.economy().recordCashWithdrawnFromBank(amount);
        data.syncMacroAccountTotals();
        data.setDirty();
        setChanged();
        return Component.translatable("status.mnera.atm.withdrawn", amount);
    }

    /** Withdraws an exact quantity of a chosen {@link CurrencyDenomination}. */
    public Component handleWithdrawDenom(ServerPlayer player, CurrencyDenomination denom, int count) {
        if (denom == null || count <= 0) {
            return Component.translatable("status.mnera.atm.invalid_amount");
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        data.bank().getOrCreatePersonal(player.getUUID(), player.getGameProfile().getName());
        long tick = player.getServer().overworld().getGameTime();
        BankAccountManager.BankResult res = data.bank().withdrawDenominated(
                player.getUUID(), denom, count, tick, "Withdraw " + count + "x " + denom.value() + "x"
        );
        if (!res.success()) {
            return Component.translatable(res.errorKey());
        }
        String cid = denom.canonicalItemId(MheraBridge.isLoaded());
        Item item = MneraIds.getItem(cid);
        if (item == null) {
            item = MneraIds.getItem(denom.mneraItemId());
        }
        if (item != null) {
            int rem = count;
            List<ItemStack> stacks = new java.util.ArrayList<>();
            while (rem > 0) {
                int take = Math.min(rem, item.getMaxStackSize());
                stacks.add(new ItemStack(item, take));
                rem -= take;
            }
            dispenseCoins(player, stacks);
        }
        long total = denom.value() * count;
        data.economy().recordCashWithdrawnFromBank(total);
        data.syncMacroAccountTotals();
        data.setDirty();
        setChanged();
        return Component.translatable("status.mnera.atm.withdrawn", total);
    }

    private void dispenseCoins(ServerPlayer player, List<ItemStack> stacks) {
        for (ItemStack coin : stacks) {
            ItemStack curWithdraw = items.get(SLOT_WITHDRAW);
            if (curWithdraw.isEmpty()) {
                items.set(SLOT_WITHDRAW, coin);
                continue;
            }
            if (ItemStack.isSameItemSameTags(curWithdraw, coin)
                    && curWithdraw.getCount() + coin.getCount() <= curWithdraw.getMaxStackSize()) {
                curWithdraw.grow(coin.getCount());
                continue;
            }
            if (!player.getInventory().add(coin)) {
                player.drop(coin, false);
            }
        }
    }

    public static String describeActiveAccount(MoneteraForgeSavedData data, ServerPlayer player) {
        BankAccountManager.AccountRef ref = data.bank().resolveSettlementAccount(player.getUUID());
        if (ref.scope() == BankAccountManager.AccountScope.COMPANY) {
            return data.bank().getCompany(ref.accountId())
                    .map(BankAccountManager.CompanyAccount::name)
                    .orElse(ref.accountId());
        }
        return player.getGameProfile().getName();
    }

    /** Current unscaled FE balance. */
    public long getStoredFe() {
        return storedFe;
    }

    private IEnergyStorage createFeAdapter() {
        return new IEnergyStorage() {
            @Override
            public int receiveEnergy(int maxReceive, boolean simulate) {
                if (isRemoved() || !(level instanceof ServerLevel server)) {
                    return 0;
                }
                int accepted = input.receive(server.getGameTime(), maxReceive, simulate);
                if (!simulate && accepted > 0) {
                    setChanged();
                }
                return accepted;
            }

            @Override
            public int extractEnergy(int maxExtract, boolean simulate) {
                return 0;
            }

            @Override
            public int getEnergyStored() {
                return Math.toIntExact(input.stored());
            }

            @Override
            public int getMaxEnergyStored() {
                return Math.toIntExact(input.capacity());
            }

            @Override
            public boolean canExtract() {
                return false;
            }

            @Override
            public boolean canReceive() {
                return true;
            }
        };
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (!remove && cap == ForgeCapabilities.ENERGY && side != null) {
            return feHandler.cast();
        }
        return super.getCapability(cap, side);
    }

    // --- WorldlyContainer (block hoppers/pipes from stealing deposit/withdraw/terminal slots) ---

    @Override
    public int[] getSlotsForFace(Direction side) {
        return SLOTS_NONE;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction direction) {
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction direction) {
        return false;
    }

    // --- Container ---

    @Override
    public int getContainerSize() {
        return TOTAL_SLOTS;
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
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (!stack.isEmpty() && stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
    }

    /** Returns {@code true} if {@code stack} is a valid fuel, disposable battery, or FE battery for {@link #SLOT_FUEL}. */
    public static boolean isValidFuelOrBattery(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (TriModePowerMath.isFuelItem(MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER)
                || "mhera:single_use_battery".equals(MneraIds.itemId(stack))) {
            return true;
        }
        if (stack.getItem() instanceof CommTerminalItem) {
            return false;
        }
        IEnergyStorage energy = stack.getCapability(ForgeCapabilities.ENERGY).orElse(null);
        return energy != null && energy.canExtract() && energy.getEnergyStored() > 0;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return switch (slot) {
            case SLOT_DEPOSIT -> LegalTenderRegistry.global().isLegalTender(MneraIds.itemId(stack));
            case SLOT_WITHDRAW -> false;
            case SLOT_TERMINAL -> stack.getItem() instanceof CommTerminalItem;
            case SLOT_FUEL -> isValidFuelOrBattery(stack);
            default -> false;
        };
    }

    @Override
    public boolean stillValid(Player player) {
        return level != null && level.getBlockEntity(worldPosition) == this
                && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
    }

    @Override
    public void clearContent() {
        items.clear();
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mnera.atm_machine");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inv, Player player) {
        return new AtmMachineMenu(containerId, inv, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, items);
        tag.putLong("fe", storedFe);
        tag.putInt("fuel_remaining_fe", fuelRemainingFe);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        items.clear();
        ContainerHelper.loadAllItems(tag, items);
        storedFe = Math.max(0L, tag.getLong("fe"));
        fuelRemainingFe = Math.max(0, tag.getInt("fuel_remaining_fe"));
    }
}
