package com.monetera.mnera.qa;

import net.minecraft.world.level.block.entity.BlockEntity;

/** Seeds only the test fixture, leaving real per-tick transfers to the Forge capability. */
final class MneraQaEnergy {
    private MneraQaEnergy() {}

    static void seed(BlockEntity machine, long fe) {
        var data = machine.saveWithoutMetadata();
        data.putLong("fe", fe);
        machine.load(data);
        machine.setChanged();
    }
}
