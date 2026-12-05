package com.github.giannigr.racmc.gameplay.collision.mixin;

import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractWindCharge.class)
public interface WindChargeRayImpactInvoker {
    @Invoker("explode")
    void racmc$explode(Vec3 point);
}
