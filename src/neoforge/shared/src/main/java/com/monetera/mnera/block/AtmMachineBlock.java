package com.monetera.mnera.block;

import com.monetera.mnera.MneraRegistries;
import com.monetera.mnera.blockentity.AtmMachineBlockEntity;
import com.monetera.mnera.compat.MheraSoftBridge;
import com.monetera.mnera.platform.MneraBlockBase;
import com.monetera.mnera.platform.MneraNative;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Industrial ATM ({@code mnera:atm_machine}):
 * provides Personal & Guild/Company banking, transfers, denomination exchange, and built-in
 * Communication Terminal charging (EU, FE, or solid fuel).
 */
public final class AtmMachineBlock extends MneraBlockBase implements MneraPowerBlock {

    public static final Property<Direction> FACING = HorizontalDirectionalBlock.FACING;

    public AtmMachineBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AtmMachineBlockEntity(pos, state);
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
        return type == MneraRegistries.ATM_MACHINE_BE.get()
                ? (lvl, pos, st, be) -> ((AtmMachineBlockEntity) be).serverTick((ServerLevel) lvl)
                : null;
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
        if (MheraSoftBridge.handleWrenchInteraction(level, pos, state, player, stack, hit.getDirection())) {
            return true;
        }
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
                && level.getBlockEntity(pos) instanceof AtmMachineBlockEntity be) {
            serverPlayer.openMenu(be, pos);
            be.sendSyncTo(serverPlayer);
        }
        return InteractionResult.CONSUME;
    }
}
