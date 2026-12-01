package com.monetera.mnera.network;

import com.monetera.mnera.platform.MneraNative;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client-to-server action payload for ATM, Cooperation Hub, Comm Terminal, and Mayor Negotiation GUIs.
 * Uses explicit structured fields and pure-Java JSON strings (zero reflection).
 */
public record MneraActionPayload(
        String screenType,
        BlockPos blockPos,
        String action,
        String payloadJson
) implements CustomPacketPayload {

    public static final Type<MneraActionPayload> TYPE = MneraNative.payloadType("action");

    public static final StreamCodec<RegistryFriendlyByteBuf, MneraActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(32), MneraActionPayload::screenType,
                    BlockPos.STREAM_CODEC, MneraActionPayload::blockPos,
                    ByteBufCodecs.stringUtf8(64), MneraActionPayload::action,
                    ByteBufCodecs.stringUtf8(32768), MneraActionPayload::payloadJson,
                    MneraActionPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
