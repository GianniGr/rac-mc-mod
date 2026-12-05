package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonShot;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;

/** Renders a small creature-shaped round with an unspawned, client-only render object. */
final class SuckCannonShotRenderer extends EntityRenderer<SuckCannonShot> {
    private static final ResourceLocation EMPTY = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private final WeakHashMap<SuckCannonShot, Mob> models = new WeakHashMap<>();

    SuckCannonShotRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override public void render(SuckCannonShot shot, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        var creature = shot.creature();
        if (creature == null) return;
        var model = models.computeIfAbsent(shot, key -> creature.type().create(shot.level()));
        if (model == null) return;
        model.setPos(shot.position());
        model.tickCount = shot.tickCount;
        SuckCannonClient.trail(shot, partial);
        poses.pushPose();
        try {
            var velocity = shot.getDeltaMovement();
            poses.mulPose(Axis.YP.rotation((float) Math.atan2(velocity.x, velocity.z)));
            poses.mulPose(Axis.XP.rotationDegrees((shot.tickCount + partial) * 27));
            poses.scale(.38f, .38f, .38f);
            Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(model)
                    .render(model, yaw, partial, poses, buffers, light);
        } finally {
            poses.popPose();
        }
    }

    @Override public ResourceLocation getTextureLocation(SuckCannonShot entity) { return EMPTY; }
}
