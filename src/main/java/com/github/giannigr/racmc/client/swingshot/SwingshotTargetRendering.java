package com.github.giannigr.racmc.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.SwingshotMedia;
import com.github.giannigr.racmc.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

final class SwingshotTargetRendering<T extends BlockEntity> implements BlockEntityRenderer<T> {
    static final Rac1ItemTextureLease<ResourceLocation> PULL =
            Rac1ImportedItemDrawing.textures("swingshot_pull_target");
    static final Rac1ItemTextureLease<ResourceLocation> SWING =
            Rac1ImportedItemDrawing.textures("swingshot_swing_target");
    private static final Map<BlockEntity, Facing> FACINGS = new WeakHashMap<>();

    private final Function<T, SwingshotPresentation.Target> transform;

    SwingshotTargetRendering(Function<T, SwingshotPresentation.Target> transform) {
        this.transform = transform;
    }

    static void baked(ModelEvent.ModifyBakingResult event) {
        var pull = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot_pull_target");
        var swing = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot_swing_target");
        event.getModels().computeIfPresent(new ModelResourceLocation(pull, ""), (id, model) -> new TargetModel(model));
        event.getModels().computeIfPresent(new ModelResourceLocation(swing, ""), (id, model) -> new TargetModel(model));
    }

    static void clear() {
        PULL.clear();
        SWING.clear();
        FACINGS.clear();
    }

    @Override public AABB getRenderBoundingBox(T block) {
        return new AABB(block.getBlockPos()).inflate(1.5);
    }

    @Override public void render(T block, float partial, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay) {
        var target = transform.apply(block);
        var media = SwingshotMediaSlot.get();
        boolean pull = target.classId() == SwingshotMedia.PULL_TARGET;
        if (media == null || (pull ? media.pullTarget() == null : media.swingTarget() == null)) {
            fallback(block, pose, buffers, light, overlay);
            return;
        }
        Vec3 anchor = target.anchor();
        var pos = block.getBlockPos();
        long tick = block.getLevel().getGameTime();
        pose.pushPose();
        try {
            pose.translate(anchor.x - pos.getX(), anchor.y - pos.getY(), anchor.z - pos.getZ());
            if (pull) {
                var art = media.pullTarget();
                var anim = SwingshotPose.pullTarget(art, tick, partial);
                SwingshotItemRendering.draw(art, anim, PULL, pose, buffers, light, false);
            } else {
                var client = Minecraft.getInstance();
                var player = client.player;
                float yaw = 0;
                if (player != null) {
                    var facing = FACINGS.computeIfAbsent(block, key -> new Facing());
                    yaw = facing.yaw(player.position().subtract(anchor), tick, partial);
                }
                var art = media.swingTarget();
                var textures = SWING.get(art, Rac1ImportedItemDrawing.epoch(), art.textures())
                        .toArray(ResourceLocation[]::new);
                pose.pushPose();
                try {
                    pose.mulPose(Axis.YP.rotationDegrees(yaw));
                    Rac1MeshRenderer.render(pose, buffers, art.mesh(), textures, light, false);
                } finally {
                    pose.popPose();
                }
                var glint = SwingshotTargetGlint.material();
                if (glint != null) {
                    var across = new Vec3(0, 0, -1).yRot(yaw * Mth.DEG_TO_RAD);
                    SwingshotTargetGlint.render(pose, buffers, client.gameRenderer.getMainCamera(), glint,
                            new SwingshotTargetGlint.Anchor(anchor, across), 1, tick + (double) partial);
                }
            }
        } finally {
            pose.popPose();
        }
    }

    private static void fallback(BlockEntity block, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = block.getBlockState();
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var baked = fallbackModel(renderer.getBlockModel(state));
        var layers = baked.getRenderTypes(state, RandomSource.create(state.getSeed(block.getBlockPos())), ModelData.EMPTY);
        for (var layer : layers) {
            var buffer = buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer, false));
            renderer.getModelRenderer().renderModel(pose.last(), buffer, state, baked, 1, 1, 1, light, overlay,
                    ModelData.EMPTY, layer);
        }
    }

    static BakedModel fallbackModel(BakedModel baked) {
        return baked instanceof TargetModel target ? target.fallback() : baked;
    }

    /**
     * The chunk never stores a second copy, regardless of media state. Retain all
     * ordinary item models/particle icons and the original model for the BER fallback.
     */
    private static final class TargetModel extends BakedModelWrapper<BakedModel> {
        TargetModel(BakedModel baked) { super(baked); }

        BakedModel fallback() { return originalModel; }

        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return List.of();
        }

        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random,
                                                  ModelData data, RenderType type) {
            return List.of();
        }
    }

    /** Convert the source yaw (facing +X at zero) and bounded turn to the client tick rate. */
    private static final class Facing {
        private float angle, previous, velocity;
        private long updated = Long.MIN_VALUE;

        float yaw(Vec3 direction, long tick, float partial) {
            if (tick != updated) {
                updated = tick;
                previous = angle;
                float target = (float) Math.toDegrees(Math.atan2(-direction.z, direction.x));
                float remaining = Mth.wrapDegrees(target - angle);
                float desired = Math.copySign(Math.min(36, (float) Math.sqrt(1.8 * Math.abs(remaining))), remaining);
                velocity += Math.clamp(desired - velocity, -.9f, .9f);
                if (Math.signum(remaining) == Math.signum(velocity) && Math.abs(remaining) < Math.abs(velocity)) {
                    angle = target;
                    velocity = 0;
                } else {
                    angle = Mth.wrapDegrees(angle + velocity);
                }
            }
            return Mth.rotLerp(partial, previous, angle);
        }
    }
}
