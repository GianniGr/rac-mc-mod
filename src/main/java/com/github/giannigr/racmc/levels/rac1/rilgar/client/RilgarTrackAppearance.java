package com.github.giannigr.racmc.levels.rac1.rilgar.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.level.NovalisLevelViewAccess;
import com.github.giannigr.racmc.presentation.level.NovalisTerrainAppearance;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTrackBlock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** Shows the native course shape until the matching verified disc scene draws. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RilgarTrackAppearance {
    private static final ModelProperty<List<BakedQuad>> FALLBACK = new ModelProperty<>();
    private static volatile Coverage coverage;

    private RilgarTrackAppearance() {}

    public static void artDrawn(ClientLevel level, LevelRenderer renderer) {
        var current = coverage;
        if (current != null && current.level == level && current.renderer == renderer) {
            return;
        }
        var next = new Coverage(level, renderer);
        if (next.isLive()) {
            coverage = next;
            next.rebuild();
        }
    }

    public static void artReleased() {
        var previous = coverage;
        coverage = null;
        if (previous != null && previous.isLive()) {
            previous.rebuild();
        }
    }

    @SubscribeEvent
    public static void models(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((location, model) ->
                RilgarTrackBlock.ID.equals(location.id())
                        && !ModelResourceLocation.INVENTORY_VARIANT.equals(location.variant())
                        ? new TrackModel(model) : model);
    }

    private record Coverage(ClientLevel level, LevelRenderer renderer) {
        private boolean isLive() {
            var client = Minecraft.getInstance();
            if (client.level != level || client.levelRenderer != renderer) {
                return false;
            }
            var view = ((NovalisLevelViewAccess) renderer).racmc$novalisViewArea();
            return view != null && view.getLevelHeightAccessor() == level;
        }

        private void rebuild() {
            var bounds = RilgarRaceCourse.nativeBounds();
            renderer.setBlocksDirty(bounds.minX(), bounds.minY(), bounds.minZ(),
                    bounds.maxX(), bounds.maxY(), bounds.maxZ());
        }
    }

    private static final class TrackModel extends BakedModelWrapper<BakedModel> {
        private final Map<List<AABB>, List<BakedQuad>> quads = new ConcurrentHashMap<>();

        TrackModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            var current = coverage;
            if (current != null && NovalisTerrainAppearance.matchesCoveredWorld(level, current.level.getLightEngine())) {
                return modelData;
            }
            var boxes = RilgarTrackBlock.authoredShape(pos).toAabbs();
            return modelData.derive().with(FALLBACK, quads.computeIfAbsent(boxes, this::bake)).build();
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                        ModelData modelData, @Nullable RenderType layer) {
            var fallback = modelData.get(FALLBACK);
            return side == null && fallback != null ? fallback : List.of();
        }

        private List<BakedQuad> bake(List<AABB> boxes) {
            var result = new ArrayList<BakedQuad>();
            var bakery = new FaceBakery();
            for (AABB box : boxes) {
                var from = new Vector3f((float) box.minX * 16, (float) box.minY * 16, (float) box.minZ * 16);
                var to = new Vector3f((float) box.maxX * 16, (float) box.maxY * 16, (float) box.maxZ * 16);
                for (Direction side : Direction.values()) {
                    var face = new BlockElementFace(null, -1, "#particle", new BlockFaceUV(uv(side, from, to), 0));
                    result.add(bakery.bakeQuad(from, to, face, getParticleIcon(), side, BlockModelRotation.X0_Y0,
                            null, true));
                }
            }
            return List.copyOf(result);
        }

        private static float[] uv(Direction side, Vector3f from, Vector3f to) {
            return switch (side) {
                case DOWN -> new float[] {from.x, 16 - to.z, to.x, 16 - from.z};
                case UP -> new float[] {from.x, from.z, to.x, to.z};
                case NORTH -> new float[] {16 - to.x, 16 - to.y, 16 - from.x, 16 - from.y};
                case SOUTH -> new float[] {from.x, 16 - to.y, to.x, 16 - from.y};
                case WEST -> new float[] {from.z, 16 - to.y, to.z, 16 - from.y};
                case EAST -> new float[] {16 - to.z, 16 - to.y, 16 - from.z, 16 - from.y};
            };
        }
    }
}
