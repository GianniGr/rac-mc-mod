package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomBot;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCanister;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public final class DoomEntityDrawing {
    private static final Rac1ItemTextureLease<ResourceLocation> CANISTER =
            Rac1ImportedItemDrawing.textures("doom_canister");
    private static final Rac1ItemTextureLease<ResourceLocation> BOT =
            Rac1ImportedItemDrawing.textures("doom_bot");
    private static DoomMedia measured;
    private static float[] bounds;

    private DoomEntityDrawing() {}

    static void invalidate() {
        CANISTER.clear();
        BOT.clear();
        measured = null;
        bounds = null;
    }

    static void canister(DoomMedia media, PoseStack poses, MultiBufferSource buffers, int light, float size) {
        if (measured != media) {
            measured = media;
            bounds = Rac1ImportedItemPose.bounds(media.canister().mesh().positions());
        }
        float[] box = bounds;
        float extent = Math.max(box[3] - box[0], Math.max(box[4] - box[1], box[5] - box[2]));
        float scale = .43f * size / extent;
        poses.pushPose();
        try {
            poses.scale(scale, scale, scale);
            poses.translate(-(box[0] + box[3]) / 2, -(box[1] + box[4]) / 2, -(box[2] + box[5]) / 2);
            Rac1MeshRenderer.render(poses, buffers, media.canister().mesh(),
                    CANISTER.get(media, Rac1ImportedItemDrawing.epoch(), media.canister().textures())
                            .toArray(ResourceLocation[]::new), light, false);
        } finally {
            poses.popPose();
        }
    }

    public static final class Canister extends EntityRenderer<DoomCanister> {
        public Canister(EntityRendererProvider.Context context) { super(context); }

        @Override public Vec3 getRenderOffset(DoomCanister entity, float partial) {
            return DoomClient.flightOffset(entity, partial);
        }

        @Override public void render(DoomCanister entity, float yaw, float partial, PoseStack poses,
                                     MultiBufferSource buffers, int light) {
            var media = DoomResources.get();
            if (media == null || entity.casterId() == 0) return;
            float age = Math.max(0, entity.phaseAge() + partial);
            float size = switch (entity.phase()) {
                case FLIGHT -> Math.min(1, .5f + age / 12);
                case OPEN -> 1;
                case FADING -> (float) Math.pow(.92, age * 3);
            };
            poses.pushPose();
            try {
                poses.translate(0, .13, 0);
                poses.mulPose(Axis.YP.rotationDegrees(180 - yaw));
                if (entity.phase() == DoomCanister.Phase.FLIGHT) poses.mulPose(Axis.XP.rotation(age * .45f));
                canister(media, poses, buffers, light, size);
            } finally {
                poses.popPose();
            }
            if (entity.phase() == DoomCanister.Phase.FLIGHT
                    || entity.phase() == DoomCanister.Phase.OPEN && entity.releasedAgents() < 2)
                DoomVisuals.glow(media, poses, buffers, age, size);
        }

        @Override public ResourceLocation getTextureLocation(DoomCanister entity) {
            return MissingTextureAtlasSprite.getLocation();
        }
    }

    public static final class Bot extends EntityRenderer<DoomBot> {
        private record Motion(int sequence, int started) {}
        private final WeakHashMap<DoomBot, Motion> clocks = new WeakHashMap<>();

        public Bot(EntityRendererProvider.Context context) { super(context); }

        @Override public void render(DoomBot entity, float yaw, float partial, PoseStack poses,
                                     MultiBufferSource buffers, int light) {
            var media = DoomResources.get();
            if (media == null) return;
            int sequence = entity.sequence();
            var motion = clocks.get(entity);
            if (motion == null || motion.sequence != sequence) {
                motion = new Motion(sequence, entity.tickCount);
                clocks.put(entity, motion);
            }
            var art = media.bot();
            float age = (entity.tickCount - motion.started + partial) / 20 * entity.animationSpeed();
            var sample = Rac1ImportedItemPose.sample(art, sequence, age);
            if (sample.positions().length == 0) return;
            poses.pushPose();
            try {
                float steering = Mth.rotLerp(partial, entity.yRotO, entity.getYRot());
                poses.mulPose(Axis.YP.rotationDegrees(travelRotation(
                        entity.getX() - entity.xo, entity.getZ() - entity.zo, steering)));
                if (entity.isGold()) {
                    float scale = entity.getScale();
                    poses.scale(scale, scale, scale);
                }
                Rac1MeshRenderer.render(poses, buffers, art.mesh(), sample.positions(), sample.normals(),
                        BOT.get(media, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new),
                        light, false);
            } finally {
                poses.popPose();
            }
        }

        static float travelRotation(double dx, double dz, float steering) {
            // Class 186 walks and hops along original +X at zero yaw. The importer
            // leaves +X intact; vanilla yaw zero travels along +Z. Use the same
            // displacement the renderer interpolates, including turns and jumps.
            if (dx * dx + dz * dz > 1e-5) steering = (float) Math.toDegrees(Math.atan2(-dx, dz));
            return -90 - steering;
        }

        @Override public ResourceLocation getTextureLocation(DoomBot entity) {
            return MissingTextureAtlasSprite.getLocation();
        }
    }
}
