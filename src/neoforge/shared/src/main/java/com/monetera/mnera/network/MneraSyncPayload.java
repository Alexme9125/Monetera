package com.monetera.mnera.network;

import com.monetera.mnera.platform.MneraNative;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client state sync payload carrying live snapshots for ATM, Cooperation Hub,
 * Comm Terminal, and Mayor Negotiation screens (including 48-point CPI trend history and
 * paginated 1,000-slot warehouse views).
 */
public record MneraSyncPayload(
        String screenType,
        BlockPos blockPos,
        String payloadJson
) implements CustomPacketPayload {

    public static final Type<MneraSyncPayload> TYPE = MneraNative.payloadType("sync");

    public static final StreamCodec<RegistryFriendlyByteBuf, MneraSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(32), MneraSyncPayload::screenType,
                    BlockPos.STREAM_CODEC, MneraSyncPayload::blockPos,
                    ByteBufCodecs.stringUtf8(262144), MneraSyncPayload::payloadJson,
                    MneraSyncPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
