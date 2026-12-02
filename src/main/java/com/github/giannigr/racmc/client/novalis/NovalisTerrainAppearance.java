package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainBlock;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Provides visible recovery surfaces until the current exterior's original art has drawn. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisTerrainAppearance {
    private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
    private static volatile ClientLevel coveredLevel;

    private NovalisTerrainAppearance() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null || !level.dimension().equals(NovalisLevel.LEVEL)) {
            coveredLevel = null;
            return;
        }
        // Readiness switches the fallback; it cannot establish that a specific volume fits the art.
        boolean ready = NovalisLevelDisplay.status(level, RacMcClient.media().generation())
                == NovalisLevelDisplay.Status.READY;
        boolean wasReady = coveredLevel == level;
        coveredLevel = ready ? level : null;
        if (wasReady != ready) {
            // Rebuild visible native meshes on the readiness edge, not on camera movement.
            client.levelRenderer.setBlocksDirty(-106, 40, -145, 114, 110, 65);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        coveredLevel = null;
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Resources {
        private Resources() {}

        @SubscribeEvent
        public static void models(ModelEvent.ModifyBakingResult event) {
            event.getModels().replaceAll((location, model) ->
                    NovalisTerrainBlock.ID.equals(location.id())
                            && !ModelResourceLocation.INVENTORY_VARIANT.equals(location.variant())
                            ? new FallbackModel(model) : model);
        }
    }

    private static final class FallbackModel extends BakedModelWrapper<BakedModel> {
        FallbackModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            ModelData data = super.getModelData(level, pos, state, modelData);
            var covered = coveredLevel;
            return covered != null && level.getLightEngine() == covered.getLightEngine()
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
