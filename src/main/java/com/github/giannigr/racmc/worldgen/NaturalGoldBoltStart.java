package com.github.giannigr.racmc.worldgen;

import net.minecraft.world.level.ChunkPos;

/** Generation metadata on a native structure start. An older start has no destination. */
public interface NaturalGoldBoltStart {
    ChunkPos racmc$goldBoltDestination();

    void racmc$setGoldBoltDestination(ChunkPos destination);
}
