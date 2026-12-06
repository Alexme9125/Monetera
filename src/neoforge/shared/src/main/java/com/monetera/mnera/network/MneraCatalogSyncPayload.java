package com.monetera.mnera.network;

import com.monetera.mnera.platform.MneraNative;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client catalog synchronization payload sent on player login, datapack {@code /reload},
 * {@code /mnera reload}, and macro market event changes so dedicated-server clients keep EMI, JEI,
 * Wikiera, and handheld terminal market screens 100% synchronized with server-side goods, mint
 * recipes, categories, legal tenders, and active macro market events.
 */
public record MneraCatalogSyncPayload(String catalogJson) implements CustomPacketPayload {

    public static final Type<MneraCatalogSyncPayload> TYPE = MneraNative.payloadType("catalog_sync");

    public static final StreamCodec<RegistryFriendlyByteBuf, MneraCatalogSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(524_288),
                    MneraCatalogSyncPayload::catalogJson,
                    MneraCatalogSyncPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
