package com.github.giannigr.racmc.presentation.client.glove.mixin;

import com.github.giannigr.racmc.presentation.client.bomb.GloveSkinCuff;
import com.github.giannigr.racmc.presentation.client.decoy.DecoyGloveRendering;
import com.github.giannigr.racmc.presentation.client.doom.DoomItemDrawing;
import com.github.giannigr.racmc.presentation.client.mine.MineGloveItemDrawing;
import com.github.giannigr.racmc.presentation.client.walloper.WalloperForearm;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoyGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.doom.GloveOfDoomItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.walloper.WalloperItem;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
abstract class WornGloveSkinMixin {
    @Unique private AbstractClientPlayer racmc$gloveWearer;
    @Unique private float racmc$glovePartial;

    @WrapMethod(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void racmc$withGloveWearer(LivingEntity entity, float yaw, float partial, PoseStack poses,
                                      MultiBufferSource buffers, int light, Operation<Void> original) {
        var previous = racmc$gloveWearer;
        float previousPartial = racmc$glovePartial;
        racmc$gloveWearer = entity instanceof AbstractClientPlayer player && !player.isSpectator() ? player : null;
        racmc$glovePartial = partial;
        try {
            original.call(entity, yaw, partial, poses, buffers, light);
        } finally {
            racmc$gloveWearer = previous;
            racmc$glovePartial = previousPartial;
        }
    }

    @WrapOperation(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void racmc$drawCuffedSkin(EntityModel<?> model, PoseStack poses, VertexConsumer skin,
                                     int light, int overlay, int color, Operation<Void> original) {
        if (racmc$gloveWearer == null || !(model instanceof PlayerModel<?> playerModel)) {
            original.call(model, poses, skin, light, overlay, color);
            return;
        }
        var left = racmc$prepareArm(playerModel, HumanoidArm.LEFT);
        var right = racmc$prepareArm(playerModel, HumanoidArm.RIGHT);
        try (var leftMask = left == null ? null : left.mask(); var rightMask = right == null ? null : right.mask()) {
            original.call(model, poses, skin, light, overlay, color);
        }
        if (left != null) left.draw(poses, skin, light, overlay, color);
        if (right != null) right.draw(poses, skin, light, overlay, color);
    }

    @Unique private GloveSkinCuff.Prepared racmc$prepareArm(PlayerModel<?> model, HumanoidArm arm) {
        var wearer = racmc$gloveWearer;
        var stack = arm == wearer.getMainArm() ? wearer.getMainHandItem() : wearer.getOffhandItem();
        boolean left = arm == HumanoidArm.LEFT;
        boolean slim = wearer.getSkin().model() == PlayerSkin.Model.SLIM;
        GloveSkinCuff.Profile profile = switch (stack.getItem()) {
            case MineGloveItem ignored -> MineGloveItemDrawing.skinCuff(slim);
            case GloveOfDoomItem ignored -> DoomItemDrawing.skinCuff(slim);
            case DecoyGloveItem ignored -> DecoyGloveRendering.skinCuff(wearer, left, slim, racmc$glovePartial);
            case WalloperItem ignored -> WalloperForearm.skinCuff(slim);
            default -> null;
        };
        if (left && profile != null) profile = new GloveSkinCuff.Profile(profile.cutY(),
                -profile.offsetX(), profile.offsetZ(), profile.width(), profile.depth());
        return GloveSkinCuff.prepare(model, arm, slim, profile);
    }
}
