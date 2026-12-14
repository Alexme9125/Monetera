package com.monetera.mnera.forge.block;

import com.monetera.mnera.api.commerce.HubUpgradeRegistry;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MintRecipeRegistry;
import com.monetera.mnera.core.FeInput;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.forge.MneraForgeRegistries;
import com.monetera.mnera.forge.compat.MheraBridge;
import com.monetera.mnera.forge.data.MneraRuntimeData;
import com.monetera.mnera.forge.gui.MintMachineMenu;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.util.MneraContainerIo;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

/**
 * Pure-Electric Industrial Minting Machine {@link BlockEntity} supporting FE (via optional
 * subclass), Forge FE ({@link ForgeCapabilities#ENERGY}), and electric battery discharge in
 * {@link #SLOT_BATTERY} (NO solid coal/fuel burning), full {@code 1x..1000x} Vanilla/IC2/modded
 * alloy minting recipes, terminal charging, 4 upgrades, and global Money Supply injection
 * into {@link com.monetera.mnera.core.MacroEconomyEngine}.
 */
public class MintMachineBlockEntity extends BlockEntity implements WorldlyContainer, MenuProvider {

    public static final int SLOT_INPUT_0 = 0;
    public static final int SLOT_INPUT_1 = 1;
    public static final int SLOT_OUTPUT = 2;
    public static final int SLOT_FUEL = 3;
    /** Pure-electric alias for {@link #SLOT_FUEL} (electric battery / FE discharge slot). */
    public static final int SLOT_BATTERY = SLOT_FUEL;
    public static final int SLOT_TERMINAL = 4;
    public static final int SLOT_UPGRADE_START = 5;
    public static final int UPGRADE_COUNT = 4;
    public static final int TOTAL_SLOTS = 9;

    private static final int[] AUTOMATED_SLOTS = {SLOT_INPUT_0, SLOT_INPUT_1, SLOT_OUTPUT, SLOT_BATTERY};

    private final NonNullList<ItemStack> items = NonNullList.withSize(TOTAL_SLOTS, ItemStack.EMPTY);
    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, value -> storedFe = value,
            () -> getMaxCapacityFe(), () -> getMaxInputFePerTick());
    private boolean batteryDischarging = false;
    private int progressTicks = 0;
    private int maxProgressTicks = 80;
    private String activeRecipeId = "";
    private boolean lastTickMinted = false;

    private TriModePowerMath.MintUpgradeStats upgradeStats =
            TriModePowerMath.computeMintUpgradeStats(0, 0, 0);
    private boolean hasEjector = false;
    private boolean hasPulling = false;
    private boolean upgradesDirty = true;

    private LazyOptional<? extends IItemHandler>[] sidedItemHandlers;
    private LazyOptional<IEnergyStorage> feHandler;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            int stored = Math.max(0, (int) storedFe);
            int maxCap = Math.max(1, getMaxCapacityFe());
            return switch (index) {
                case 0 -> stored & 0xFFFF;
                case 1 -> maxCap & 0xFFFF;
                case 2 -> progressTicks;
                case 3 -> maxProgressTicks;
                case 4 -> batteryDischarging ? 1 : 0;
                case 5 -> 1;
                case 6 -> getUpgradeStats().transformerCount();
                case 7 -> getUpgradeStats().maxInputFePerTick();
                case 8 -> (stored >>> 16) & 0xFFFF;
                case 9 -> (maxCap >>> 16) & 0xFFFF;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> {
                    int hi = ((int) storedFe) & 0xFFFF0000;
                    storedFe = hi | (value & 0xFFFF);
                }
                case 2 -> progressTicks = value;
                case 3 -> maxProgressTicks = Math.max(1, value);
                case 4 -> batteryDischarging = value != 0;
                case 8 -> {
                    int lo = ((int) storedFe) & 0xFFFF;
                    storedFe = ((value & 0xFFFF) << 16) | lo;
                }
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return 10;
        }
    };

    public MintMachineBlockEntity(BlockPos pos, BlockState state) {
        super(MneraForgeRegistries.MINT_MACHINE_BE.get(), pos, state);
        this.sidedItemHandlers = SidedInvWrapper.create(this, Direction.values());
        this.feHandler = LazyOptional.of(this::createFeAdapter);
    }

    // --- Lifecycle ---

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        for (LazyOptional<? extends IItemHandler> h : sidedItemHandlers) {
            h.invalidate();
        }
        feHandler.invalidate();
    }

    @Override
    public void reviveCaps() {
        super.reviveCaps();
        this.sidedItemHandlers = SidedInvWrapper.create(this, Direction.values());
        this.feHandler = LazyOptional.of(this::createFeAdapter);
    }

    // --- Server Tick ---

    public void serverTick(ServerLevel level) {
        long gameTime = level.getGameTime();
        refreshUpgradesIfNeeded();

        tickBatteryDischarge();

        // 2. Pulling / Ejector automation
        int ioPeriod = upgradeStats.overclockerCount() > 0 ? 2 : 5;
        if (gameTime % ioPeriod == 0L) {
            if (hasEjector) {
                ejectOutputSlot(level);
            }
            if (hasPulling) {
                pullInputSlots(level);
            }
        }

        // 3. Minting recipe execution (priority over terminal charging so LV/battery power is never starved)
        int mintReserveFe = tickMinting(level);
        updateActiveState(level, mintReserveFe > 0 && lastTickMinted);

        // 4. Charge mnera:comm_terminal in SLOT_TERMINAL only with surplus FE above active mint demand
        tickTerminalCharging(mintReserveFe);
    }

    /** Accepts a disposable battery or a stack that permits FE extraction. */
    public static boolean isValidBatteryItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getItem() instanceof CommTerminalItem) {
            return false;
        }
        return "mhera:single_use_battery".equals(MneraIds.itemId(stack))
                || stack.getCapability(ForgeCapabilities.ENERGY)
                .map(energy -> energy.canExtract() && energy.getMaxEnergyStored() > 0)
                .orElse(false);
    }

    private void tickBatteryDischarge() {
        batteryDischarging = pullBattery(items.get(SLOT_BATTERY));
        if (batteryDischarging) {
            setChanged();
        }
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

    private void tickTerminalCharging(int mintReserveFe) {
        ItemStack term = items.get(SLOT_TERMINAL);
        long surplusFe = storedFe - Math.max(0, mintReserveFe);
        if (term.isEmpty() || !(term.getItem() instanceof CommTerminalItem) || surplusFe < 1.0) {
            return;
        }
        int charged = CommTerminalItem.chargeFe(term, surplusFe);
        if (charged > 0.0) {
            storedFe = Math.max(0L, storedFe - charged);
            setChanged();
        }
    }

    /**
     * Advances minting for this tick and returns the FE/t reserve required by the queued/active recipe
     * (0 when idle or blocked on output), setting {@link #lastTickMinted} when progress actually advanced.
     */
    private int tickMinting(ServerLevel level) {
        lastTickMinted = false;
        ItemStack in0 = items.get(SLOT_INPUT_0);
        ItemStack in1 = items.get(SLOT_INPUT_1);
        Optional<MintRecipeRegistry.MatchResult> matchOpt = MneraRuntimeData.mintRecipes().findMatch(
                MneraIds.itemId(in0),
                in0.getCount(),
                MneraIds.itemId(in1),
                in1.getCount(),
                MneraIds.ITEM_TAG_MATCHER,
                ModList.get()::isLoaded
        );
        if (matchOpt.isEmpty()) {
            if (progressTicks != 0 || !activeRecipeId.isEmpty()) {
                progressTicks = 0;
                activeRecipeId = "";
                setChanged();
            }
            return 0;
        }

        MintRecipeRegistry.MatchResult match = matchOpt.get();
        MintRecipe recipe = match.recipe();
        ItemStack outputSample = resolveOutputStack(recipe);
        if (outputSample.isEmpty() || !canAcceptOutput(outputSample)) {
            return 0;
        }

        int duration = TriModePowerMath.effectiveMintDurationTicks(recipe.durationTicks(), upgradeStats.overclockerCount());
        if (!recipe.id().equals(activeRecipeId)) {
            activeRecipeId = recipe.id();
            progressTicks = 0;
        }
        if (duration != maxProgressTicks) {
            progressTicks = (int) ((long) progressTicks * duration / Math.max(1, maxProgressTicks));
        }
        maxProgressTicks = duration;
        int fePerTick = TriModePowerMath.mintCharge(
                recipe.energyFe(), recipe.durationTicks(), upgradeStats.overclockerCount(), progressTicks);

        if (storedFe < fePerTick) {
            return fePerTick;
        }

        storedFe -= fePerTick;
        progressTicks++;
        lastTickMinted = true;
        if (progressTicks >= duration) {
            progressTicks = 0;
            if (match.consumeSlot0() > 0) {
                in0.shrink(match.consumeSlot0());
                if (in0.isEmpty()) {
                    items.set(SLOT_INPUT_0, ItemStack.EMPTY);
                }
            }
            if (match.consumeSlot1() > 0) {
                in1.shrink(match.consumeSlot1());
                if (in1.isEmpty()) {
                    items.set(SLOT_INPUT_1, ItemStack.EMPTY);
                }
            }
            ItemStack existingOut = items.get(SLOT_OUTPUT);
            if (existingOut.isEmpty()) {
                items.set(SLOT_OUTPUT, outputSample);
            } else {
                existingOut.grow(outputSample.getCount());
            }
            // Inject newly minted currency face value into Global Money Supply (with CurrencyMintEvent hooks)
            MoneteraForgeSavedData data = MoneteraForgeSavedData.get(level);
            data.economy().recordMinting(
                    recipe,
                    MneraIds.itemId(outputSample),
                    outputSample.getCount(),
                    recipe.totalFaceValue(),
                    false,
                    null,
                    level.getGameTime()
            );
            data.setDirty();
        }
        setChanged();
        return fePerTick;
    }

    private ItemStack resolveOutputStack(MintRecipe recipe) {
        String id = recipe.outputItemId(mod -> ModList.get() != null && ModList.get().isLoaded(mod));
        Item item = MneraIds.getItem(id);
        if (item == null) {
            item = MneraIds.getItem(recipe.outputTender().primaryItemId());
        }
        if (item == null && recipe.outputDenomination() != null) {
            item = MneraIds.getItem(recipe.outputDenomination().mneraItemId());
        }
        return item == null ? ItemStack.EMPTY : new ItemStack(item, recipe.outputCount());
    }

    private boolean canAcceptOutput(ItemStack produced) {
        ItemStack existing = items.get(SLOT_OUTPUT);
        if (existing.isEmpty()) {
            return true;
        }
        return ItemStack.isSameItemSameTags(existing, produced)
                && existing.getCount() + produced.getCount() <= existing.getMaxStackSize();
    }

    private List<ItemStack> upgradeList() {
        List<ItemStack> list = new ArrayList<>(UPGRADE_COUNT);
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            list.add(items.get(SLOT_UPGRADE_START + i));
        }
        return list;
    }

    private void ejectOutputSlot(ServerLevel level) {
        ItemStack out = items.get(SLOT_OUTPUT);
        if (out.isEmpty()) {
            return;
        }
        if (!MheraBridge.matchesEjectorFilter(upgradeList(), out)) {
            return;
        }
        List<Direction> faces = collectUpgradeFaces(true);
        if (faces.isEmpty()) {
            return;
        }
        ItemStack leftover = MneraContainerIo.pushToAdjacent(
                level, worldPosition, faces, out.copy(), be -> be != this
        );
        if (leftover.getCount() != out.getCount()) {
            items.set(SLOT_OUTPUT, leftover);
            setChanged();
        }
    }

    private void pullInputSlots(ServerLevel level) {
        List<Direction> pullFaces = collectUpgradeFaces(false);
        if (pullFaces.isEmpty()) {
            return;
        }
        Set<Direction> excluded = hasEjector
                ? copyToDirSet(collectUpgradeFaces(true))
                : Set.of();
        List<ItemStack> upgs = upgradeList();
        int moved = MneraContainerIo.pullFromAdjacent(
                level,
                worldPosition,
                pullFaces,
                excluded,
                16,
                s -> MneraRuntimeData.mintRecipes().isValidInputItem(
                        MneraIds.itemId(s), MneraIds.ITEM_TAG_MATCHER, ModList.get()::isLoaded
                ) && MheraBridge.matchesPullingFilter(upgs, s),
                be -> be != this,
                this::freeInputCapacity,
                this::insertIntoMintInputs
        );
        if (moved > 0) {
            setChanged();
        }
    }

    private int freeInputCapacity(ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return 0;
        }
        int cap = 0;
        int maxStack = Math.min(getMaxStackSize(), candidate.getMaxStackSize());
        for (int slot : new int[]{SLOT_INPUT_0, SLOT_INPUT_1}) {
            ItemStack cur = items.get(slot);
            if (cur.isEmpty()) {
                cap += maxStack;
            } else if (ItemStack.isSameItemSameTags(cur, candidate)) {
                cap += Math.max(0, Math.min(getMaxStackSize(), cur.getMaxStackSize()) - cur.getCount());
            }
        }
        return cap;
    }

    private ItemStack insertIntoMintInputs(ItemStack stack) {
        ItemStack rem = stack.copy();
        for (int slot : new int[]{SLOT_INPUT_0, SLOT_INPUT_1}) {
            if (rem.isEmpty()) {
                break;
            }
            ItemStack cur = items.get(slot);
            if (cur.isEmpty()) {
                items.set(slot, rem.split(Math.min(rem.getCount(), rem.getMaxStackSize())));
            } else if (ItemStack.isSameItemSameTags(cur, rem)) {
                int add = Math.min(cur.getMaxStackSize() - cur.getCount(), rem.getCount());
                if (add > 0) {
                    cur.grow(add);
                    rem.shrink(add);
                }
            }
        }
        return rem;
    }

    private List<Direction> collectUpgradeFaces(boolean ejector) {
        EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
        HubUpgradeRegistry upgReg = HubUpgradeRegistry.global();
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            ItemStack st = items.get(SLOT_UPGRADE_START + i);
            String id = MneraIds.itemId(st);
            boolean match = ejector
                    ? (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.EJECTOR, id, MneraIds.ITEM_TAG_MATCHER)
                    || upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ADVANCED_EJECTOR, id, MneraIds.ITEM_TAG_MATCHER))
                    : (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.PULLING, id, MneraIds.ITEM_TAG_MATCHER)
                    || upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ADVANCED_PULLING, id, MneraIds.ITEM_TAG_MATCHER));
            if (match) {
                faces.addAll(MheraBridge.resolveUpgradeFaces(st));
            }
        }
        return new ArrayList<>(faces);
    }

    private static Set<Direction> copyToDirSet(List<Direction> dirs) {
        return dirs.isEmpty() ? Set.of() : EnumSet.copyOf(dirs);
    }

    private void updateActiveState(ServerLevel level, boolean active) {
        BlockState state = getBlockState();
        if (state.hasProperty(MintMachineBlock.ACTIVE) && state.getValue(MintMachineBlock.ACTIVE) != active) {
            level.setBlock(worldPosition, state.setValue(MintMachineBlock.ACTIVE, active), Block.UPDATE_CLIENTS);
        }
    }

    /** Current unscaled FE balance. */
    public long getStoredFe() {
        return storedFe;
    }

    public int getMaxCapacityFe() {
        refreshUpgradesIfNeeded();
        return upgradeStats.maxCapacityFe();
    }

    public int getMaxInputFePerTick() {
        refreshUpgradesIfNeeded();
        return upgradeStats.maxInputFePerTick();
    }

    public int getProgressPercent() {
        return maxProgressTicks <= 0 ? 0 : Math.min(100, (progressTicks * 100) / maxProgressTicks);
    }

    public TriModePowerMath.MintUpgradeStats getUpgradeStats() {
        refreshUpgradesIfNeeded();
        return upgradeStats;
    }

    private void refreshUpgradesIfNeeded() {
        if (!upgradesDirty) {
            return;
        }
        int oc = 0;
        int tf = 0;
        int es = 0;
        boolean ej = false;
        boolean pu = false;
        HubUpgradeRegistry upgReg = HubUpgradeRegistry.global();
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            ItemStack st = items.get(SLOT_UPGRADE_START + i);
            if (st.isEmpty()) {
                continue;
            }
            String id = MneraIds.itemId(st);
            if (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.OVERCLOCKER, id, MneraIds.ITEM_TAG_MATCHER)) {
                oc += st.getCount();
            } else if (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.TRANSFORMER, id, MneraIds.ITEM_TAG_MATCHER)) {
                tf += st.getCount();
            } else if (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ENERGY_STORAGE, id, MneraIds.ITEM_TAG_MATCHER)) {
                es += st.getCount();
            } else if (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.EJECTOR, id, MneraIds.ITEM_TAG_MATCHER)
                    || upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ADVANCED_EJECTOR, id, MneraIds.ITEM_TAG_MATCHER)) {
                ej = true;
            } else if (upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.PULLING, id, MneraIds.ITEM_TAG_MATCHER)
                    || upgReg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ADVANCED_PULLING, id, MneraIds.ITEM_TAG_MATCHER)) {
                pu = true;
            }
        }
        this.upgradeStats = TriModePowerMath.computeMintUpgradeStats(oc, tf, es);
        this.hasEjector = ej;
        this.hasPulling = pu;
        this.upgradesDirty = false;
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

    // --- WorldlyContainer & Capabilities ---

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (!remove) {
            if (cap == ForgeCapabilities.ENERGY && side != null) {
                return feHandler.cast();
            }
            if (cap == ForgeCapabilities.ITEM_HANDLER) {
                if (side == null) {
                    return sidedItemHandlers[Direction.UP.ordinal()].cast();
                }
                return sidedItemHandlers[side.ordinal()].cast();
            }
        }
        return super.getCapability(cap, side);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return AUTOMATED_SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction dir) {
        if (slot == SLOT_INPUT_0 || slot == SLOT_INPUT_1) {
            return MneraRuntimeData.mintRecipes().isValidInputItem(
                    MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER, ModList.get()::isLoaded
            );
        }
        if (slot == SLOT_BATTERY) {
            return isValidBatteryItem(stack);
        }
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        if (slot == SLOT_OUTPUT) {
            return true;
        }
        if (slot == SLOT_BATTERY && !stack.isEmpty()) {
            IEnergyStorage itemEnergy = stack.getCapability(ForgeCapabilities.ENERGY).orElse(null);
            if (itemEnergy != null) {
                return itemEnergy.getEnergyStored() <= 0;
            }
            return !isValidBatteryItem(stack);
        }
        return false;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == SLOT_OUTPUT) {
            return false;
        }
        if (slot == SLOT_TERMINAL) {
            return stack.getItem() instanceof CommTerminalItem;
        }
        if (slot >= SLOT_UPGRADE_START && slot < TOTAL_SLOTS) {
            return TriModePowerMath.isSupportedMintUpgrade(MneraIds.itemId(stack), MneraIds.ITEM_TAG_MATCHER);
        }
        if (slot == SLOT_BATTERY) {
            return isValidBatteryItem(stack);
        }
        return true;
    }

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
            if (slot >= SLOT_UPGRADE_START) {
                upgradesDirty = true;
            }
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack removed = ContainerHelper.takeItem(items, slot);
        if (!removed.isEmpty() && slot >= SLOT_UPGRADE_START) {
            upgradesDirty = true;
        }
        return removed;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (!stack.isEmpty() && stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        if (slot >= SLOT_UPGRADE_START) {
            upgradesDirty = true;
        }
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return level != null && level.getBlockEntity(worldPosition) == this
                && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
    }

    @Override
    public void clearContent() {
        items.clear();
        upgradesDirty = true;
    }

    // --- MenuProvider & NBT ---

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mnera.mint_machine");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inv, Player player) {
        return new MintMachineMenu(containerId, inv, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, items);
        tag.putLong("fe", storedFe);
        tag.putInt("Progress", progressTicks);
        tag.putInt("MaxProgress", maxProgressTicks);
        tag.putString("RecipeId", activeRecipeId);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        items.clear();
        ContainerHelper.loadAllItems(tag, items);
        storedFe = Math.max(0L, tag.getLong("fe"));
        batteryDischarging = false;
        progressTicks = Math.max(0, tag.getInt("Progress"));
        maxProgressTicks = Math.max(1, tag.getInt("MaxProgress"));
        activeRecipeId = tag.getString("RecipeId");
        upgradesDirty = true;
    }
}
