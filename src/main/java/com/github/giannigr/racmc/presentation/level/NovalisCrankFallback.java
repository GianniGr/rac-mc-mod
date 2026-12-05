package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.crank.CrankClient;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** Media-free silhouettes with the same accepted receiver transform, including the remote gate. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisCrankFallback {
    private static final AABB BASE = new AABB(-.27, 0, -.27, .27, .17, .27);
    private static final AABB POST = new AABB(-.11, .13, -.11, .11, .62, .11);
    private static final AABB GRIP = new AABB(-.19, .62, -.16, .19, .81, .16);

    private NovalisCrankFallback() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !CrankClient.installed(mc.level, 296) && !CrankClient.installed(mc.level, 297)
                || Rac1LevelDisplay.crankArt(mc.level) != null) return;
        var eye = event.getCamera().getPosition();
        var poses = event.getPoseStack();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        try (var vertices = new ByteBufferBuilder(16384)) {
            var buffers = MultiBufferSource.immediate(vertices);
            for (var receiver : NovalisMechanismTracks.RECEIVERS) {
                if (!CrankClient.installed(mc.level, receiver.crankPlacement())) continue;
                var pose = receiver.track().sample(CrankClient.progress(mc.level, receiver.crankPlacement(), partial));
                if (!mc.level.hasChunkAt(BlockPos.containing(pose.pivot()))) continue;
                var matrix = NovalisCrankRenderPose.matrix(pose);
                for (AABB piece : receiver.track().localPieces()) {
                    if (visible(event, matrix, piece)) {
                        block(mc, poses, buffers, eye, matrix, piece, Blocks.IRON_BLOCK.defaultBlockState(), pose.pivot());
                    }
                }
            }
            for (int i = 0; i < NovalisCranks.PLACEMENTS.size(); i++) {
                int id = 296 + i;
                var frame = CrankClient.frame(mc.level, id);
                var placement = NovalisCranks.PLACEMENTS.get(i);
                if (frame == null || !mc.level.hasChunkAt(BlockPos.containing(placement.anchor()))) continue;
                double sink = CrankClient.sink(mc.level, id, partial);
                Vec3 pivot = placement.anchor().add(0, -sink, 0);
                var matrix = new Matrix4d().translation(pivot.x, pivot.y, pivot.z).rotateY(
                        CrankClient.progress(mc.level, id, partial) * Math.TAU - Math.toRadians(90 + placement.restYaw()));
                if (!visible(event, matrix, new AABB(-.27, 0, -.27, .27, .81, .27))) continue;
                block(mc, poses, buffers, eye, matrix, BASE, Blocks.IRON_BLOCK.defaultBlockState(), pivot);
                block(mc, poses, buffers, eye, matrix, POST, Blocks.COPPER_BLOCK.defaultBlockState(), pivot);
                block(mc, poses, buffers, eye, matrix, GRIP, Blocks.GOLD_BLOCK.defaultBlockState(), pivot);
            }
            buffers.endBatch();
        }
    }

    private static boolean visible(RenderLevelStageEvent event, Matrix4dc matrix, AABB local) {
        var min = new Vector3d();
        var max = new Vector3d();
        matrix.transformAab(local.minX, local.minY, local.minZ, local.maxX, local.maxY, local.maxZ, min, max);
        return event.getFrustum().isVisible(new AABB(min.x, min.y, min.z, max.x, max.y, max.z));
    }

    private static void block(Minecraft mc, PoseStack poses, MultiBufferSource.BufferSource buffers, Vec3 eye,
            Matrix4dc pose, AABB box, BlockState block, Vec3 pivot) {
        poses.pushPose();
        try {
            var relative = new Matrix4d().translation(-eye.x, -eye.y, -eye.z).mul(pose)
                    .translate(box.minX, box.minY, box.minZ).scale(box.getXsize(), box.getYsize(), box.getZsize());
            poses.mulPose(new Matrix4f(relative));
            mc.getBlockRenderer().renderSingleBlock(block, poses, buffers,
                    LevelRenderer.getLightColor(mc.level, BlockPos.containing(pivot)), OverlayTexture.NO_OVERLAY);
        } finally {
            poses.popPose();
        }
    }
}
