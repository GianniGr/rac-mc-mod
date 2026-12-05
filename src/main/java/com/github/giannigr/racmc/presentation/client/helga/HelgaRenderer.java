package com.github.giannigr.racmc.presentation.client.helga;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.content.helga.Helga;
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
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class HelgaRenderer extends EntityRenderer<Helga> {
    private static final ResourceLocation FALLBACK =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");

    private final VillagerModel<Helga> fallback;
    private float[] positions = new float[0];
    private float[] normals = new float[0];

    private HelgaRenderer(EntityRendererProvider.Context context) {
        super(context);
        fallback = new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER));
        fallback.hatVisible(false);
        shadowRadius = .6f;
    }

    @SubscribeEvent public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RacMcEntities.HELGA.get(), HelgaRenderer::new);
    }

    @SubscribeEvent public static void registerEggColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? 0xFF695E8B : 0xFFE0AD59, RacMcItems.HELGA_SPAWN_EGG.get());
    }

    @SubscribeEvent public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> HelgaResources.clear());
    }

    @Override public void render(Helga actor, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        if (!actor.isInvisible()) {
            var prepared = HelgaResources.get();
            float lookYaw = actor.visualLookYaw(partialTick);
            float lookPitch = actor.visualLookPitch(partialTick);
            poses.pushPose();
            try {
                if (prepared != null) {
                    var art = prepared.art();
                    var mesh = art.actor().mesh();
                    if (positions.length != mesh.positions().length) {
                        positions = new float[mesh.positions().length];
                        normals = new float[positions.length];
                    }
                    var idle = art.idle();
                    float time = (float) (((actor.level().getGameTime() + (double) partialTick) / 20)
                            % idle.times()[idle.keyCount() - 1]);
                    Rac1AnimationEvaluator.pose(mesh, art.skin(time, lookYaw, lookPitch), positions, normals);
                    poses.mulPose(Axis.YP.rotationDegrees(-90 - yaw));
                    Rac1MeshRenderer.render(poses, buffers, mesh, positions, normals, prepared.textures(), light, false);
                } else {
                    poses.mulPose(Axis.YP.rotationDegrees(180 - yaw));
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

    @Override public ResourceLocation getTextureLocation(Helga actor) { return FALLBACK; }
}
