package com.github.giannigr.racmc.levels.rac1.rilgar.client.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.host.RilgarRaceHost;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class RilgarHostRenderer extends EntityRenderer<RilgarRaceHost> {
    private static final ResourceLocation FALLBACK =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");
    private static final float SCALE = (float) RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;

    private final VillagerModel<RilgarRaceHost> fallback;
    private float[] positions = new float[0];
    private float[] normals = new float[0];

    private RilgarHostRenderer(EntityRendererProvider.Context context) {
        super(context);
        fallback = new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER));
        fallback.hatVisible(false);
        fallback.getHead().visible = true;
        shadowRadius = .32f;
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RilgarRaceHost.TYPE.get(), RilgarHostRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(RilgarRaceHost actor) { return FALLBACK; }

    @Override protected boolean shouldShowName(RilgarRaceHost actor) {
        return !actor.isInvisible() && actor.hasCustomName() && super.shouldShowName(actor);
    }

    @Override public void render(RilgarRaceHost actor, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        if (!actor.isInvisible()) {
            var ready = RilgarHostResources.get();
            poses.pushPose();
            try {
                if (ready != null) {
                    renderOriginal(actor, yaw, partialTick, poses, buffers, light, ready);
                } else {
                    poses.mulPose(Axis.YP.rotationDegrees(180 - yaw));
                    poses.scale(-SCALE, -SCALE, SCALE);
                    poses.translate(0, -1.501, 0);
                    fallback.setupAnim(actor, 0, 0, 0, 0, 0);
                    fallback.renderToBuffer(poses, buffers.getBuffer(fallback.renderType(FALLBACK)),
                            light, OverlayTexture.NO_OVERLAY);
                }
            } finally {
                poses.popPose();
            }
        }
        super.render(actor, yaw, partialTick, poses, buffers, light);
    }

    private void renderOriginal(RilgarRaceHost actor, float yaw, float partialTick, PoseStack poses,
                                MultiBufferSource buffers, int light, RilgarHostResources.Ready ready) {
        var model = ready.art().actor();
        var mesh = model.mesh();
        if (positions.length != mesh.positions().length) {
            positions = new float[mesh.positions().length];
            normals = new float[positions.length];
        }
        var idle = ready.art().idle();
        double duration = idle.times()[idle.keyCount() - 1];
        float time = (float) (((actor.level().getGameTime() + (double) partialTick) / 20) % duration);
        var skin = Rac1AnimationEvaluator.evaluate(model.skeleton(), idle, time, 1);
        Rac1AnimationEvaluator.pose(mesh, skin, positions, normals);
        // The source model faces +X; a Minecraft actor with yaw 0 faces +Z.
        poses.mulPose(Axis.YP.rotationDegrees(-90 - yaw));
        poses.scale(SCALE, SCALE, SCALE);
        Rac1MeshRenderer.render(poses, buffers, mesh, positions, normals, ready.textures(), light, false);
    }
}
