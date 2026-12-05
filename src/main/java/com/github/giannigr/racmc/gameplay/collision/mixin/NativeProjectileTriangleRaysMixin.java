package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.TriangleProjectileRays;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ThrowableProjectile.class, LlamaSpit.class, ShulkerBullet.class, FireworkRocketEntity.class, FishingHook.class})
abstract class NativeProjectileTriangleRaysMixin {
    @Unique private static final String RACMC_MOVE_RAY =
            "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;";

    @WrapOperation(method = {"tick", "checkCollision"}, at = @At(value = "INVOKE", target = RACMC_MOVE_RAY))
    private HitResult racmc$terrainRay(Entity projectile, Predicate<Entity> filter, Operation<HitResult> vanilla) {
        return TriangleProjectileRays.move(projectile, filter, ClipContext.Block.COLLIDER,
                () -> vanilla.call(projectile, filter));
    }

    @Inject(method = {"tick", "checkCollision"}, at = @At(value = "INVOKE_ASSIGN", target = RACMC_MOVE_RAY), cancellable = true)
    private void racmc$stopAtTerrain(CallbackInfo callback, @Local HitResult hit) {
        if (hit instanceof TriangleRays.MeshHit mesh) {
            Projectile projectile = (Projectile) (Object) this;
            if (projectile instanceof FireworkRocketEntity && projectile.noPhysics) return;
            boolean genericImpact = projectile instanceof ThrowableProjectile || projectile instanceof ShulkerBullet;
            TriangleProjectileRays.stop(projectile, mesh, genericImpact);
            callback.cancel();
        }
    }
}
