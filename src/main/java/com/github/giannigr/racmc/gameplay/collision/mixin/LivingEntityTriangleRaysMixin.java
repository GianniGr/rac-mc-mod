package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class LivingEntityTriangleRaysMixin {
    @Inject(method = "hasLineOfSight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"),
            cancellable = true)
    private void racmc$checkTerrainSight(Entity target, CallbackInfoReturnable<Boolean> callback,
                                        @Local(ordinal = 0) Vec3 from, @Local(ordinal = 1) Vec3 to) {
        LivingEntity viewer = (LivingEntity) (Object) this;
        if (NovalisMechanismCollision.blocksRay(viewer.level(), from, to)) {
            callback.setReturnValue(false);
        } else if (LevelTriangleMeshes.get(viewer.level()).isPresent()) {
            callback.setReturnValue(TriangleRays.misses(TriangleRays.clip(viewer.level(),
                    new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer))));
        }
    }
}
