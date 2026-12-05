package com.github.giannigr.racmc.gameplay.collision.mixin;

import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Projectile.class)
public interface ProjectileRayImpactInvoker {
    @Invoker("onHit")
    void racmc$onHit(HitResult result);
}
