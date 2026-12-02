package com.github.giannigr.racmc.client.race;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1Animation;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.hoverboard.HoverboardRenderer;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.race.RaceScene;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Rilgar's four 717s share one verified client-local actor. This never creates a world entity. */
final class RivalPresentation {
    private static long generation = Long.MIN_VALUE;
    private static CompletableFuture<Rac1AnimatedAsset> pending;
    private static boolean attempted;
    private static Rac1AnimatedAsset actor;
    private static Rac1Animation ride;
    private static ResourceLocation[] textures;
    private static float[] positions;
    private static float[] normals;

    private RivalPresentation() {}

    static void tick(boolean active) {
        var media = RacMcClient.media();
        if (!media.isReady() || media.isChecking()) {
            reset();
            return;
        }
        if (generation != media.generation()) {
            reset();
            generation = media.generation();
        }
        if (pending != null && pending.isDone()) {
            try {
                var art = pending.join();
                ride = Arrays.stream(art.animations()).filter(animation -> animation.name().equals("sequence_0"))
                        .findFirst().orElseThrow();
                actor = art;
                positions = new float[actor.mesh().positions().length];
                normals = new float[actor.mesh().normals().length];
            } catch (RuntimeException failure) {
                RacMcMod.LOGGER.warn("Original Rilgar rival art unavailable ({})", failure.getClass().getSimpleName());
            }
            pending = null;
        }
        if (!active || attempted) return;
        var cache = RacMcClient.assets().content().orElse(null);
        var path = media.configuredPath().orElse(null);
        if (cache == null || path == null) return;
        attempted = true;
        long request = generation;
        pending = CompletableFuture.supplyAsync(() -> {
            try (var lease = media.lease(path, cache.discKey())) {
                if (lease.generation() != request) throw new IllegalStateException("Rilgar media changed");
                var result = Rac1AssetExtractor.readAnimatedAsset(Rac1LevelAssets.load(lease, 5), 717);
                lease.checkValid();
                return result;
            } catch (Exception failure) {
                throw new CompletionException(failure);
            }
        }, Util.backgroundExecutor());
    }

    static void reset() {
        if (pending != null) pending.cancel(false);
        pending = null;
        attempted = false;
        actor = null;
        ride = null;
        if (textures != null) for (ResourceLocation texture : textures) Rac1ClientTextures.release(texture);
        textures = null;
        positions = null;
        normals = null;
    }

    static void render(RenderLevelStageEvent event, ClientLevel world, RaceScene previous, RaceScene frame) {
        if (frame.racers().stream().noneMatch(RaceScene.Racer::rival)) return;
        var camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var pose = new PoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        boolean original = actor != null && generation == RacMcClient.media().generation() && RacMcClient.media().isReady();
        if (original) {
            if (textures == null) {
                textures = new ResourceLocation[actor.textures().length];
                for (int i = 0; i < textures.length; i++) {
                    if (actor.textures()[i] != null) textures[i] = Rac1ClientTextures.register(
                            "rilgar_rival_" + i, actor.textures()[i]);
                }
            }
            float seconds = frame.elapsedTicks() / 20f;
            Rac1AnimationEvaluator.pose(actor.mesh(),
                    Rac1AnimationEvaluator.evaluate(actor.skeleton(), ride, seconds, Rac1AssetExtractor.UNIT_SCALE),
                    positions, normals);
        }
        for (var rival : frame.racers()) {
            if (!rival.rival()) continue;
            var prior = previous == null ? rival : previous.racers().stream()
                    .filter(sample -> sample.rival() && sample.slot() == rival.slot()).findFirst().orElse(rival);
            var feet = prior.feet().lerp(rival.feet(), partial);
            if (!world.hasChunkAt(BlockPos.containing(feet)) || !event.getFrustum().isVisible(
                    new AABB(feet.add(-1, 0, -1), feet.add(1, 2, 1)))) continue;
            float yaw = Mth.rotLerp(partial, prior.yaw(), rival.yaw());
            int light = LevelRenderer.getLightColor(world, BlockPos.containing(feet.add(0, 0.7, 0)));
            pose.pushPose();
            var relative = feet.subtract(camera);
            pose.translate(relative.x, relative.y, relative.z);
            draw(pose, buffers, yaw, light, rival.slot() - 1, original, partial);
            pose.popPose();
        }
    }

    private static void draw(PoseStack pose, MultiBufferSource buffers, float yaw, int light, int rival,
                             boolean original, float partial) {
        HoverboardRenderer.drawBoard(pose, buffers, light, yaw, 0, 0, partial);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.translate(0, Rac1Hoverboard.DECK_HEIGHT, 0);
        if (original) {
            // The converted model's forward is +X; the board-facing native frame uses +Z.
            pose.mulPose(Axis.YP.rotationDegrees(-90));
            pose.scale(.75f, .75f, (rival & 1) == 0 ? .75f : -.75f);
            Rac1MeshRenderer.render(pose, buffers, actor.mesh(), positions, normals, textures, light, true);
        } else {
            Block coat = switch (rival) {
                case 0 -> Blocks.BLUE_TERRACOTTA;
                case 1 -> Blocks.RED_TERRACOTTA;
                case 2 -> Blocks.GREEN_TERRACOTTA;
                default -> Blocks.YELLOW_TERRACOTTA;
            };
            block(pose, buffers, coat, -.26f, 0, -.13f, .52f, .59f, .33f, light);
            block(pose, buffers, Blocks.BROWN_TERRACOTTA, -.19f, .56f, -.05f, .38f, .34f, .35f, light);
        }
    }

    private static void block(PoseStack pose, MultiBufferSource buffers, Block block,
                              float x, float y, float z, float w, float h, float d, int light) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(w, h, d);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(), pose, buffers,
                light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
