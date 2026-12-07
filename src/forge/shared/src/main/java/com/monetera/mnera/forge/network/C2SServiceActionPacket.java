package com.monetera.mnera.forge.network;

import com.monetera.mnera.api.service.ServiceTarget;
import com.monetera.mnera.forge.block.AtmMachineBlockEntity;
import com.monetera.mnera.forge.block.CooperationHubBlockEntity;
import com.monetera.mnera.forge.gui.AtmMachineMenu;
import com.monetera.mnera.forge.gui.CommTerminalMenu;
import com.monetera.mnera.forge.gui.CooperationHubMenu;
import com.monetera.mnera.forge.item.CommTerminalItem;
import com.monetera.mnera.forge.util.ForgeCompat;
import com.monetera.mnera.forge.world.MoneteraForgeSavedData;
import com.monetera.mnera.village.CooperationHubStorage;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

/**
 * Extensible C2S packet handling both declarative {@link com.monetera.mnera.api.service.CommercialServiceModule}
 * views/actions and custom third-party actions registered with {@link MneraActionRegistry}.
 */
public final class C2SServiceActionPacket {

    public enum Mode {
        /** Request visible service modules and rendered {@code ServicePanelView} for a host screen. */
        SYNC_SERVICES,
        /** Invoke a button action on a mounted {@code CommercialServiceModule}. */
        INVOKE_SERVICE,
        /** Dispatch an extensible custom action to {@link MneraActionRegistry}. */
        CUSTOM_ACTION
    }

    public final Mode mode;
    public final ServiceTarget target;
    public final BlockPos hostPos;
    public final String serviceId;
    public final String actionId;
    public final Map<String, String> inputs;
    public final String customPayloadJson;

    public C2SServiceActionPacket(
            Mode mode,
            ServiceTarget target,
            @Nullable BlockPos hostPos,
            String serviceId,
            String actionId,
            @Nullable Map<String, String> inputs,
            @Nullable String customPayloadJson
    ) {
        this.mode = mode == null ? Mode.SYNC_SERVICES : mode;
        this.target = target == null ? ServiceTarget.ATM : target;
        this.hostPos = hostPos == null ? BlockPos.ZERO : hostPos;
        this.serviceId = serviceId == null ? "" : serviceId;
        this.actionId = actionId == null ? "" : actionId;
        this.inputs = (inputs == null || inputs.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
        this.customPayloadJson = customPayloadJson == null ? "" : customPayloadJson;
    }

    /** Creates a view/list sync request for the Services tab on {@code target}. */
    public static C2SServiceActionPacket syncServices(
            ServiceTarget target, @Nullable BlockPos hostPos, @Nullable String preferredServiceId
    ) {
        return new C2SServiceActionPacket(
                Mode.SYNC_SERVICES, target, hostPos, preferredServiceId, "", Map.of(), ""
        );
    }

    /** Creates an action invocation packet for a {@code ServiceButton} on {@code target}. */
    public static C2SServiceActionPacket invokeService(
            ServiceTarget target,
            @Nullable BlockPos hostPos,
            String serviceId,
            String actionId,
            Map<String, String> inputs
    ) {
        return new C2SServiceActionPacket(
                Mode.INVOKE_SERVICE, target, hostPos, serviceId, actionId, inputs, ""
        );
    }

    /** Creates an extensible custom action routed to {@link MneraActionRegistry}. */
    public static C2SServiceActionPacket customAction(
            String screenType, @Nullable BlockPos hostPos, String actionId, String payloadJson
    ) {
        return new C2SServiceActionPacket(
                Mode.CUSTOM_ACTION, ServiceTarget.ALL, hostPos, screenType, actionId, Map.of(), payloadJson
        );
    }

    public static void encode(C2SServiceActionPacket pkt, FriendlyByteBuf buf) {
        buf.writeEnum(pkt.mode);
        buf.writeEnum(pkt.target);
        buf.writeBlockPos(pkt.hostPos);
        buf.writeUtf(pkt.serviceId, 128);
        buf.writeUtf(pkt.actionId, 128);
        buf.writeVarInt(pkt.inputs.size());
        for (Map.Entry<String, String> e : pkt.inputs.entrySet()) {
            buf.writeUtf(e.getKey() == null ? "" : e.getKey(), 128);
            buf.writeUtf(e.getValue() == null ? "" : e.getValue(), 256);
        }
        buf.writeUtf(pkt.customPayloadJson, 16_384);
    }

    public static C2SServiceActionPacket decode(FriendlyByteBuf buf) {
        Mode mode = buf.readEnum(Mode.class);
        ServiceTarget target = buf.readEnum(ServiceTarget.class);
        BlockPos pos = buf.readBlockPos();
        String serviceId = buf.readUtf(128);
        String actionId = buf.readUtf(128);
        int count = Math.min(32, Math.max(0, buf.readVarInt()));
        Map<String, String> inputs = new LinkedHashMap<>(count);
        for (int i = 0; i < count; i++) {
            inputs.put(buf.readUtf(128), buf.readUtf(256));
        }
        String customJson = buf.readUtf(16_384);
        return new C2SServiceActionPacket(mode, target, pos, serviceId, actionId, inputs, customJson);
    }

    public static void handle(C2SServiceActionPacket pkt, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer player = ctx.getSender();
        if (player == null || !(ForgeCompat.level(player) instanceof ServerLevel serverLevel)) {
            ctx.setPacketHandled(true);
            return;
        }

        if (pkt.mode == Mode.CUSTOM_ACTION) {
            MneraActionRegistry.dispatch(
                    player, serverLevel, pkt.serviceId, pkt.hostPos, pkt.actionId, pkt.customPayloadJson
            );
            ctx.setPacketHandled(true);
            return;
        }

        // Validate container menu & resolve active village / terminal context
        UUID villageId = null;
        ItemStack terminalStack = ItemStack.EMPTY;
        CooperationHubBlockEntity hubEntity = null;

        switch (pkt.target) {
            case ATM -> {
                if (!(player.containerMenu instanceof AtmMachineMenu atmMenu)
                        || !pkt.hostPos.equals(atmMenu.getAtmPos())
                        || !serverLevel.isLoaded(pkt.hostPos)
                        || !(serverLevel.getBlockEntity(pkt.hostPos) instanceof AtmMachineBlockEntity atm)
                        || !atm.stillValid(player)) {
                    ctx.setPacketHandled(true);
                    return;
                }
            }
            case COMM_TERMINAL -> {
                if (!(player.containerMenu instanceof CommTerminalMenu termMenu)) {
                    ctx.setPacketHandled(true);
                    return;
                }
                terminalStack = termMenu.getTerminalStack();
                if (!(terminalStack.getItem() instanceof CommTerminalItem)) {
                    ctx.setPacketHandled(true);
                    return;
                }
                List<UUID> bound = CommTerminalItem.getBoundVillages(terminalStack);
                if (!bound.isEmpty()) {
                    int activeIdx = Math.min(CommTerminalItem.getActiveIndex(terminalStack), bound.size() - 1);
                    villageId = bound.get(Math.max(0, activeIdx));
                }
            }
            case COOPERATION_HUB -> {
                if (!(player.containerMenu instanceof CooperationHubMenu hubMenu)
                        || !pkt.hostPos.equals(hubMenu.getHubPos())
                        || !serverLevel.isLoaded(pkt.hostPos)
                        || !(serverLevel.getBlockEntity(pkt.hostPos) instanceof CooperationHubBlockEntity hub)
                        || !hub.stillValid(player)) {
                    ctx.setPacketHandled(true);
                    return;
                }
                hubEntity = hub;
                villageId = hub.getVillageId();
            }
            default -> {
                ctx.setPacketHandled(true);
                return;
            }
        }

        S2CServiceSyncPacket response;
        if (pkt.mode == Mode.SYNC_SERVICES) {
            response = MneraActionRegistry.buildServiceSync(
                    player, pkt.target, pkt.serviceId, villageId, pkt.inputs, Component.empty(), false
            );
        } else {
            response = MneraActionRegistry.executeServiceAction(
                    player, pkt.target, pkt.serviceId, pkt.actionId, pkt.inputs, villageId, terminalStack
            );
        }

        MneraForgeNetwork.sendToPlayer(player, response);

        // Immediately refresh host screen balances & battery state after invoking a service action
        if (pkt.mode == Mode.INVOKE_SERVICE) {
            switch (pkt.target) {
                case ATM -> MneraForgeNetwork.sendToPlayer(
                        player, S2CAtmSyncPacket.buildFor(player, response.feedbackComponent)
                );
                case COMM_TERMINAL -> MneraForgeNetwork.sendToPlayer(
                        player, S2CTerminalSyncPacket.buildFor(player, terminalStack, response.feedbackComponent)
                );
                case COOPERATION_HUB -> {
                    if (hubEntity != null && villageId != null) {
                        CooperationHubBlockEntity finalHub = hubEntity;
                        MoneteraForgeSavedData.get(player.getServer()).getVillage(villageId).ifPresent(v ->
                                MneraForgeNetwork.sendToPlayer(
                                        player,
                                        S2CHubSyncPacket.buildFor(
                                                player, v, finalHub, CooperationHubStorage.Zone.INBOUND,
                                                0, "", response.feedbackComponent
                                        )
                                )
                        );
                    }
                }
                default -> {
                }
            }
        }
        ctx.setPacketHandled(true);
    }
}
