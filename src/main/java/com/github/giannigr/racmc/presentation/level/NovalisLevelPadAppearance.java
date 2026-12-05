package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Replaces the native pad's model faces only where the original art covers them. */
final class NovalisLevelPadAppearance {
    private static final ResourceLocation PAD = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "novalis_exterior_pad");
    private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();
    private static volatile AABB covered;
    private static Attachment attachment;

    private NovalisLevelPadAppearance() {}

    static void bake(ModelEvent.ModifyBakingResult event) {
        event.getModels().replaceAll((location, model) ->
                PAD.equals(location.id()) && !ModelResourceLocation.INVENTORY_VARIANT.equals(location.variant())
                        ? new PadModel(model) : model);
    }

    static void cover(ClientLevel level, LevelRenderer renderer, @Nullable AABB bounds) {
        if (bounds == null) {
            clearCoverage();
            return;
        }
        var client = Minecraft.getInstance();
        if (client.level != level || client.levelRenderer != renderer) {
            return;
        }
        ViewArea view = ((NovalisLevelViewAccess) renderer).racmc$novalisViewArea();
        if (view == null || view.getLevelHeightAccessor() != level) {
            return;
        }
        boolean sameView = attachment != null && attachment.matches(level, renderer, view);
        AABB previous = sameView ? covered : null;
        if (previous == bounds) {
            return;
        }
        attachment = new Attachment(level, renderer, view);
        covered = bounds;
        dirty(renderer, previous == null ? bounds : previous.minmax(bounds));
    }

    static void clearCoverage() {
        AABB previous = covered;
        Attachment owner = attachment;
        covered = null;
        attachment = null;
        if (previous != null && owner != null && owner.isLive(Minecraft.getInstance())) {
            dirty(owner.renderer(), previous);
        }
    }

    private static void dirty(LevelRenderer renderer, AABB bounds) {
        BlockPos min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        BlockPos max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        renderer.setBlocksDirty(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
    }

    private record Attachment(ClientLevel level, LevelRenderer renderer, ViewArea view) {
        boolean matches(ClientLevel level, LevelRenderer renderer, ViewArea view) {
            return this.level == level && this.renderer == renderer && this.view == view;
        }

        boolean isLive(Minecraft client) {
            return client != null && client.level == level && client.levelRenderer == renderer
                    && ((NovalisLevelViewAccess) renderer).racmc$novalisViewArea() == view;
        }
    }

    private static final class PadModel extends BakedModelWrapper<BakedModel> {
        PadModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            ModelData data = super.getModelData(level, pos, state, modelData);
            AABB coverage = covered;
            return coverage != null && coverage.intersects(new AABB(pos))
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
