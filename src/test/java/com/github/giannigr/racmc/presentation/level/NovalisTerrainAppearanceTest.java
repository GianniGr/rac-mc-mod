package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import java.util.function.Supplier;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.junit.jupiter.api.Test;

class NovalisTerrainAppearanceTest {
    @Test
    void workerViewWithoutLightEngineKeepsNativeFallbackEligible() {
        var view = new TestView(() -> { throw new UnsupportedOperationException(); });
        assertFalse(NovalisTerrainAppearance.matchesCoveredWorld(view, lightEngine()));
    }

    @Test
    void supportedViewsMustMatchTheExactCoveredEngine() {
        var covered = lightEngine();
        assertTrue(NovalisTerrainAppearance.matchesCoveredWorld(new TestView(() -> covered), covered));
        assertFalse(NovalisTerrainAppearance.matchesCoveredWorld(new TestView(this::lightEngine), covered));
        var failure = new IllegalStateException("broken view");
        var view = new TestView(() -> { throw failure; });
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> NovalisTerrainAppearance.matchesCoveredWorld(view, covered)));
    }

    @Test
    void unsupportedOperationFromWrappedModelIsNotAnIdentityProbeFailure() {
        var failure = new UnsupportedOperationException("broken model");
        var original = new BakedModelWrapper<BakedModel>(null) {
            @Override
            public ModelData getModelData(BlockAndTintGetter view, BlockPos pos, BlockState state, ModelData data) {
                throw failure;
            }
        };
        var model = new NovalisTerrainAppearance.FallbackModel(original);
        var view = new TestView(() -> fail("No identity probe should follow a model failure"));
        assertSame(failure, assertThrows(UnsupportedOperationException.class,
                () -> model.getModelData(view, BlockPos.ZERO, null, ModelData.EMPTY)));
    }

    private LevelLightEngine lightEngine() {
        return new LevelLightEngine(new LightChunkGetter() {
            @Override public LightChunk getChunkForLighting(int x, int z) { return null; }
            @Override public BlockGetter getLevel() { return EmptyBlockGetter.INSTANCE; }
        }, false, false);
    }

    private record TestView(Supplier<LevelLightEngine> engine) implements BlockAndTintGetter {
        @Override public LevelLightEngine getLightEngine() { return engine.get(); }
        @Override public float getShade(Direction direction, boolean shade) { return 1; }
        @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return 0; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return fail("Unexpected block lookup"); }
        @Override public FluidState getFluidState(BlockPos pos) { return fail("Unexpected fluid lookup"); }
        @Override public int getHeight() { return 16; }
        @Override public int getMinBuildHeight() { return 0; }
    }
}
