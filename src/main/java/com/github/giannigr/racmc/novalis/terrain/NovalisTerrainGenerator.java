package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.world.NativeTerrainGenerator;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Generates the authored Novalis terrain during vanilla chunk creation only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTerrainGenerator extends NativeTerrainGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_terrain");
    private static final MapCodec<NovalisTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(NovalisTerrainGenerator::new, generator -> generator.biome).stable();

    NovalisTerrainGenerator(Holder<Biome> biome) {
        super(biome, NovalisTerrainLayout.MIN_Y, NovalisTerrainLayout.MAX_Y);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    protected boolean containsChunk(ChunkPos pos) {
        return NovalisTerrainLayout.containsChunk(pos);
    }

    @Override
    protected Column column(int bottom, int top) {
        var column = new NovalisTerrainLayout.Column(bottom, top);
        return (x, z) -> {
            NovalisTerrainLayout.fillColumn(x, z, column);
            return column.states;
        };
    }
}
