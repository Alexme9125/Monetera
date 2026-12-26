package com.monetera.mnera.forge.network;

import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.gui.CooperationHubMenu;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.util.MneraIds;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.forge.world.MoneteraForgeWorldManager;
import com.monetera.mnera.village.CooperationHubStorage;
import com.monetera.mnera.village.ExpansionDesire;
import com.monetera.mnera.village.SlotStack;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.WorkplaceSize;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

/**
 * C2S action packet sent from {@link com.monetera.mnera.forge.client.CooperationHubScreen}.
 */
public final class C2SHubActionPacket {

    public enum Action {
        REQUEST_SYNC,
        BUY_FROM_VILLAGE,
        SELL_TO_VILLAGE,
        TOGGLE_ORDER_AUTO,
        SET_WAREHOUSE_VIEW,
        WAREHOUSE_SLOT_CLICK,
        WAREHOUSE_DEPOSIT_HELD,
        UPGRADE_VILLAGE,
        DELIVER_EXPANSION,
        TOGGLE_EXPANSION_AUTO,
        TOGGLE_EXPANSION_PAUSE,
        RENAME_VILLAGE,
        RELOCATE_HUB,
        TERMINATE_PARTNERSHIP,
        START_AID,
        CANCEL_AID,
        SELECT_PROJECT,
        SET_INDUSTRY,
        SETTLE_BASKET, PLAN
    }

    public final BlockPos hubPos;
    public final Action action;
    public final int intArgA;
    public final int intArgB;
    public final boolean flagArg;
    public final String textArg;

    public C2SHubActionPacket(
            BlockPos hubPos, Action action, int intArgA, int intArgB, boolean flagArg, String textArg
    ) {
        this.hubPos = hubPos;
        this.action = action;
        this.intArgA = intArgA;
        this.intArgB = intArgB;
        this.flagArg = flagArg;
        this.textArg = textArg == null ? "" : textArg;
    }

    public static C2SHubActionPacket simple(BlockPos hubPos, Action action) {
        return new C2SHubActionPacket(hubPos, action, 0, 0, false, "");
    }

    public static void encode(C2SHubActionPacket pkt, FriendlyByteBuf buf) {
        buf.writeBlockPos(pkt.hubPos);
        buf.writeEnum(pkt.action);
        buf.writeVarInt(pkt.intArgA);
        buf.writeVarInt(pkt.intArgB);
        buf.writeBoolean(pkt.flagArg);
        buf.writeUtf(pkt.textArg, pkt.action == Action.SETTLE_BASKET ? 4096 : 96);
    }

    public static C2SHubActionPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        Action action = buf.readEnum(Action.class);
        return new C2SHubActionPacket(pos, action, buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                buf.readUtf(action == Action.SETTLE_BASKET ? 4096 : 96));
    }

    public static void handle(C2SHubActionPacket pkt, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer player = ctx.getSender();
        if (player != null && pkt.action == Action.PLAN
                && player.containerMenu instanceof com.monetera.mnera.village.BeaconMenu post
                && post.pos.equals(pkt.hubPos)) {
            MoneteraForgeWorldManager.beaconAction(player,post,pkt.textArg);
            ctx.setPacketHandled(true);
            return;
        }
        if (player == null
                || !(player.containerMenu instanceof CooperationHubMenu menu)
                || !pkt.hubPos.equals(menu.getHubPos())) {
            ctx.setPacketHandled(true);
            return;
        }
        if (!ForgeCompat.level(player).isLoaded(pkt.hubPos)
                || !(ForgeCompat.level(player).getBlockEntity(pkt.hubPos) instanceof CooperationHubBlockEntity hubBe)
                || !hubBe.stillValid(player)) {
            ctx.setPacketHandled(true);
            return;
        }
        UUID vid = hubBe.resolveVillageId();
        if (vid == null) {
            ctx.setPacketHandled(true);
            return;
        }
        MoneteraForgeSavedData data = MoneteraForgeSavedData.get(player.getServer());
        Optional<VillageRecord> vOpt = data.getVillage(vid);
        if (vOpt.isEmpty()) {
            ctx.setPacketHandled(true);
            return;
        }
        VillageRecord village = vOpt.get();
        if (pkt.action != Action.REQUEST_SYNC
                && pkt.action != Action.SET_WAREHOUSE_VIEW
                && !MoneteraForgeWorldManager.canAccessVillage(player, data, village)) {
            MneraForgeNetwork.sendToPlayer(
                    player,
                    S2CHubSyncPacket.buildFor(
                            player, village, hubBe,
                            menu.getWarehouseZone(), menu.getWarehousePage(), menu.getWarehouseSearch(),
                            Component.translatable("status.mnera.hub.not_owner")
                    )
            );
            ctx.setPacketHandled(true);
            return;
        }
        Component feedback = Component.empty();
        boolean closeScreen = false;

        switch (pkt.action) {
            case REQUEST_SYNC -> feedback = Component.empty();
            case BUY_FROM_VILLAGE -> {
                var res = MoneteraForgeWorldManager.executeSellOrder(
                        player, vid, pkt.textArg, Math.max(1, pkt.intArgA),
                        pkt.flagArg, menu.getCashContainer()
                );
                feedback = res.toComponent();
            }
            case SELL_TO_VILLAGE -> {
                var res = MoneteraForgeWorldManager.executeBuyOrder(
                        player, vid, pkt.textArg, Math.max(1, pkt.intArgA), pkt.flagArg, true
                );
                feedback = res.toComponent();
            }
            case PLAN -> MoneteraForgeWorldManager.planLand(player,vid,pkt.textArg);
            case SETTLE_BASKET -> feedback = MoneteraForgeWorldManager.settleBasket(player, vid, pkt.textArg, null);
            case SET_INDUSTRY -> feedback = MoneteraForgeWorldManager.configureIndustry(player, vid, pkt.textArg);
            case SELECT_PROJECT -> feedback = MoneteraForgeWorldManager.selectProject(player, vid, pkt.textArg);
            case TOGGLE_ORDER_AUTO -> {
                MoneteraForgeWorldManager.toggleOrderAutoFulfill(player.getServer(), vid, pkt.textArg);
            }
            case SET_WAREHOUSE_VIEW -> {
                menu.setWarehouseView(
                        pkt.flagArg ? CooperationHubStorage.Zone.OUTBOUND : CooperationHubStorage.Zone.INBOUND,
                        pkt.intArgA,
                        pkt.textArg
                );
            }
            case WAREHOUSE_SLOT_CLICK -> {
                int absSlot = pkt.intArgA;
                boolean rightClick = pkt.flagArg;
                if (absSlot >= 0 && absSlot < CooperationHubStorage.TOTAL_SLOTS) {
                    CooperationHubStorage storage = village.getStorage();
                    ItemStack carried = menu.getCarried();
                    if (!carried.isEmpty() && CooperationHubStorage.Zone.INBOUND.containsSlot(absSlot)) {
                        int toPut = rightClick ? 1 : carried.getCount();
                        int rem = storage.playerInsertIntoInbound(
                                absSlot,
                                MneraIds.itemId(carried),
                                toPut,
                                MneraIds.nbtJson(carried),
                                carried.getMaxStackSize()
                        );
                        int inserted = toPut - rem;
                        if (inserted > 0) {
                            carried.shrink(inserted);
                            menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
                            data.setDirty();
                        }
                    } else {
                        int maxTake = rightClick ? 1 : 64;
                        Optional<SlotStack> taken = storage.playerExtract(absSlot, maxTake);
                        if (taken.isPresent()) {
                            ItemStack stack = MneraIds.fromSlotStack(taken.get());
                            if (!stack.isEmpty()) {
                                if (!player.getInventory().add(stack)) {
                                    player.drop(stack, false);
                                }
                                data.setDirty();
                            }
                        }
                    }
                }
            }
            case WAREHOUSE_DEPOSIT_HELD -> {
                if (!menu.getCarried().isEmpty()) {
                    ItemStack carried = menu.getCarried();
                    int rem = village.getStorage().insertExternal(
                            MneraIds.itemId(carried),
                            carried.getCount(),
                            MneraIds.nbtJson(carried),
                            carried.getMaxStackSize(),
                            false
                    );
                    if (rem < carried.getCount()) {
                        carried.setCount(rem);
                        menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
                        data.setDirty();
                    }
                }
            }
            case UPGRADE_VILLAGE -> {
                feedback = MoneteraForgeWorldManager.upgradeVillage(player, vid).toComponent();
            }
            case DELIVER_EXPANSION -> {
                feedback = MoneteraForgeWorldManager.deliverExpansionMaterials(player, vid, true).toComponent();
            }
            case TOGGLE_EXPANSION_AUTO -> {
                ExpansionDesire exp = village.getActiveExpansion();
                if (exp != null) {
                    village.setActiveExpansion(exp.withAutoFulfill(!exp.autoFulfill()));
                    data.setDirty();
                }
            }
            case TOGGLE_EXPANSION_PAUSE -> {
                village.setExpansionPaused(!village.isExpansionPaused());
                data.setDirty();
            }
            case RENAME_VILLAGE -> {
                if (!MoneteraForgeWorldManager.canManageVillage(player, data, village)) {
                    feedback = Component.translatable("status.mnera.hub.not_owner");
                } else {
                    String cleaned = pkt.textArg.trim();
                    if (!cleaned.isEmpty()) {
                        village.setVillageName(cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned);
                        data.setDirty();
                    }
                }
            }
            case RELOCATE_HUB -> {
                var res = MoneteraForgeWorldManager.relocateHub(player, vid);
                feedback = res.toComponent();
                player.sendSystemMessage(res.toComponent());
                if (res.success()) {
                    closeScreen = true;
                }
            }
            case TERMINATE_PARTNERSHIP -> {
                var res = MoneteraForgeWorldManager.terminatePartnership(player, vid);
                feedback = res.toComponent();
                player.sendSystemMessage(res.toComponent());
                if (res.success()) {
                    closeScreen = true;
                }
            }
            case START_AID -> {
                WorkplaceSize size = pkt.intArgA == 1 ? WorkplaceSize.LARGE : WorkplaceSize.SMALL;
                var res = MoneteraForgeWorldManager.startAidConstruction(
                        player, vid, pkt.textArg, size, pkt.flagArg,
                        menu.getCashContainer(), null
                );
                feedback = res.toComponent();
            }
            case CANCEL_AID -> {
                var res = MoneteraForgeWorldManager.cancelAidConstruction(player, vid, pkt.textArg, true);
                feedback = res.toComponent();
            }
        }

        if (closeScreen) {
            player.closeContainer();
        } else {
            MneraForgeNetwork.sendToPlayer(
                    player,
                    S2CHubSyncPacket.buildFor(
                            player, village, hubBe,
                            menu.getWarehouseZone(), menu.getWarehousePage(), menu.getWarehouseSearch(),
                            feedback
                    )
            );
        }
        ctx.setPacketHandled(true);
    }
}
