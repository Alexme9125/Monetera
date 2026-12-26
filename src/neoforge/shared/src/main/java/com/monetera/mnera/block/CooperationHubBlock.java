package com.monetera.mnera.block;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.blockentity.CooperationHubBlockEntity;
import com.monetera.mnera.item.CooperationHubBlockItem;
import com.monetera.mnera.platform.MneraBlockBase;
import com.monetera.mnera.platform.MneraNative;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.world.MneraWorldManager;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Village Cooperation Hub ({@code mnera:cooperation_hub}):
 * blast-proof, unbreakable-by-mining municipal center backing a 1,000-slot dual-zone
 * warehouse (0..499 Inbound insert-only, 500..999 Outbound extract-only) persisted in
 * {@code MoneteraSavedData}.
 */
public final class CooperationHubBlock extends MneraBlockBase {

    public CooperationHubBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected boolean allowEntityDestroy(BlockState state, BlockGetter level, BlockPos pos, Entity entity) {
        return false;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CooperationHubBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> type
    ) {
        if (MneraNative.isClientSide(level)) {
            return null;
        }
        return type == MneraRegistries.COOPERATION_HUB_BE.get()
                ? (lvl, pos, st, be) -> ((CooperationHubBlockEntity) be).serverTick((ServerLevel) lvl)
                : null;
    }

    @Override
    public void setPlacedBy(
            Level level,
            BlockPos pos,
            BlockState state,
            LivingEntity placer,
            ItemStack stack
    ) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof CooperationHubBlockEntity be)) {
            return;
        }
        Optional<UUID> boundId = CooperationHubBlockItem.getBoundVillageId(stack);
        if (boundId.isPresent()) {
            UUID villageId = boundId.get();
            Optional<VillageRecord> existingOpt = MneraWorldManager.getVillage(serverLevel, villageId);
            if (existingOpt.isPresent()) {
                VillageRecord v = existingOpt.get();
                String curDim = MneraNative.dimensionId(serverLevel);
                if (v.inTransit() || !v.isPartnered()) {
                    // Never allow placing a bound Hub item for an unpartnered/terminated village
                    serverLevel.removeBlock(pos, false);
                    if (placer instanceof Player p) {
                        MneraNative.sendActionBar(
                                p,
                                Component.translatable("status.mnera.hub.protected").withStyle(ChatFormatting.RED)
                        );
                    }
                    return;
                }
                if (v.isHubDeployed()) {
                    // Self-heal stale hubDeployed=true ONLY when the recorded Hub location is in a loaded chunk
                    // and contains no live Cooperation Hub block (e.g., cleared via /setblock, /fill, or WorldEdit).
                    // If the recorded location is unloaded or still holds a live Hub, strictly reject to prevent aliasing.
                    ServerLevel oldLevel = MneraWorldManager.resolveDimensionLevel(
                            serverLevel.getServer(), v.getDimensionId(), null
                    );
                    BlockPos oldPos = new BlockPos(v.getHubPos().x(), v.getHubPos().y(), v.getHubPos().z());
                    boolean sameSpot = oldLevel == serverLevel && oldPos.equals(pos);
                    boolean staleFlag = sameSpot
                            || (oldLevel != null
                            && oldLevel.hasChunkAt(oldPos)
                            && !oldLevel.getBlockState(oldPos).is(MneraRegistries.COOPERATION_HUB_BLOCK.get()));
                    if (!staleFlag) {
                        serverLevel.removeBlock(pos, false);
                        if (placer instanceof Player p) {
                            MneraNative.sendActionBar(
                                    p,
                                    Component.translatable("status.mnera.hub.protected").withStyle(ChatFormatting.RED)
                            );
                        }
                        return;
                    }
                    v.setHubDeployed(false);
                    MneraWorldManager.markDirty(serverLevel);
                }
                if (!curDim.equals(v.getDimensionId())) {
                    // Restrict Hub relocation strictly to the village's home dimension; refund packed item to survival player
                    serverLevel.removeBlock(pos, false);
                    if (placer instanceof Player p) {
                        if (!p.getAbilities().instabuild) {
                            ItemStack refund = new ItemStack(MneraRegistries.COOPERATION_HUB_ITEM.get());
                            CooperationHubBlockItem.setBoundVillage(refund, v.getVillageId(), v.getVillageName());
                            if (!p.getInventory().add(refund)) {
                                p.drop(refund, false);
                            }
                        }
                        MneraNative.sendActionBar(
                                p,
                                Component.translatable("status.mnera.hub.wrong_dimension").withStyle(ChatFormatting.RED)
                        );
                    }
                    return;
                }
                be.setVillageId(villageId);
                v.setHubPos(new BlockPos3i(pos.getX(), pos.getY(), pos.getZ()));
                v.setHubDeployed(true);
                MneraWorldManager.markDirty(serverLevel);
            } else {
                // Unknown/stale bound village UUID: refuse placing an orphaned aliased Hub
                serverLevel.removeBlock(pos, false);
                if (placer instanceof Player p) {
                    MneraNative.sendActionBar(
                            p,
                            Component.translatable("status.mnera.hub.protected").withStyle(ChatFormatting.RED)
                    );
                }
            }
        } else if (be.getVillageId() == null) {
            // Creative-placed hub: create/attach a partnered village immediately so it works out of the box
            UUID ownerUuid = placer instanceof Player p ? p.getUUID() : null;
            VillageRecord created = MneraWorldManager.getOrCreateVillageForHub(serverLevel, pos, ownerUuid);
            be.setVillageId(created.getVillageId());
        }
    }

    @Override
    protected boolean handleUseWithItem(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        // Sneak+Right-Click terminal binding is handled cleanly in CommTerminalItem.onItemUseFirst
        // so it fires even when both hands hold items and never double-toggles.
        return false;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hit
    ) {
        if (MneraNative.isClientSide(level)) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer
                && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof CooperationHubBlockEntity be) {
            be.resolveVillage(serverLevel);
            serverPlayer.openMenu(be, pos);
            be.sendSyncTo(serverPlayer);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected int computeAnalogOutputSignal(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof CooperationHubBlockEntity be) {
            return be.computeComparatorSignal(serverLevel);
        }
        return 0;
    }
}
