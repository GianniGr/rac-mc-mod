package com.github.giannigr.racmc.presentation.client.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.hoverboard.Hoverboards;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class HoverboardRenderer extends EntityRenderer<Rac1Hoverboard> {
    record DeckPart(Block block, AABB bounds) {}

    static final List<DeckPart> FALLBACK_DECK = List.of(
            new DeckPart(Blocks.GRAY_CONCRETE, new AABB(-.22, -.10, -.35, .22, 0, .34)),
            new DeckPart(Blocks.CYAN_CONCRETE, new AABB(-.16, -.08, .34, .16, 0, .42)),
            new DeckPart(Blocks.ORANGE_CONCRETE, new AABB(-.15, -.11, -.41, .15, -.055, -.33)));

    private HoverboardRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.36F;
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Hoverboards.TYPE.get(), HoverboardRenderer::new);
    }

    @Override public void render(Rac1Hoverboard board, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        int airTicks = board.visualAirTicks();
        if (airTicks > 0) {
            // Match LevelRenderer's interpolated render origin.
            var feet = new Vec3(board.xOld, board.yOld, board.zOld).lerp(board.position(), partialTick);
            // Read only client collision below the native footprint. At low altitude use
            // the neutral deck on takeoff/landing rather than pitching a tip through support.
            AABB footprint = board.getType().getDimensions().makeBoundingBox(feet);
            var below = new AABB(footprint.minX, feet.y - HoverboardVisuals.AIR_POSE_CLEARANCE, footprint.minZ,
                    footprint.maxX, feet.y, footprint.maxZ);
            if (board.level().getBlockCollisions(board, below).iterator().hasNext()) airTicks = 0;
        }
        drawBoard(poses, buffers, light, yaw, board.visualBank(partialTick), airTicks, partialTick, board.isRampJump());
        super.render(board, yaw, partialTick, poses, buffers, light);
    }

    /** Render from feet origin. Also usable by a native rival display with no player-board authority. */
    public static void drawBoard(PoseStack poses, MultiBufferSource buffers, int light, float yaw,
                                 float bank, int airTicks, float partialTick) {
        drawBoard(poses, buffers, light, yaw, bank, airTicks, partialTick, false);
    }

    private static void drawBoard(PoseStack poses, MultiBufferSource buffers, int light, float yaw,
                                  float bank, int airTicks, float partialTick, boolean ramp) {
        poses.pushPose();
        try {
            HoverboardVisuals.poseDeck(poses, yaw, bank);
            drawDeck(poses, buffers, light, airTicks, partialTick, ramp);
        } finally {
            poses.popPose();
        }
    }

    static void drawDeck(PoseStack poses, MultiBufferSource buffers, int light,
                         int airTicks, float partialTick, boolean ramp) {
        HoverboardResources.request();
        var art = HoverboardResources.get();
        if (art != null && art.textures().length != 0 && art.neutral() != null) {
            HoverboardVisuals.poseRetail(poses, false);
            var frames = ramp ? art.ramp() : art.jump();
            var sample = airTicks > 0
                    ? frames[Math.min(frames.length - 1, (int) ((airTicks - 1 + partialTick) * 1.5F))]
                    : art.neutral();
            Rac1MeshRenderer.render(poses, buffers, art.media().art().mesh(), sample.positions(),
                    sample.normals(), art.textures(), light, false);
        } else {
            HoverboardVisuals.poseFallback(poses);
            for (var part : FALLBACK_DECK) box(poses, buffers, light, part);
        }
    }

    private static void box(PoseStack poses, MultiBufferSource buffers, int light, DeckPart part) {
        var bounds = part.bounds();
        poses.pushPose();
        poses.translate(bounds.minX, bounds.minY, bounds.minZ);
        poses.scale((float) bounds.getXsize(), (float) bounds.getYsize(), (float) bounds.getZsize());
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(part.block().defaultBlockState(), poses,
                buffers, light, OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    @Override public ResourceLocation getTextureLocation(Rac1Hoverboard board) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
