package com.monetera.mnera.blockentity;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.menu.CooperationHubMenu;
import com.monetera.mnera.platform.MneraBlockEntityBase;
import com.monetera.mnera.platform.MneraChunkTickets;
import com.monetera.mnera.platform.MneraItemAccess;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.platform.MneraNbt;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.world.MneraWorldManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * BlockEntity for the Village Cooperation Hub ({@code mnera:cooperation_hub}).
 *
 * <p>Its {@link WorldlyContainer} exposes the 1,000-slot dual-zone {@link CooperationHubStorage}
 * stored inside {@code MoneteraSavedData} for this Hub's bound village:
 * <ul>
 *   <li>Slots {@code 0..499} (Inbound): external INSERT ONLY (hoppers, pipes, Transitera Smart Port / Cargo Station, Machinera puller)</li>
 *   <li>Slots {@code 500..999} (Outbound): external EXTRACT ONLY (zero loop-back!)</li>
 * </ul>
 * Local non-piped slots (3): {@code 0} physical cash slot, {@code 1..2} upgrade slots
 * ({@code #mnera:hub_chunk_loader_upgrades} for 3x3 forced chunk loading + Machinera pulling/ejector upgrades).
 */
public final class CooperationHubBlockEntity extends MneraBlockEntityBase
        implements WorldlyContainer, MenuProvider {

    public static final int LOCAL_SLOT_CASH = 0;
    public static final int LOCAL_SLOT_UPGRADE_0 = 1;
    public static final int LOCAL_SLOT_UPGRADE_1 = 2;
    public static final int LOCAL_INVENTORY_SIZE = 3;

    private static final int[] ALL_WAREHOUSE_SLOTS;

    static {
        ALL_WAREHOUSE_SLOTS = new int[CooperationHubStorage.TOTAL_SLOTS];
        for (int i = 0; i < CooperationHubStorage.TOTAL_SLOTS; i++) {
            ALL_WAREHOUSE_SLOTS[i] = i;
        }
    }

    private final NonNullList<ItemStack> localItems = NonNullList.withSize(LOCAL_INVENTORY_SIZE, ItemStack.EMPTY);
    private UUID villageId = null;
    private boolean chunkLoaderActive = false;
    private ChunkPos heldChunkCenter = null;
    private int ioTickCounter = 0;
    private boolean removalProcessed = false;
    private final Map<Integer, ItemStack> liveSlotCache = new HashMap<>();
    private long cachedStorageRevision = Long.MIN_VALUE;
    private boolean flushingLiveCache = false;

    /** Dedicated local Container for GUI cash + 2 upgrade slots (isolated from external pipe I/O). */
    private final Container localContainer = new Container() {
        @Override
        public int getContainerSize() {
            return LOCAL_INVENTORY_SIZE;
        }

        @Override
        public boolean isEmpty() {
            for (ItemStack s : localItems) {
                if (!s.isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return localItems.get(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack taken = ContainerHelper.removeItem(localItems, slot, amount);
            if (!taken.isEmpty()) {
                setChanged();
            }
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return ContainerHelper.takeItem(localItems, slot);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            localItems.set(slot, stack);
            if (stack.getCount() > getMaxStackSize()) {
                stack.setCount(getMaxStackSize());
            }
            setChanged();
        }

        @Override
        public void setChanged() {
            CooperationHubBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return CooperationHubBlockEntity.this.stillValid(player);
        }

        @Override
        public void clearContent() {
            localItems.clear();
            setChanged();
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (slot == LOCAL_SLOT_CASH) {
                return LegalTenderRegistry.global().isDepositable(MneraNative.itemId(stack));
            }
            return TriModePowerMath.isSupportedHubUpgrade(MneraNative.itemId(stack), MneraNative::itemIdHasTag);
        }
    };

    public CooperationHubBlockEntity(BlockPos pos, BlockState state) {
        super(MneraRegistries.COOPERATION_HUB_BE.get(), pos, state);
    }

    public UUID getVillageId() {
        return villageId;
    }

    public void setVillageId(UUID villageId) {
        this.villageId = villageId;
        setChanged();
    }

    public Container localContainer() {
        return localContainer;
    }

    public boolean isChunkLoaderActive() {
        return chunkLoaderActive;
    }

    /** Resolves or links the {@link VillageRecord} associated with this Hub. */
    public VillageRecord resolveVillage(ServerLevel level) {
        if (villageId != null) {
            Optional<VillageRecord> existing = MneraWorldManager.getVillage(level, villageId);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        Optional<VillageRecord> byPos = MneraWorldManager.findVillageByHubPos(level, worldPosition);
        if (byPos.isPresent()) {
            this.villageId = byPos.get().getVillageId();
            setChanged();
            return byPos.get();
        }
        return null;
    }

    private CooperationHubStorage resolveStorage() {
        if (level instanceof ServerLevel serverLevel) {
            VillageRecord village = resolveVillage(serverLevel);
            if (village != null) {
                return village.getStorage();
            }
        }
        return null;
    }

    @Override
    protected NonNullList<ItemStack> inventoryItems() {
        return localItems;
    }

    @Override
    public void setRemoved() {
        flushLiveSlotCache();
        if (level instanceof ServerLevel serverLevel && removalProcessed) {
            releaseChunkTickets(serverLevel);
        }
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        flushLiveSlotCache();
        // Keep 3x3 chunk-loader tickets active across chunk unload / server restart;
        // tickets are released only when the upgrade is removed or the Hub block is removed.
        super.onChunkUnloaded();
    }

    @Override
    protected void onBeforeRemove(ServerLevel level, BlockPos pos) {
        if (removalProcessed) {
            return;
        }
        removalProcessed = true;
        flushLiveSlotCache();
        releaseChunkTickets(level);
        VillageRecord village = resolveVillage(level);
        boolean isAuthoritativeHub = village != null
                && MneraNative.dimensionId(level).equals(village.getDimensionId())
                && village.getHubPos().x() == pos.getX()
                && village.getHubPos().y() == pos.getY()
                && village.getHubPos().z() == pos.getZ();
        if (isAuthoritativeHub) {
            boolean dirty = false;
            if (village.isChunkLoaderInstalled()) {
                village.setChunkLoaderInstalled(false);
                dirty = true;
            }
            if (village.isHubDeployed()) {
                village.setHubDeployed(false);
                dirty = true;
            }
            if (dirty) {
                MneraWorldManager.markDirty(level);
            }
        }
        // Drop only local cash & upgrade items; the 1,000-slot warehouse remains safely in MoneteraSavedData!
        Containers.dropContents(level, pos, localItems);
        for (int i = 0; i < localItems.size(); i++) {
            localItems.set(i, ItemStack.EMPTY);
        }
    }

    /** Server-side tick: maintains 3x3 chunk tickets and optional Machinera ejector/pulling automation. */
    public long[] offerMunicipalService(long fe, int waterMb, long gameTick) {
        if (!(level instanceof ServerLevel server) || villageId == null || isRemoved()
                || server.getGameTime() != gameTick) return new long[2];
        var data = MneraWorldManager.getData(server);
        var village = data.getVillage(villageId).orElse(null);
        if (village == null || !village.district().supply.enabled()) return new long[2];
        var center = village.getHubPos();
        if (center.x() != worldPosition.getX() || center.y() != worldPosition.getY()
                || center.z() != worldPosition.getZ()) return new long[2];
        long[] accepted = village.district().supply.offer(village, gameTick, fe, waterMb);
        data.setDirty();
        return accepted;
    }

    public void serverTick(ServerLevel level) {
        offerMunicipalService(0, 0, level.getGameTime());
        flushLiveSlotCache();

        // 1. Chunk Loading Upgrade (#mnera:hub_chunk_loader_upgrades / SPI) -> 3x3 forced chunk loading
        boolean hasChunkUpgrade = hasChunkLoadingUpgrade();
        VillageRecord village = resolveVillage(level);
        if (village != null && village.isChunkLoaderInstalled() != hasChunkUpgrade) {
            village.setChunkLoaderInstalled(hasChunkUpgrade);
            MneraWorldManager.markDirty(level);
        }
        if (hasChunkUpgrade && !chunkLoaderActive) {
            ChunkPos center = new ChunkPos(worldPosition.getX() >> 4, worldPosition.getZ() >> 4);
            MneraChunkTickets.holdArea3x3(level, center);
            chunkLoaderActive = true;
            heldChunkCenter = center;
        } else if (!hasChunkUpgrade && chunkLoaderActive) {
            releaseChunkTickets(level);
        }

        // 2. Optional IC2 ejector (Outbound -> neighbor) and pulling (neighbor -> Inbound)
        ioTickCounter++;
        if (ioTickCounter >= 10) {
            ioTickCounter = 0;
            tickMheraUpgradeAutomation(level);
        }
    }

    public boolean hasChunkLoadingUpgrade() {
        for (int i = LOCAL_SLOT_UPGRADE_0; i <= LOCAL_SLOT_UPGRADE_1; i++) {
            ItemStack s = localItems.get(i);
            if (!s.isEmpty() && TriModePowerMath.isHubChunkLoaderUpgrade(
                    MneraNative.itemId(s), MneraNative::itemIdHasTag)) {
                return true;
            }
        }
        return false;
    }

    private void releaseChunkTickets(ServerLevel level) {
        if (chunkLoaderActive && heldChunkCenter != null) {
            MneraChunkTickets.releaseArea3x3(level, heldChunkCenter);
            chunkLoaderActive = false;
            heldChunkCenter = null;
        }
    }

    private void tickMheraUpgradeAutomation(ServerLevel level) {
        if (!MheraSoftBridge.isMheraLoaded()) {
            return;
        }
        VillageRecord village = resolveVillage(level);
        if (village == null) {
            return;
        }
        List<ItemStack> upgrades = new ArrayList<>(2);
        for (int i = LOCAL_SLOT_UPGRADE_0; i <= LOCAL_SLOT_UPGRADE_1; i++) {
            if (!localItems.get(i).isEmpty()) {
                upgrades.add(localItems.get(i));
            }
        }
        if (upgrades.isEmpty()) {
            return;
        }

        CooperationHubStorage storage = village.getStorage();
        var registries = level.registryAccess();

        // Ejector: extract strictly from Outbound (500..999) and push to configured faces
        List<Direction> ejectFaces = MheraSoftBridge.resolveEjectorFaces(upgrades);
        if (!ejectFaces.isEmpty()) {
            int budget = 32;
            for (int slot = CooperationHubStorage.OUTBOUND_START;
                 slot < CooperationHubStorage.OUTBOUND_END_EXCLUSIVE && budget > 0;
                 slot++) {
                Optional<SlotStack> opt = storage.getSlot(slot);
                if (opt.isEmpty()) {
                    continue;
                }
                ItemStack candidate = MneraNative.fromSlotStack(opt.get(), registries);
                if (candidate.isEmpty() || !MheraSoftBridge.matchesUpgradeFilter(upgrades, true, candidate)) {
                    continue;
                }
                int offerCount = Math.min(candidate.getCount(), budget);
                ItemStack offer = candidate.copyWithCount(offerCount);
                for (Direction dir : ejectFaces) {
                    if (offer.isEmpty()) {
                        break;
                    }
                    BlockPos neighbor = worldPosition.relative(dir);
                    if (level.getBlockEntity(neighbor) instanceof CooperationHubBlockEntity) {
                        continue;
                    }
                    int pushed = MneraItemAccess.push(level, neighbor, dir.getOpposite(), offer);
                    if (pushed > 0) {
                        storage.extractExternal(slot, pushed, false);
                        offer.shrink(pushed);
                        budget -= pushed;
                        MneraWorldManager.markDirty(level);
                    }
                }
            }
        }

        // Pulling: pull from configured faces strictly into Inbound (0..499)
        List<Direction> pullFaces = MheraSoftBridge.resolvePullingFaces(upgrades);
        if (!pullFaces.isEmpty()) {
            int budget = 32;
            for (Direction dir : pullFaces) {
                if (budget <= 0) {
                    break;
                }
                BlockPos neighbor = worldPosition.relative(dir);
                if (level.getBlockEntity(neighbor) instanceof CooperationHubBlockEntity) {
                    continue;
                }
                final int pullBudget = budget;
                ItemStack pulled = MneraItemAccess.pullCapped(
                        level,
                        neighbor,
                        dir.getOpposite(),
                        pullBudget,
                        stack -> {
                            if (!MheraSoftBridge.matchesUpgradeFilter(upgrades, false, stack)) {
                                return 0;
                            }
                            SlotStack ss = MneraNative.toSlotStack(stack, registries);
                            return ss == null ? 0 : storage.maxInboundInsert(
                                    ss.itemId(), pullBudget, ss.nbtJson(), stack.getMaxStackSize()
                            );
                        }
                );
                if (!pulled.isEmpty()) {
                    SlotStack ss = MneraNative.toSlotStack(pulled, registries);
                    if (ss != null) {
                        int rem = storage.insertExternal(
                                ss.itemId(), ss.count(), ss.nbtJson(), pulled.getMaxStackSize(), false
                        );
                        budget -= (pulled.getCount() - rem);
                        if (rem > 0) {
                            ItemStack leftover = pulled.copyWithCount(rem);
                            int returned = MneraItemAccess.push(level, neighbor, dir.getOpposite(), leftover);
                            int unreturned = rem - returned;
                            if (unreturned > 0) {
                                net.minecraft.world.Containers.dropItemStack(
                                        level,
                                        worldPosition.getX() + 0.5,
                                        worldPosition.getY() + 0.5,
                                        worldPosition.getZ() + 0.5,
                                        pulled.copyWithCount(unreturned)
                                );
                            }
                        }
                        MneraWorldManager.markDirty(level);
                    }
                }
            }
        }
    }

    public int computeComparatorSignal(ServerLevel level) {
        VillageRecord village = resolveVillage(level);
        if (village == null) {
            return 0;
        }
        int used = village.getStorage().getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND);
        return used <= 0 ? 0 : Math.min(15, 1 + (used * 14) / CooperationHubStorage.OUTBOUND_SLOTS);
    }

    public void sendSyncTo(ServerPlayer player) {
        if (level instanceof ServerLevel serverLevel) {
            MneraWorldManager.sendHubSync(player, serverLevel, worldPosition, this);
        }
    }

    // --- WorldlyContainer (1,000-slot SavedData dual-zone warehouse) ---

    @Override
    public int[] getSlotsForFace(Direction side) {
        return ALL_WAREHOUSE_SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return CooperationHubStorage.Zone.INBOUND.containsSlot(slot);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return CooperationHubStorage.Zone.OUTBOUND.containsSlot(slot);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return CooperationHubStorage.Zone.INBOUND.containsSlot(slot);
    }

    @Override
    public int getContainerSize() {
        return CooperationHubStorage.TOTAL_SLOTS;
    }

    /**
     * Commits any in-place mutations made by vanilla hoppers or external containers onto cached
     * {@link ItemStack} instances returned by {@link #getItem(int)} back into
     * {@link CooperationHubStorage} (fixes RT-04 / T-07 hopper stack merge loss).
     */
    private void flushLiveSlotCache() {
        if (flushingLiveCache || liveSlotCache.isEmpty() || level == null) {
            return;
        }
        flushingLiveCache = true;
        try {
            CooperationHubStorage storage = resolveStorage();
            if (storage == null) {
                liveSlotCache.clear();
                cachedStorageRevision = Long.MIN_VALUE;
                return;
            }
            if (storage.getRevision() != cachedStorageRevision) {
                liveSlotCache.clear();
                cachedStorageRevision = storage.getRevision();
                return;
            }
            boolean mutated = false;
            var registries = level.registryAccess();
            for (Map.Entry<Integer, ItemStack> entry : new ArrayList<>(liveSlotCache.entrySet())) {
                int slot = entry.getKey();
                ItemStack cached = entry.getValue();
                Optional<SlotStack> storedOpt = storage.getSlot(slot);
                if (cached == null || cached.isEmpty()) {
                    if (storedOpt.isPresent()) {
                        storage.setSlotRaw(slot, null);
                        mutated = true;
                    }
                    liveSlotCache.remove(slot);
                } else {
                    SlotStack live = MneraNative.toSlotStack(cached, registries);
                    boolean needsWrite = live != null && (storedOpt.isEmpty()
                            || storedOpt.get().count() != live.count()
                            || !storedOpt.get().itemId().equals(live.itemId())
                            || !storedOpt.get().nbtJson().equals(live.nbtJson()));
                    if (needsWrite) {
                        storage.setSlotRaw(slot, live);
                        mutated = true;
                    }
                }
            }
            liveSlotCache.clear();
            cachedStorageRevision = storage.getRevision();
            if (mutated && level instanceof ServerLevel serverLevel) {
                MneraWorldManager.markDirty(serverLevel);
            }
        } finally {
            flushingLiveCache = false;
        }
    }

    @Override
    public void setChanged() {
        flushLiveSlotCache();
        super.setChanged();
    }

    @Override
    public boolean isEmpty() {
        flushLiveSlotCache();
        CooperationHubStorage storage = resolveStorage();
        if (storage == null) {
            return true;
        }
        return storage.getUsedSlotCount(CooperationHubStorage.Zone.INBOUND) == 0
                && storage.getUsedSlotCount(CooperationHubStorage.Zone.OUTBOUND) == 0;
    }

    @Override
    public ItemStack getItem(int slot) {
        CooperationHubStorage storage = resolveStorage();
        if (storage == null || slot < 0 || slot >= CooperationHubStorage.TOTAL_SLOTS || level == null) {
            return ItemStack.EMPTY;
        }
        if (storage.getRevision() != cachedStorageRevision) {
            liveSlotCache.clear();
            cachedStorageRevision = storage.getRevision();
        }
        ItemStack cached = liveSlotCache.get(slot);
        if (cached != null) {
            return cached;
        }
        ItemStack fresh = storage.getSlot(slot)
                .map(ss -> MneraNative.fromSlotStack(ss, level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        if (!fresh.isEmpty()) {
            liveSlotCache.put(slot, fresh);
        }
        return fresh;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        flushLiveSlotCache();
        CooperationHubStorage storage = resolveStorage();
        if (storage == null || amount <= 0 || !CooperationHubStorage.Zone.OUTBOUND.containsSlot(slot) || level == null) {
            return ItemStack.EMPTY;
        }
        Optional<SlotStack> taken = storage.extractExternal(slot, amount, false);
        if (taken.isPresent()) {
            liveSlotCache.remove(slot);
            cachedStorageRevision = storage.getRevision();
            if (level instanceof ServerLevel serverLevel) {
                MneraWorldManager.markDirty(serverLevel);
            }
            return MneraNative.fromSlotStack(taken.get(), level.registryAccess());
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return removeItem(slot, 64);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        flushLiveSlotCache();
        CooperationHubStorage storage = resolveStorage();
        if (storage == null || slot < 0 || slot >= CooperationHubStorage.TOTAL_SLOTS || level == null) {
            return;
        }
        if (stack == null || stack.isEmpty()) {
            storage.setSlotRaw(slot, null);
            liveSlotCache.remove(slot);
        } else {
            SlotStack ss = MneraNative.toSlotStack(stack, level.registryAccess());
            storage.setSlotRaw(slot, ss);
            liveSlotCache.put(slot, stack);
        }
        cachedStorageRevision = storage.getRevision();
        if (level instanceof ServerLevel serverLevel) {
            MneraWorldManager.markDirty(serverLevel);
        }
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
        // Never wipe the persistent SavedData 1,000-slot village warehouse when a container clear is invoked
        liveSlotCache.clear();
    }

    // --- MenuProvider ---

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.mnera.cooperation_hub");
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory playerInventory, Player player) {
        return new CooperationHubMenu(syncId, playerInventory, this);
    }

    // --- Persistence ---

    @Override
    protected void saveMachineTag(CompoundTag tag) {
        if (villageId != null) {
            tag.putString("village_id", villageId.toString());
        }
    }

    @Override
    protected void loadMachineTag(CompoundTag tag) {
        String raw = MneraNbt.getString(tag, "village_id", "");
        if (!raw.isBlank()) {
            try {
                villageId = UUID.fromString(raw);
            } catch (IllegalArgumentException ignored) {
                villageId = null;
            }
        }
    }
}
