package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.decoy.Rac1Decoy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import org.joml.Quaternionf;

public final class DecoyRenderer extends EntityRenderer<Rac1Decoy> {
    static final float WORLD_SCALE = .64f;
    static final float DEPLOYED_HEIGHT_SCALE = .74f;

    public DecoyRenderer(EntityRendererProvider.Context context) { super(context); }

    @Override public ResourceLocation getTextureLocation(Rac1Decoy decoy) {
        return MissingTextureAtlasSprite.getLocation(); // the retail mesh owns the actual texture binding
    }

    @Override public void render(Rac1Decoy entity, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        var media = DecoyMedia.get();
        if (media == null) return;
        float age = entity.phaseAge() + partial;
        var phase = entity.phase();
        float size = switch (phase) {
            case FLIGHT -> Math.min(WORLD_SCALE, DecoyGloveView.HELD_SCALE + age * .06f);
            case WALL, INFLATED, DEFLATE -> WORLD_SCALE;
            case SHRINK -> WORLD_SCALE * (float) Math.pow(.94, age);
        };
        boolean onFloor = entity.surface() == Direction.UP && phase != Rac1Decoy.Phase.FLIGHT
                && phase != Rac1Decoy.Phase.WALL;
        float heightBlend = !onFloor ? 0 : switch (phase) {
            case INFLATED -> Math.clamp(age / 4, 0, 1);
            case DEFLATE -> 1 - Math.clamp(age / 20, 0, 1);
            case SHRINK -> entity.shrinksInflated() ? 1 : 0;
            default -> 0;
        };
        // The retail inflatable is taller than neutral Ratchet. Increase its
        // standing stature while retaining the existing horizontal footprint.
        float height = deployedHeight(size, heightBlend);
        var art = actor(media, entity.isGold());
        var pose = switch (phase) {
            case FLIGHT -> DecoyGloveView.sample(art, 0, 0, false);
            case WALL, INFLATED -> {
                var inflate = art.animations()[1];
                float duration = inflate.times()[inflate.keyCount() - 1];
                float seconds = age / 20;
                yield seconds < duration ? DecoyGloveView.sample(art, 1, seconds, false)
                        : DecoyGloveView.sample(art, 2, seconds - duration, false);
            }
            case DEFLATE -> DecoyGloveView.deflate(art, Math.clamp(age / 20, 0, 1));
            case SHRINK -> DecoyGloveView.sample(art, entity.shrinksInflated() ? 2 : 0, 0, false);
        };
        poses.pushPose();
        try {
            if (entity.surface() != Direction.UP) {
                var normal = entity.surface().getNormal();
                var tilt = new Quaternionf().rotationTo(0, 1, 0, normal.getX(), normal.getY(), normal.getZ());
                poses.mulPose(phase == Rac1Decoy.Phase.WALL
                        ? new Quaternionf().slerp(tilt, 1 - (float) Math.pow(.73, age)) : tilt);
            }
            poses.mulPose(Axis.YP.rotationDegrees(-yaw));
            if (onFloor) poses.translate(0, -sole(pose.vertices()) * height, 0);
            renderPose(art, pose, size, height, poses, hitFlash(entity, partial, buffers), light);
        } finally {
            poses.popPose();
        }
    }

    private static final com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("decoy_inflatable");

    static void draw(DecoyGloveArt.Media media, boolean gold, int sequence, float seconds, float size, PoseStack poses,
                      MultiBufferSource buffers, int light) {
        var art = actor(media, gold);
        renderPose(art, DecoyGloveView.sample(art, sequence, seconds, false), size, size, poses, buffers, light);
    }

    private static Rac1AnimatedAsset actor(DecoyGloveArt.Media media, boolean gold) {
        var imported = gold ? Rac1GoldWeaponDrawing.decoy() : null;
        return imported != null ? imported : media.decoy();
    }

    static float deployedHeight(float size, float blend) {
        return size * (1 + (DEPLOYED_HEIGHT_SCALE / WORLD_SCALE - 1) * blend);
    }

    static float sole(float[] vertices) {
        float base = Float.POSITIVE_INFINITY;
        for (int i = 1; i < vertices.length; i += 3) base = Math.min(base, vertices[i]);
        return base;
    }

    private static void renderPose(Rac1AnimatedAsset art, DecoyGloveView.Sample pose, float width, float height, PoseStack poses,
                                   MultiBufferSource buffers, int light) {
        var textures = art.classNumber() == DecoyGloveArt.DECOY_CLASS
                ? TEXTURES.get(art, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new)
                : Rac1GoldWeaponDrawing.decoyTextures(art);
        poses.scale(width, height, width);
        Rac1MeshRenderer.render(poses, buffers, art.mesh(), pose.vertices(), pose.normals(), textures, light, false);
    }

    static void clearMedia() { TEXTURES.clear(); }

    private static MultiBufferSource hitFlash(Rac1Decoy entity, float partial, MultiBufferSource buffers) {
        if (entity.hurtTime <= 0) return buffers;
        // The source rises for four 60 Hz counts and fades for fifteen. Native tracking supplies the hit edge.
        float age = (10 - entity.hurtTime + partial) * 3;
        float strength = Math.clamp(Math.min(age / 4, (19 - age) / 15), 0, 1);
        if (strength == 0) return buffers;
        float tint = 1 - .75f * strength;
        return type -> new VertexConsumerWrapper(buffers.getBuffer(type)) {
            @Override public VertexConsumer setColor(int r, int g, int b, int a) {
                return super.setColor(r, Math.round(g * tint), Math.round(b * tint), a);
            }
        };
    }
}
