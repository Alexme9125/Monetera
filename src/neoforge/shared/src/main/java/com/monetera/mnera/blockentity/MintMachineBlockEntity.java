package com.monetera.mnera.blockentity;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.commerce.HubUpgradeRegistry;
import com.monetera.mnera.block.MintMachineBlock;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MintRecipeRegistry;
import com.monetera.mnera.core.FeInput;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.item.CommTerminalItem;
import com.monetera.mnera.menu.MintMachineMenu;
import com.monetera.mnera.platform.MneraBlockEntityBase;
import com.monetera.mnera.platform.MneraItemAccess;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.world.MneraDataLoader;
import com.monetera.mnera.world.MneraWorldManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * BlockEntity for the Industrial Minting Machine ({@code mnera:mint_machine}).
 *
 * <p>Slots:
 * <ul>
 *   <li>{@code 0, 1}: Metal/Alloy input slots (order-independent)</li>
 *   <li>{@code 2}: Minted coin output slot</li>
 *   <li>{@code 3}: Vanilla solid fuel or battery discharge slot</li>
 *   <li>{@code 4}: Communication Terminal charging slot</li>
 *   <li>{@code 5..8}: 4 optional machine upgrade slots</li>
 * </ul>
 */
public final class MintMachineBlockEntity extends MneraBlockEntityBase
        implements WorldlyContainer, MenuProvider {

    public static final int SLOT_INPUT_0 = 0;
    public static final int SLOT_INPUT_1 = 1;
    public static final int SLOT_OUTPUT = 2;
    /** Slot 3: Electric battery discharge slot (batteries or FE items; no solid fuel). */
    public static final int SLOT_FUEL = 3;
    public static final int SLOT_BATTERY = SLOT_FUEL;
    public static final int SLOT_TERMINAL = 4;
    public static final int SLOT_UPGRADE_START = 5;
    public static final int UPGRADE_COUNT = 4;
    public static final int INVENTORY_SIZE = 9;

    public static final int DATA_COUNT = 10;

    private static final int[] SLOTS_TOP = {SLOT_INPUT_0, SLOT_INPUT_1};
    private static final int[] SLOTS_SIDES = {SLOT_INPUT_0, SLOT_INPUT_1, SLOT_FUEL};
    private static final int[] SLOTS_BOTTOM = {SLOT_OUTPUT, SLOT_FUEL};

    private final NonNullList<ItemStack> items = NonNullList.withSize(INVENTORY_SIZE, ItemStack.EMPTY);
    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, value -> storedFe = value,
            () -> this.upgradeStats.maxCapacityFe(), () -> this.upgradeStats.maxInputFePerTick());
    /** Every face accesses the same transaction journal. */
    public final MneraNative.FePort fePort = new MneraNative.FePort(input, this);
    private int progressTicks = 0;
    private int totalTicks = 80;
    private boolean batteryDischarging = false;
    private String activeRecipeId = "";
    private int ioTickCounter = 0;
    private int pendingMintFePerTick = 0;
    private boolean removalProcessed = false;
    private TriModePowerMath.MintUpgradeStats upgradeStats =
            TriModePowerMath.computeMintUpgradeStats(0, 0, 0);

    private final ContainerData containerData = new ContainerData() {
        @Override
        public int get(int index) {
            int fe = (int) storedFe;
            int cap = upgradeStats.maxCapacityFe();
            return switch (index) {
                case 0 -> fe & 0xFFFF;
                case 1 -> cap & 0xFFFF;
                case 2 -> progressTicks;
                case 3 -> totalTicks;
                case 4 -> batteryDischarging ? 1 : 0;
                case 5 -> batteryDischarging ? 1 : 0;
                case 6 -> upgradeStats.transformerCount();
                case 7 -> upgradeStats.maxInputFePerTick();
                case 8 -> (fe >>> 16) & 0xFFFF;
                case 9 -> (cap >>> 16) & 0xFFFF;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> {
                    int hi = ((int) storedFe) & 0xFFFF0000;
                    storedFe = Math.max(0, hi | (value & 0xFFFF));
                }
                case 2 -> progressTicks = Math.max(0, value);
                case 3 -> totalTicks = Math.max(1, value);
                case 4 -> batteryDischarging = value != 0;
                case 8 -> {
                    int lo = ((int) storedFe) & 0xFFFF;
                    storedFe = Math.max(0, ((value & 0xFFFF) << 16) | lo);
                }
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    public MintMachineBlockEntity(BlockPos pos, BlockState state) {
        super(MneraRegistries.MINT_MACHINE_BE.get(), pos, state);
    }

    /** Returns current minting progress in ticks. */
    public int progress() {
        return progressTicks;
    }

    /** Returns total ticks required for the active minting cycle. */
    public int maxProgress() {
        return totalTicks;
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
        refreshUpgrades();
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

    /** Server-side per-tick logic driving pure-electric power, minting, terminal charging, and upgrades. */
    public void serverTick(ServerLevel level) {
        refreshUpgrades();

        boolean dirty = false;

        // 1. Slot 3 electric battery discharge (FE energy item; NO solid fuel)
        dirty |= tickBatteryDischarge();

        // 2. Process minting recipe FIRST so active minting is never starved by slot 4 charging
        boolean working = tickMinting(level);
        if (working) {
            dirty = true;
        }

        // 3. Charge Communication Terminal in slot 4 using surplus FE above next-tick mint demand
        dirty |= tickTerminalCharging(pendingMintFePerTick);

        // 4. Optional ejector / pulling upgrade automation
        tickUpgradeAutomation(level);

        // 5. Update ACTIVE blockstate for glowing animated front texture
        BlockState state = getBlockState();
        if (!isRemoved() && state.hasProperty(MintMachineBlock.ACTIVE)
                && state.getValue(MintMachineBlock.ACTIVE) != working) {
            level.setBlock(worldPosition, state.setValue(MintMachineBlock.ACTIVE, working), Block.UPDATE_CLIENTS);
        }

        if (dirty) {
            setChanged();
        }
    }

    private boolean tickBatteryDischarge() {
        batteryDischarging = pullBattery(items.get(SLOT_FUEL));
        return batteryDischarging;
    }

    private boolean isAcceptedBattery(ItemStack stack) {
        return stack != null && !stack.isEmpty() && !(stack.getItem() instanceof CommTerminalItem)
                && ("mhera:single_use_battery".equals(MneraNative.itemId(stack))
                        || MneraNative.canDischargeFeItem(stack));
    }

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

    private boolean tickTerminalCharging(int reserveFeForMinting) {
        ItemStack term = items.get(SLOT_TERMINAL);
        double surplusFe = storedFe - Math.max(0, reserveFeForMinting);
        if (term.isEmpty() || !(term.getItem() instanceof CommTerminalItem) || surplusFe < 1.0) {
            return false;
        }
        long transfer = TriModePowerMath.computeChargeTransferFe(
                (long) Math.floor(surplusFe),
                CommTerminalItem.getEnergyFe(term),
                TriModePowerMath.TERMINAL_MAX_CAPACITY_FE,
                TriModePowerMath.TERMINAL_CHARGE_RATE_FE_PER_TICK
        );
        if (transfer > 0L) {
            int accepted = CommTerminalItem.chargeFe(term, (int) transfer);
            if (accepted > 0) {
                storedFe = Math.max(0L, storedFe - accepted);
                return true;
            }
        }
        return false;
    }

    private boolean tickMinting(ServerLevel level) {
        pendingMintFePerTick = 0;
        ItemStack in0 = items.get(SLOT_INPUT_0);
        ItemStack in1 = items.get(SLOT_INPUT_1);
        Optional<MintRecipeRegistry.MatchResult> matchOpt = MneraDataLoader.mintRecipes().findMatch(
                MneraNative.itemId(in0),
                in0.getCount(),
                MneraNative.itemId(in1),
                in1.getCount(),
                MneraNative::itemIdHasTag,
                ModList.get()::isLoaded
        );

        if (matchOpt.isEmpty()) {
            if (progressTicks != 0 || !activeRecipeId.isEmpty()) {
                progressTicks = 0;
                activeRecipeId = "";
                setChanged();
            }
            return false;
        }

        MintRecipeRegistry.MatchResult match = matchOpt.get();
        MintRecipe recipe = match.recipe();
        String outputId = recipe.outputItemId(MneraNative::isModLoaded);
        ItemStack expectedOut = MneraNative.stack(outputId, recipe.outputCount());
        if (expectedOut.isEmpty() || !canAcceptOutput(expectedOut)) {
            return false;
        }

        if (!recipe.id().equals(activeRecipeId)) {
            activeRecipeId = recipe.id();
            progressTicks = 0;
        }

        int oc = upgradeStats.overclockerCount();
        int effTicks = TriModePowerMath.effectiveMintDurationTicks(recipe.durationTicks(), oc);
        if (totalTicks != effTicks) {
            progressTicks = (int) ((long) progressTicks * effTicks / Math.max(1, totalTicks));
        }
        int fePerTick = TriModePowerMath.mintCharge(recipe.energyFe(), recipe.durationTicks(), oc, progressTicks);
        totalTicks = effTicks;
        pendingMintFePerTick = fePerTick;

        if (storedFe < fePerTick) {
            return false;
        }

        storedFe = Math.max(0L, storedFe - fePerTick);
        progressTicks++;
        if (progressTicks >= effTicks) {
            progressTicks = 0;
            // Consume exact ingredient quantities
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
            // Place minted coins in output slot
            ItemStack existingOut = items.get(SLOT_OUTPUT);
            if (existingOut.isEmpty()) {
                items.set(SLOT_OUTPUT, expectedOut);
            } else {
                existingOut.grow(expectedOut.getCount());
            }
            // Inject newly minted currency face value into global MacroEconomyEngine (firing CurrencyMintEvent)!
            MneraWorldManager.recordCoinsMinted(level, recipe, outputId, expectedOut.getCount(), false, null);
            setChanged();
        }
        return true;
    }

    private boolean canAcceptOutput(ItemStack produced) {
        ItemStack out = items.get(SLOT_OUTPUT);
        if (out.isEmpty()) {
            return true;
        }
        return ItemStack.isSameItemSameComponents(out, produced)
                && out.getCount() + produced.getCount() <= Math.min(getMaxStackSize(), out.getMaxStackSize());
    }

    private void tickUpgradeAutomation(ServerLevel level) {
        if (!MheraSoftBridge.isMheraLoaded()) {
            return;
        }
        ioTickCounter++;
        int interval = Math.max(2, 10 - upgradeStats.overclockerCount() * 2);
        if (ioTickCounter < interval) {
            return;
        }
        ioTickCounter = 0;

        List<ItemStack> upgrades = new ArrayList<>(UPGRADE_COUNT);
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            ItemStack u = items.get(SLOT_UPGRADE_START + i);
            if (!u.isEmpty()) {
                upgrades.add(u);
            }
        }
        if (upgrades.isEmpty()) {
            return;
        }

        // Ejector upgrade: push minted coins from SLOT_OUTPUT
        List<Direction> ejectFaces = MheraSoftBridge.resolveEjectorFaces(upgrades);
        ItemStack out = items.get(SLOT_OUTPUT);
        if (!ejectFaces.isEmpty() && !out.isEmpty() && MheraSoftBridge.matchesUpgradeFilter(upgrades, true, out)) {
            for (Direction dir : ejectFaces) {
                if (out.isEmpty()) {
                    break;
                }
                int pushed = MneraItemAccess.push(level, worldPosition.relative(dir), dir.getOpposite(), out);
                if (pushed > 0) {
                    out.shrink(pushed);
                    if (out.isEmpty()) {
                        items.set(SLOT_OUTPUT, ItemStack.EMPTY);
                    }
                    setChanged();
                }
            }
        }

        // Pulling upgrade: pull valid minting ingredients into SLOT_INPUT_0 / SLOT_INPUT_1
        List<Direction> pullFaces = MheraSoftBridge.resolvePullingFaces(upgrades);
        if (!pullFaces.isEmpty()) {
            for (Direction dir : pullFaces) {
                BlockPos neighbor = worldPosition.relative(dir);
                ItemStack pulled = MneraItemAccess.pullCapped(
                        level,
                        neighbor,
                        dir.getOpposite(),
                        16,
                        stack -> {
                            if (!MheraSoftBridge.matchesUpgradeFilter(upgrades, false, stack)
                                    || !MneraDataLoader.mintRecipes().isValidInputItem(
                                            MneraNative.itemId(stack),
                                            MneraNative::itemIdHasTag,
                                            ModList.get()::isLoaded
                                    )) {
                                return 0;
                            }
                            return freeInputCapacity(stack);
                        }
                );
                if (!pulled.isEmpty()) {
                    ItemStack leftover = insertIntoInputSlots(pulled);
                    if (!leftover.isEmpty()) {
                        int returned = MneraItemAccess.push(level, neighbor, dir.getOpposite(), leftover);
                        int unreturned = leftover.getCount() - returned;
                        if (unreturned > 0) {
                            net.minecraft.world.Containers.dropItemStack(
                                    level,
                                    worldPosition.getX() + 0.5,
                                    worldPosition.getY() + 0.5,
                                    worldPosition.getZ() + 0.5,
                                    leftover.copyWithCount(unreturned)
                            );
                        }
                    }
                    setChanged();
                    break;
                }
            }
        }
    }

    private int freeInputCapacity(ItemStack sample) {
        if (sample == null || sample.isEmpty()) {
            return 0;
        }
        int stackMax = Math.max(1, Math.min(getMaxStackSize(), sample.getMaxStackSize()));
        int free = 0;
        for (int slot : SLOTS_TOP) {
            ItemStack existing = items.get(slot);
            if (existing.isEmpty()) {
                free += stackMax;
            } else if (ItemStack.isSameItemSameComponents(existing, sample)) {
                int slotMax = Math.min(stackMax, existing.getMaxStackSize());
                if (existing.getCount() < slotMax) {
                    free += slotMax - existing.getCount();
                }
            }
        }
        return free;
    }

    private ItemStack insertIntoInputSlots(ItemStack stack) {
        ItemStack rem = stack.copy();
        for (int slot : SLOTS_TOP) {
            if (rem.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack existing = items.get(slot);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, rem)) {
                int space = existing.getMaxStackSize() - existing.getCount();
                if (space > 0) {
                    int move = Math.min(space, rem.getCount());
                    existing.grow(move);
                    rem.shrink(move);
                }
            }
        }
        for (int slot : SLOTS_TOP) {
            if (rem.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (items.get(slot).isEmpty()) {
                int move = Math.min(rem.getMaxStackSize(), rem.getCount());
                items.set(slot, rem.split(move));
            }
        }
        return rem;
    }

    /** Recomputes overclocker, transformer, and energy storage stats from slots 5..8 via HubUpgradeRegistry. */
    public void refreshUpgrades() {
        int oc = 0;
        int tf = 0;
        int es = 0;
        HubUpgradeRegistry reg = HubUpgradeRegistry.global();
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            ItemStack stack = items.get(SLOT_UPGRADE_START + i);
            if (stack.isEmpty()) {
                continue;
            }
            String id = MneraNative.itemId(stack);
            if (reg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.OVERCLOCKER, id, MneraNative::itemIdHasTag)) {
                oc += stack.getCount();
            } else if (reg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.TRANSFORMER, id, MneraNative::itemIdHasTag)) {
                tf += stack.getCount();
            } else if (reg.hasRole(HubUpgradeRegistry.MachineTarget.MINT_MACHINE, HubUpgradeRegistry.UpgradeRole.ENERGY_STORAGE, id, MneraNative::itemIdHasTag)) {
                es += stack.getCount();
            }
        }
        upgradeStats = TriModePowerMath.computeMintUpgradeStats(oc, tf, es);
    }

    public int computeComparatorSignal() {
        ItemStack out = items.get(SLOT_OUTPUT);
        if (out.isEmpty()) {
            return 0;
        }
        return Math.min(15, Mth.floor((float) out.getCount() / (float) out.getMaxStackSize() * 14.0F) + 1);
    }

    public int getProgressPercent() {
        return totalTicks <= 0 ? 0 : Mth.clamp((progressTicks * 100) / totalTicks, 0, 100);
    }

    public void sendSyncTo(ServerPlayer player) {
        // Synced automatically via ContainerData in MintMachineMenu
    }

    /** Current unscaled FE balance. */
    public long storedFe() { return storedFe; }

    /** Includes the preserved balance when a storage upgrade is removed. */
    public long maxCapacityFe() { return input.capacity(); }

    // --- WorldlyContainer ---

    @Override
    public int[] getSlotsForFace(Direction side) {
        if (side == Direction.DOWN) {
            return SLOTS_BOTTOM;
        }
        if (side == Direction.UP) {
            return SLOTS_TOP;
        }
        return SLOTS_SIDES;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction dir) {
        if (slot == SLOT_INPUT_0 || slot == SLOT_INPUT_1) {
            return MneraDataLoader.mintRecipes().isValidInputItem(
                    MneraNative.itemId(stack), MneraNative::itemIdHasTag, ModList.get()::isLoaded
            );
        }
        if (slot == SLOT_FUEL) {
            return isAcceptedBattery(stack);
        }
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return slot == SLOT_OUTPUT || (slot == SLOT_FUEL && !isAcceptedBattery(stack));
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
            if (slot >= SLOT_UPGRADE_START) {
                refreshUpgrades();
            }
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
        if (slot >= SLOT_UPGRADE_START) {
            refreshUpgrades();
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
        refreshUpgrades();
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == SLOT_OUTPUT) {
            return false;
        }
        if (slot == SLOT_TERMINAL) {
            return stack.getItem() instanceof CommTerminalItem;
        }
        if (slot >= SLOT_UPGRADE_START) {
            return TriModePowerMath.isSupportedMintUpgrade(MneraNative.itemId(stack), MneraNative::itemIdHasTag);
        }
        if (slot == SLOT_FUEL) {
            return isAcceptedBattery(stack);
        }
        return true;
    }

    // --- MenuProvider ---

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mnera.mint_machine");
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory playerInventory, Player player) {
        return new MintMachineMenu(syncId, playerInventory, this, containerData);
    }

    // --- Persistence ---

    @Override
    protected void saveMachineTag(CompoundTag tag) {
        tag.putLong("fe", storedFe);
        tag.putInt("progress", progressTicks);
        tag.putInt("total_ticks", totalTicks);
        tag.putString("recipe_id", activeRecipeId);
    }

    @Override
    protected void loadMachineTag(CompoundTag tag) {
        storedFe = Math.max(0L, MneraNbt.getLong(tag, "fe", 0L));
        progressTicks = Math.max(0, MneraNbt.getInt(tag, "progress", 0));
        totalTicks = Math.max(1, MneraNbt.getInt(tag, "total_ticks", 80));
        activeRecipeId = MneraNbt.getString(tag, "recipe_id", "");
        refreshUpgrades();
    }
}
