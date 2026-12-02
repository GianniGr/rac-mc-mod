package com.github.giannigr.racmc.kerwan;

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

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class KerwanTerrainGenerator extends NativeTerrainGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "kerwan_terrain");
    private static final MapCodec<KerwanTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(KerwanTerrainGenerator::new, generator -> generator.biome).stable();

    private KerwanTerrainGenerator(Holder<Biome> biome) {
        super(biome, 16, 144);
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
        var bounds = KerwanLevel.nativeArtBounds();
        return bounds.intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ());
    }

    @Override
    protected Column column(int bottom, int top) {
        return new KerwanTerrainLayout.Column(bottom, top)::fill;
    }
}
