package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.TriangleProjectileRays;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractHurtingProjectile.class)
abstract class HurtingProjectileTriangleRaysMixin {
    @Unique private static final String RACMC_MOVE_RAY =
            "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;Lnet/minecraft/world/level/ClipContext$Block;)Lnet/minecraft/world/phys/HitResult;";

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = RACMC_MOVE_RAY))
    private HitResult racmc$terrainRay(Entity projectile, Predicate<Entity> filter, ClipContext.Block mode,
                                       Operation<HitResult> vanilla) {
        return TriangleProjectileRays.move(projectile, filter, mode, () -> vanilla.call(projectile, filter, mode));
    }

    @Inject(method = "tick", at = @At(value = "INVOKE_ASSIGN", target = RACMC_MOVE_RAY), cancellable = true)
    private void racmc$stopAtTerrain(CallbackInfo callback, @Local HitResult hit) {
        if (hit instanceof TriangleRays.MeshHit mesh) {
            TriangleProjectileRays.stop((AbstractHurtingProjectile) (Object) this, mesh, true);
            callback.cancel();
        }
    }
}
