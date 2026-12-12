package com.monetera.mnera.platform;

import com.monetera.mnera.world.MoneteraSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * NeoForge 1.21.1 SavedData persistence bridge for {@link MoneteraSavedData}.
 */
public abstract class MneraSavedDataBase extends SavedData {

    private static final String STORAGE_NAME = "mnera_economy";

    /** Retrieves or creates the world-wide {@link MoneteraSavedData} stored on the Overworld. */
    public static MoneteraSavedData getOrCreate(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(
                        () -> new MoneteraSavedData(overworld.registryAccess()),
                        (tag, registries) -> MoneteraSavedData.loadFromTag(tag, registries)
                ),
                STORAGE_NAME
        );
    }

    /** Serializes this saved data instance into a CompoundTag. */
    public abstract CompoundTag saveToTag(HolderLookup.Provider registries);

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.merge(saveToTag(registries));
        return tag;
    }
}
