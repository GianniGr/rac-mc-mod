package com.github.giannigr.racmc.gameplay.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.world.level.ChunkPos;

/** Generation metadata on a native structure start. An older start has no search. */
public interface NaturalGoldBoltStart {
    int MAX_CHUNKS = 48;
    Codec<ChunkPos> CHUNK_POS_CODEC = Codec.LONG.xmap(ChunkPos::new, ChunkPos::toLong);

    record Search(List<ChunkPos> chunks, boolean allowsFallback) {
        static final Search NONE = new Search(List.of(), false);
        public static final Codec<Search> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                CHUNK_POS_CODEC.sizeLimitedListOf(MAX_CHUNKS).fieldOf("chunks").forGetter(Search::chunks),
                Codec.BOOL.fieldOf("allows_fallback").forGetter(Search::allowsFallback)
        ).apply(instance, Search::new));
    }

    Search racmc$goldBoltSearch();

    void racmc$setGoldBoltSearch(Search search);
}
