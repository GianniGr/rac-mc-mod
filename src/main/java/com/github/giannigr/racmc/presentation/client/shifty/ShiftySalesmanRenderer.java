package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.shifty.ShiftyWorldPose;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Class 925 is drawn at the entity's normal world position with no presentation authority. */
public final class ShiftySalesmanRenderer<T extends Entity> extends EntityRenderer<T> {
    private static final ResourceLocation FALLBACK_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");

    /** Positive yaw is clockwise from the entity's facing; positive pitch aims down. */
    public record Look(boolean conversing, float relativeYaw, float pitch) {}

    @FunctionalInterface
    public interface LookSource<T> {
        Look get(T actor, float partialTick);
    }

    private final LookSource<T> lookSource;
    private final VillagerModel<T> fallback;
    private float[] positions = new float[0];
    private float[] normals = new float[0];

    private ShiftySalesmanRenderer(EntityRendererProvider.Context context, LookSource<T> lookSource) {
        super(context);
        this.lookSource = lookSource;
        fallback = new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER));
        shadowRadius = .35f;
    }

    public static <T extends Entity> void register(EntityRenderersEvent.RegisterRenderers event,
                                                   EntityType<T> type, LookSource<T> lookSource) {
        event.registerEntityRenderer(type, context -> new ShiftySalesmanRenderer<>(context, lookSource));
    }

    @Override public ResourceLocation getTextureLocation(T actor) {
        // The original mesh submits each material separately.
        return FALLBACK_TEXTURE;
    }

    @Override
    public void render(T actor, float yaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        if (!actor.isInvisible()) {
            var look = lookSource.get(actor, partialTick);
            var ready = ShiftyResources.get();
            if (ready == null) drawFallback(actor, yaw, look, poses, buffers, light);
            else drawOriginal(actor, yaw, partialTick, look, ready, poses, buffers, light);
        }
        super.render(actor, yaw, partialTick, poses, buffers, light);
    }

    private void drawOriginal(T actor, float yaw, float partialTick, Look look, ShiftyResources.Ready ready,
                              PoseStack poses, MultiBufferSource buffers, int light) {
        var mesh = ready.art().model().mesh();
        if (positions.length != mesh.positions().length) {
            positions = new float[mesh.positions().length];
            normals = new float[positions.length];
        }
        double seconds = look.conversing() ? 0 : (actor.level().getGameTime() + (double) partialTick) / 20;
        float[] skin = ShiftyWorldPose.skin(ready.art(), actor.getUUID().getLeastSignificantBits(),
                seconds, !look.conversing(), look.relativeYaw(), look.pitch());
        Rac1AnimationEvaluator.pose(mesh, skin, positions, normals);

        poses.pushPose();
        try {
            // Retail local +X faces forward; Minecraft yaw 0 faces +Z.
            poses.mulPose(Axis.YP.rotationDegrees(-90 - yaw));
            Rac1MeshRenderer.render(poses, buffers, mesh, positions, normals, ready.textures(), light, false);
        } finally {
            poses.popPose();
        }
    }

    private void drawFallback(T actor, float yaw, Look look, PoseStack poses, MultiBufferSource buffers, int light) {
        fallback.setupAnim(actor, 0, 0, 0, look.relativeYaw(), look.pitch());
        poses.pushPose();
        try {
            poses.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            poses.scale(-1, -1, 1);
            poses.translate(0, -1.501, 0);
            fallback.renderToBuffer(poses, buffers.getBuffer(fallback.renderType(FALLBACK_TEXTURE)),
                    light, OverlayTexture.NO_OVERLAY);
        } finally {
            poses.popPose();
        }
    }
}
