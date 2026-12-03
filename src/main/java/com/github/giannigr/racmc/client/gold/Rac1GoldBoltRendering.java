package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gold.NovalisGoldBolts;
import com.github.giannigr.racmc.gold.Rac1GoldBoltBlockEntity;
import com.github.giannigr.racmc.novalis.NovalisGoldBoltSites;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Idle block/item art and the detached, depth-tested original joint tracks. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltRendering implements BlockEntityRenderer<Rac1GoldBoltBlockEntity> {
    private static final ItemStack FALLBACK = new ItemStack(Items.GOLD_NUGGET);
    private static Rac1GoldBoltArt source;
    private static ResourceLocation[] textures;
    private static Player originalRecipient;
    private static Level originalLevel;
    private static int originalMask;

    static {
        NovalisGoldBolts.setClientSink((player, mask) -> {
            originalRecipient = player;
            originalLevel = player.level();
            originalMask = mask;
        });
    }

    public Rac1GoldBoltRendering(BlockEntityRendererProvider.Context context) {}

    @Override
    public AABB getRenderBoundingBox(Rac1GoldBoltBlockEntity bolt) {
        return new AABB(bolt.getBlockPos()).inflate(0.75);
    }

    @Override
    public void render(Rac1GoldBoltBlockEntity bolt, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (bolt.getLevel() == null) return;
        // A per-placement phase preserves the original 90 deg/s bob without a synchronized field.
        long tick = bolt.getLevel().getGameTime();
        double seconds = Rac1GoldBoltScene.idleSeconds(tick, partialTick);
        pose.pushPose();
        try {
            double y = Rac1GoldBoltScene.idleHeight(bolt.getBlockPos(), bolt.clientId(), tick, partialTick);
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
            draw(art, art.idle(), pose, buffers, textures, light);
        } else {
            Minecraft mc = Minecraft.getInstance();
            mc.getItemRenderer().renderStatic(FALLBACK, ItemDisplayContext.FIXED, light, overlay,
                    pose, buffers, mc.level, 0);
        }
    }

    /** Draw only the ready, current leased idle mesh, without polling the scene or item renderer. */
    public static boolean drawHudIcon(GuiGraphics graphics, float centerX, float centerY, float size, int frame) {
        var art = Rac1GoldBoltClient.readyHudArt();
        if (art == null || !art.idleBounds().usable() || !textures(art)) return false;
        var bounds = art.idleBounds();
        var pose = graphics.pose();
        graphics.flush();
        pose.pushPose();
        try {
            pose.translate(centerX, centerY, 150);
            float scale = size / bounds.diameter();
            pose.scale(scale, -scale, scale);
            pose.mulPose(Axis.XP.rotationDegrees(22));
            pose.mulPose(Axis.YP.rotationDegrees(38 + frame * 12));
            pose.translate(-bounds.x(), -bounds.y(), -bounds.z());
            draw(art, art.idle(), pose, graphics.bufferSource(), textures, Rac1MeshRenderer.FULL_LIGHT);
        } finally {
            pose.popPose();
        }
        return true;
    }

    @SubscribeEvent
    public static void detached(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        originalSites(event, mc, partial);
        var moment = Rac1GoldBoltClient.moment(mc.player, partial);
        if (moment != null && drawDetached(event, mc, moment, mc.player.getScale())) {
            Rac1GoldBoltPlayerRendering.firstPersonArms(event, moment);
        }
        Rac1GoldBoltClient.observedMoments(partial,
                (remote, observed) -> drawDetached(event, mc, observed, remote.getScale()));
    }

    private static void originalSites(RenderLevelStageEvent event, Minecraft mc, float partial) {
        if (mc.player == null || mc.player != originalRecipient || mc.level != originalLevel) {
            clearOriginalSites();
            return;
        }
        if (!mc.level.dimension().equals(NovalisLevel.LEVEL) || originalMask == 0) return;
        var art = Rac1GoldBoltClient.art();
        if (art == null || !textures(art)) return;
        var pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        long tick = mc.level.getGameTime();
        double seconds = Rac1GoldBoltScene.idleSeconds(tick, partial);
        for (int i = 0; i < NovalisGoldBoltSites.SITES.size(); i++) {
            if ((originalMask & 1 << i) == 0) continue;
            var site = NovalisGoldBoltSites.SITES.get(i);
            if (!Rac1GoldBoltClient.loaded(BlockPos.containing(site.pickupPoint()))
                    || !event.getFrustum().isVisible(site.clearance().inflate(.5))) continue;
            var position = site.pickupPoint().subtract(camera);
            pose.pushPose();
            try {
                pose.translate(position.x, position.y + .08 * Math.sin(seconds * Math.PI / 2), position.z);
                pose.mulPose(Axis.XP.rotationDegrees((float) ((120 * seconds) % 360)));
                pose.mulPose(Axis.ZN.rotationDegrees((float) ((40 * seconds) % 360)));
                pose.mulPose(Axis.YP.rotationDegrees((float) ((20 * seconds) % 360)));
                float scale = (float) NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
                pose.scale(scale, scale, scale);
                draw(art, art.idle(), pose, mc.renderBuffers().bufferSource(), textures, Rac1MeshRenderer.FULL_LIGHT);
            } finally {
                pose.popPose();
            }
        }
    }

    @SubscribeEvent
    public static void originalLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearOriginalSites();
    }

    private static void clearOriginalSites() {
        originalRecipient = null;
        originalLevel = null;
        originalMask = 0;
    }

    private static boolean drawDetached(RenderLevelStageEvent event, Minecraft mc,
                                        Rac1GoldBoltClient.Moment moment, float scale) {
        var scene = moment.scene();
        if (!Rac1GoldBoltClient.loaded(scene.site())) return false;
        var source = mc.level.getBlockEntity(scene.site()) instanceof Rac1GoldBoltBlockEntity live ? live : null;
        var bolt = detachedFrame(moment, scale, source != null, source == null ? null : source.clientId());
        if (bolt == null || !Rac1GoldBoltClient.loaded(BlockPos.containing(bolt.center()))) return false;
        drawDetachedMesh(moment, bolt, event.getCamera().getPosition(), event.getPoseStack(),
                mc.renderBuffers().bufferSource(), textures);
        return true;
    }

    @Nullable
    static Rac1GoldBoltScene.BoltFrame detachedFrame(Rac1GoldBoltClient.Moment moment, float scale,
                                                     boolean sourcePresent, @Nullable UUID sourceId) {
        var scene = moment.scene();
        // Let the old incarnation finish drawing if the stage packet beats native removal.
        // Seeing a new incarnation in the cell cannot hold back the accepted scene.
        if (!moment.boltInFlight() || sourcePresent && (sourceId == null || sourceId.equals(scene.placementId()))) {
            return null;
        }
        return scene.bolt(moment.sample(), scale);
    }

    static void drawDetachedMesh(Rac1GoldBoltClient.Moment moment, Rac1GoldBoltScene.BoltFrame bolt,
                                 Vec3 camera, PoseStack pose, MultiBufferSource buffers,
                                 ResourceLocation[] localTextures) {
        var scene = moment.scene();
        var location = bolt.origin().subtract(camera);
        pose.pushPose();
        try {
            pose.translate(location.x, location.y, location.z);
            pose.mulPose(Axis.YP.rotation(scene.yaw()));
            var art = scene.art();
            draw(art, art.pickup(moment.sample().seconds()), pose, buffers, localTextures, Rac1MeshRenderer.FULL_LIGHT);
        } finally {
            pose.popPose();
        }
    }

    private static void draw(Rac1GoldBoltArt art, Rac1GoldBoltArt.Pose frame, PoseStack pose,
                             MultiBufferSource buffers, ResourceLocation[] localTextures, int light) {
        Rac1MeshRenderer.render(pose, buffers, art.asset().mesh(), frame.positions(), frame.normals(),
                localTextures, light, buffers instanceof MultiBufferSource.BufferSource);
    }

    static boolean textures(Rac1GoldBoltArt art) {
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
