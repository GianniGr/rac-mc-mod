package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleProjectileRays;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.content.item.Rac1BlasterArrow;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
abstract class ArrowTriangleRaysMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult racmc$terrainRay(Level level, ClipContext context, Operation<BlockHitResult> vanilla,
                                           @Share("terrain") LocalRef<TriangleRays.MeshHit> terrain) {
        var arrow = (AbstractArrow) (Object) this;
        if (LevelTriangleMeshes.get(level).isEmpty()) return vanilla.call(level, context);
        if (arrow.isNoPhysics()) return TriangleRays.clipLoadedBlocks(level, context);
        var hit = TriangleRays.clip(level, context);
        if (hit instanceof TriangleRays.MeshHit mesh) {
            terrain.set(mesh);
            return TriangleRays.vanillaMiss(context);
        }
        return (BlockHitResult) hit;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;findHitEntity(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/EntityHitResult;"))
    private EntityHitResult racmc$beforeTerrain(AbstractArrow arrow, Vec3 from, Vec3 to,
                                                Operation<EntityHitResult> original,
                                                @Share("terrain") LocalRef<TriangleRays.MeshHit> terrain,
                                                @Share("handledEntity") LocalBooleanRef handledEntity) {
        if (terrain.get() == null) return original.call(arrow, from, to);
        // A piercing arrow can hit another entity, then still hit the mesh in this same tick.
        handledEntity.set(false);
        return original.call(arrow, from, terrain.get().getLocation());
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;hitTargetOrDeflectSelf(Lnet/minecraft/world/phys/HitResult;)Lnet/minecraft/world/entity/projectile/ProjectileDeflection;"))
    private ProjectileDeflection racmc$rememberEntityImpact(AbstractArrow arrow, HitResult hit,
                                                           Operation<ProjectileDeflection> original,
                                                           @Share("handledEntity") LocalBooleanRef handledEntity) {
        handledEntity.set(true);
        return original.call(arrow, hit);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"),
            cancellable = true)
    private void racmc$stopAtTerrain(CallbackInfo callback,
                                    @Share("terrain") LocalRef<TriangleRays.MeshHit> terrain,
                                    @Share("handledEntity") LocalBooleanRef handledEntity) {
        var arrow = (AbstractArrow) (Object) this;
        if (terrain.get() != null && !handledEntity.get() && !arrow.isRemoved()) {
            if (arrow instanceof Rac1BlasterArrow blaster) blaster.meshImpact(terrain.get());
            TriangleProjectileRays.stop(arrow, terrain.get(), false);
            callback.cancel();
        }
    }
}
