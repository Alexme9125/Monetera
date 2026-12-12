package com.monetera.mnera.platform;

import com.monetera.mnera.MneraConstants;
import com.monetera.mnera.world.MoneteraSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * NeoForge 26.x SavedData persistence bridge using {@link SavedDataType} and {@link CompoundTag#CODEC}.
 */
public abstract class MneraSavedDataBase extends SavedData {

    private static final SavedDataType<MoneteraSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MneraConstants.MOD_ID, "economy"),
            level -> new MoneteraSavedData(level.registryAccess()),
            level -> {
                HolderLookup.Provider registries = level.registryAccess();
                return CompoundTag.CODEC.xmap(
                        tag -> MoneteraSavedData.loadFromTag(tag, registries),
                        data -> data.saveToTag(registries)
                );
            }
    );

    /** Retrieves or creates the world-wide {@link MoneteraSavedData} stored on the Overworld. */
    public static MoneteraSavedData getOrCreate(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Serializes this saved data instance into a CompoundTag. */
    public abstract CompoundTag saveToTag(HolderLookup.Provider registries);
}
