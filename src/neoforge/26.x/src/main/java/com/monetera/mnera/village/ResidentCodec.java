package com.monetera.mnera.village;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/** Only the native villager type is accepted. Never instantiate an entity type named in a save. */
final class ResidentCodec {
    private ResidentCodec() {}

    static EntityType<?> villager() {
        return BuiltInRegistries.ENTITY_TYPE
                .getOptional(Identifier.withDefaultNamespace("villager"))
                .orElseThrow();
    }

    static CompoundTag save(ServerLevel level, Entity resident) {
        var output =
                TagValueOutput.createWithContext(
                        ProblemReporter.DISCARDING, level.registryAccess());
        resident.saveWithoutId(output);
        return output.buildResult();
    }

    static Entity read(ServerLevel level, CompoundTag data) {
        var resident = villager().create(level, EntitySpawnReason.STRUCTURE);
        if (resident == null) throw new IllegalStateException("Missing villager");
        resident.load(
                TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        return resident;
    }

    static boolean busy(Entity resident) {
        return !(resident instanceof net.minecraft.world.entity.npc.villager.Villager villager)
                || villager.getTradingPlayer() != null
                || villager.isSleeping();
    }
}
