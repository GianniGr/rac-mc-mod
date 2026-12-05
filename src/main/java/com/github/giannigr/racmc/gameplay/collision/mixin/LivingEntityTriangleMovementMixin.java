package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class LivingEntityTriangleMovementMixin {
    @ModifyExpressionValue(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getFriction(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F"))
    private float racmc$meshFloorFriction(float vanilla) {
        return TriangleMovement.usesMeshGround((LivingEntity) (Object) this) ? Blocks.AIR.getFriction() : vanilla;
    }
}
