package com.monetera.mnera.forge.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A single bounded survey result addressed to the viewer at the beacon. */
public record S2CBeaconPacket(BlockPos pos, String json) {
    static void encode(S2CBeaconPacket pkt, FriendlyByteBuf buf) {
        buf.writeBoolean(pkt.pos != null);
        if (pkt.pos != null) buf.writeBlockPos(pkt.pos);
        buf.writeUtf(pkt.json, 16384);
    }

    static S2CBeaconPacket decode(FriendlyByteBuf buf) {
        return new S2CBeaconPacket(
                buf.readBoolean() ? buf.readBlockPos() : null, buf.readUtf(16384));
    }

    static void handle(S2CBeaconPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> com.monetera.mnera.forge.client.BeaconScreen.receive(pkt));
        ctx.get().setPacketHandled(true);
    }
}
