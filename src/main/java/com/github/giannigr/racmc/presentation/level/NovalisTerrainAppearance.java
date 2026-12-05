package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainBlock;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Provides visible recovery surfaces until the current exterior's original art has drawn. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisTerrainAppearance {
    private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
    private static volatile Coverage coverage;

    private NovalisTerrainAppearance() {}

    static void cover(ClientLevel level, LevelRenderer renderer, BoundingBox bounds) {
        var current = coverage;
        if (current != null && current.level == level && current.renderer == renderer) {
            return;
        }
        // Readiness switches the fallback; it cannot establish that a specific volume fits the art.
        var next = new Coverage(level, renderer, bounds);
        if (next.isLive()) {
            coverage = next;
            next.rebuild();
        }
    }

    static void clearCoverage() {
        var previous = coverage;
        coverage = null;
        if (previous != null && previous.isLive()) {
            previous.rebuild();
        }
    }

    /** A chunk build view must identify the covered world before hiding native geometry. */
    public static boolean matchesCoveredWorld(BlockAndTintGetter view, LevelLightEngine coveredEngine) {
        try {
            return view.getLightEngine() == coveredEngine;
        } catch (UnsupportedOperationException unsupported) {
            // Some worker views expose light values but cannot supply the live light engine.
            return false;
        }
    }

    static void bake(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((location, model) ->
                NovalisTerrainBlock.ID.equals(location.id())
                        && !ModelResourceLocation.INVENTORY_VARIANT.equals(location.variant())
                        ? new FallbackModel(model) : model);
    }

    @SubscribeEvent
    public static void highlight(RenderHighlightEvent.Block event) {
        var current = coverage;
        if (current == null || !current.level.dimension().equals(NovalisLevel.LEVEL) || !current.isLive()) return;
        BlockPos pos = event.getTarget().getBlockPos();
        if (current.bounds.isInside(pos) && NovalisTerrainBlock.hasRetailSurface(current.level.getBlockState(pos))) {
            event.setCanceled(true);
        }
    }

    private record Coverage(ClientLevel level, LevelRenderer renderer, BoundingBox bounds) {
        boolean isLive() {
            var client = Minecraft.getInstance();
            if (client == null || client.level != level || client.levelRenderer != renderer) {
                return false;
            }
            var view = ((NovalisLevelViewAccess) renderer).racmc$novalisViewArea();
            return view != null && view.getLevelHeightAccessor() == level;
        }

        void rebuild() {
            renderer.setBlocksDirty(bounds.minX(), bounds.minY(), bounds.minZ(),
                    bounds.maxX(), bounds.maxY(), bounds.maxZ());
        }
    }

    static final class FallbackModel extends BakedModelWrapper<BakedModel> {
        FallbackModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            ModelData data = super.getModelData(level, pos, state, modelData);
            var covered = coverage;
            return covered != null && matchesCoveredWorld(level, covered.level.getLightEngine())
                    && covered.bounds.isInside(pos)
                    && NovalisTerrainBlock.hasRetailSurface(state)
                    ? data.derive().with(HIDDEN, true).build() : data;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                        ModelData modelData, @Nullable RenderType layer) {
            return Boolean.TRUE.equals(modelData.get(HIDDEN)) ? List.of()
                    : super.getQuads(state, side, random, modelData, layer);
        }
    }
}
