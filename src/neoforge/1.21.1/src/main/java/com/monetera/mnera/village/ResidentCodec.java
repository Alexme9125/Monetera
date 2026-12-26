package com.monetera.mnera.village;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/** Only the native villager type is accepted. Never instantiate an entity type named in a save. */
final class ResidentCodec {
    private ResidentCodec() {}

    static EntityType<?> villager() {
        return EntityType.VILLAGER;
    }

    static CompoundTag save(ServerLevel level, Entity resident) {
        return resident.saveWithoutId(new CompoundTag());
    }

    static Entity read(ServerLevel level, CompoundTag data) {
        var resident = EntityType.VILLAGER.create(level);
        if (resident == null) throw new IllegalStateException("Missing villager");
        resident.load(data);
        return resident;
    }

    static boolean busy(Entity resident) {
        return !(resident instanceof net.minecraft.world.entity.npc.Villager villager)
                || villager.getTradingPlayer() != null
                || villager.isSleeping();
    }
}
