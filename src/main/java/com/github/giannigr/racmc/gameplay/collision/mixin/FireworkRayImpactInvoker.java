package com.github.giannigr.racmc.gameplay.collision.mixin;

import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(FireworkRocketEntity.class)
public interface FireworkRayImpactInvoker {
    @Invoker("hasExplosion")
    boolean racmc$hasExplosion();

    @Invoker("explode")
    void racmc$explode();
}
