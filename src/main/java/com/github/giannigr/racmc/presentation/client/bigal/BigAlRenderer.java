package com.github.giannigr.racmc.presentation.client.bigal;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.content.bigal.BigAl;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class BigAlRenderer extends EntityRenderer<BigAl> {
    private static final ResourceLocation FALLBACK =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");

    private final VillagerModel<BigAl> fallback;
    private float[] positions = new float[0];
    private float[] normals = new float[0];

    private BigAlRenderer(EntityRendererProvider.Context context) {
        super(context);
        fallback = new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER));
        fallback.hatVisible(false);
        fallback.getHead().visible = true;
        shadowRadius = .6f;
    }

    @SubscribeEvent public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RacMcEntities.BIG_AL.get(), BigAlRenderer::new);
    }

    @SubscribeEvent public static void registerEggColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? 0xFF2D425C : 0xFFFFB258,
                RacMcItems.BIG_AL_SPAWN_EGG.get());
    }

    @SubscribeEvent public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> BigAlResources.clear());
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Lifecycle {
        private Lifecycle() {}

        @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
            BigAlResources.get(false);
        }

        @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
            BigAlResources.clear();
        }
    }

    @Override public void render(BigAl actor, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        if (!actor.isInvisible()) {
            var prepared = BigAlResources.get(true);
            float facing = actor.visualFacing(partialTick);
            float lookYaw = actor.visualLookYaw(partialTick);
            float lookPitch = actor.visualLookPitch(partialTick);
            poses.pushPose();
            try {
                applyFacing(poses, facing, prepared != null);
                if (prepared != null) {
                    drawOriginal(actor, partialTick, poses, buffers, light, lookYaw, lookPitch, prepared);
                } else {
                    poses.scale(-1.35f, -1, 1.35f);
                    poses.translate(0, -1.501, 0);
                    fallback.setupAnim(actor, 0, 0, 0, lookYaw, lookPitch);
                    fallback.renderToBuffer(poses, buffers.getBuffer(fallback.renderType(FALLBACK)),
                            light, OverlayTexture.NO_OVERLAY);
                }
            } finally {
                poses.popPose();
            }
        }
        super.render(actor, yaw, partialTick, poses, buffers, light);
    }

    static void applyFacing(PoseStack poses, float facing, boolean original) {
        // The extracted actor's +X and the villager's -Z both map to Minecraft yaw zero (+Z).
        poses.mulPose(Axis.YP.rotationDegrees((original ? -90 : 180) - facing));
    }

    private void drawOriginal(BigAl actor, float partialTick, PoseStack poses, MultiBufferSource buffers,
                              int light, float yaw, float pitch, BigAlResources.Prepared prepared) {
        var art = prepared.art();
        var mesh = art.actor().mesh();
        if (positions.length != mesh.positions().length) {
            positions = new float[mesh.positions().length];
            normals = new float[positions.length];
        }
        var idle = art.idle();
        double duration = idle.times()[idle.keyCount() - 1];
        float time = (float) (((actor.level().getGameTime() + (double) partialTick) / 20) % duration);
        Rac1AnimationEvaluator.pose(mesh, art.skin(time, yaw, pitch), positions, normals);
        Rac1MeshRenderer.render(poses, buffers, mesh, positions, normals, prepared.textures(), light, false);
    }

    @Override public ResourceLocation getTextureLocation(BigAl actor) {
        return FALLBACK;
    }
}
