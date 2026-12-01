package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gold.Rac1GoldBoltBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Idle block/item art and the collector's detached, depth-tested original joint track. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltRendering implements BlockEntityRenderer<Rac1GoldBoltBlockEntity> {
    private static final ItemStack FALLBACK = new ItemStack(Items.GOLD_NUGGET);
    private static Rac1GoldBoltArt source;
    private static ResourceLocation[] textures;

    public Rac1GoldBoltRendering(BlockEntityRendererProvider.Context context) {}

    @Override
    public AABB getRenderBoundingBox(Rac1GoldBoltBlockEntity bolt) {
        return new AABB(bolt.getBlockPos()).inflate(0.75);
    }

    @Override
    public void render(Rac1GoldBoltBlockEntity bolt, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (!Rac1GoldBoltClient.visible(bolt.clientId()) || bolt.getLevel() == null) return;
        // A per-placement phase preserves the original 90 deg/s bob without a synchronized field.
        double phase = Math.floorMod(bolt.clientId().hashCode(), 360);
        double seconds = (bolt.getLevel().getGameTime() % 3600 + partialTick) / 20.0;
        pose.pushPose();
        try {
            double y = 0.5 + 0.30 * Math.sin(Math.toRadians(phase + 90 * seconds));
            pose.translate(0.5, y, 0.5);
            pose.mulPose(Axis.XP.rotationDegrees((float) ((120 * seconds) % 360)));
            pose.mulPose(Axis.ZN.rotationDegrees((float) ((40 * seconds) % 360)));
            pose.mulPose(Axis.YP.rotationDegrees((float) ((20 * seconds) % 360)));
            idle(pose, buffers, light, overlay);
        } finally {
            pose.popPose();
        }
    }

    private static void idle(PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Rac1GoldBoltArt art = Rac1GoldBoltClient.art();
        if (art != null && textures(art)) {
            draw(art, art.idle(), pose, buffers, light);
        } else {
            Minecraft mc = Minecraft.getInstance();
            mc.getItemRenderer().renderStatic(FALLBACK, ItemDisplayContext.FIXED, light, overlay,
                    pose, buffers, mc.level, 0);
        }
    }

    @SubscribeEvent
    public static void detached(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        long now = System.nanoTime();
        var scene = Rac1GoldBoltClient.currentScene(now);
        if (scene == null) return;
        if (!textures(scene.art())) {
            Rac1GoldBoltClient.visualFailure(now);
            return;
        }
        var camera = event.getCamera().getPosition();
        var location = scene.root().subtract(camera);
        var pose = event.getPoseStack();
        pose.pushPose();
        try {
            pose.translate(location.x, location.y, location.z);
            pose.mulPose(Axis.YP.rotation(scene.yaw()));
            draw(scene.art(), scene.art().pickup(Rac1GoldBoltClient.elapsed(now)), pose,
                    Minecraft.getInstance().renderBuffers().bufferSource(), Rac1MeshRenderer.FULL_LIGHT);
        } finally {
            pose.popPose();
        }
    }

    private static void draw(Rac1GoldBoltArt art, Rac1GoldBoltArt.Pose frame, PoseStack pose,
                             MultiBufferSource buffers, int light) {
        Rac1MeshRenderer.render(pose, buffers, art.asset().mesh(), frame.positions(), frame.normals(),
                textures, light, buffers instanceof MultiBufferSource.BufferSource);
    }

    private static boolean textures(Rac1GoldBoltArt art) {
        if (source != art) {
            releaseTextures();
            source = art;
            var original = art.asset().textures();
            textures = new ResourceLocation[original.length];
            try {
                for (int i = 0; i < original.length; i++) {
                    textures[i] = Rac1ClientTextures.register("gold_bolt_" + i, original[i]);
                }
            } catch (RuntimeException failure) {
                releaseTextures();
                source = art; // Do not retry until resource/media invalidation.
                RacMcMod.LOGGER.debug("Gold Bolt texture upload unavailable");
            }
        }
        return textures != null;
    }

    static void releaseTextures() {
        if (textures != null) {
            for (var texture : textures) Rac1ClientTextures.release(texture);
        }
        textures = null;
        source = null;
    }

    public static final class Item extends BlockEntityWithoutLevelRenderer {
        public Item() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                 MultiBufferSource buffers, int light, int overlay) {
            pose.pushPose();
            try {
                pose.translate(0.5, 0.5, 0.5);
                idle(pose, buffers, context == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light, overlay);
            } finally {
                pose.popPose();
            }
        }
    }
}
