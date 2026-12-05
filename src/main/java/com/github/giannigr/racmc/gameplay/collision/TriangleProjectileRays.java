package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.collision.mixin.FireworkRayImpactInvoker;
import com.github.giannigr.racmc.gameplay.collision.mixin.ProjectileRayImpactInvoker;
import com.github.giannigr.racmc.gameplay.collision.mixin.WindChargeRayImpactInvoker;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Bridges the typed terrain hit to native flight without publishing a block impact. */
public final class TriangleProjectileRays {
    private TriangleProjectileRays() {}

    public static HitResult move(Entity projectile, Predicate<Entity> filter, ClipContext.Block mode,
                                 Supplier<HitResult> vanilla) {
        var level = projectile.level();
        if (LevelTriangleMeshes.get(level).isEmpty()) return vanilla.get();

        var from = projectile.position();
        var motion = projectile.getDeltaMovement();
        var terrain = TriangleRays.clip(level, new ClipContext(from, from.add(motion), mode,
                ClipContext.Fluid.NONE, projectile));
        var entity = ProjectileUtil.getEntityHitResult(level, projectile, from, terrain.getLocation(),
                projectile.getBoundingBox().expandTowards(motion).inflate(1.0), filter);
        return entity == null ? terrain : entity;
    }

    public static void stop(Projectile projectile, TriangleRays.MeshHit hit, boolean genericImpact) {
        var point = hit.getLocation();
        projectile.setPos(point);
        projectile.setDeltaMovement(Vec3.ZERO);
        projectile.level().gameEvent(GameEvent.PROJECTILE_LAND, point, GameEvent.Context.of(projectile));
        if (projectile.level() instanceof ServerLevel server) {
            if (projectile instanceof AbstractWindCharge charge) {
                ((WindChargeRayImpactInvoker) charge).racmc$explode(point.add(hit.triangle().normal().scale(.25)));
            } else if (projectile instanceof FireworkRocketEntity firework) {
                var rocket = (FireworkRayImpactInvoker) firework;
                if (rocket.racmc$hasExplosion()) rocket.racmc$explode();
            } else if (projectile instanceof ShulkerBullet) {
                server.sendParticles(ParticleTypes.EXPLOSION, point.x, point.y, point.z, 2, .2, .2, .2, 0);
                projectile.playSound(SoundEvents.SHULKER_BULLET_HIT, 1, 1);
            }
        }
        // Built-in subclasses have effects independent of any block/entity identity. Add-on
        // projectiles using these base ticks still stop without calling an unaudited override.
        if (genericImpact && !projectile.isRemoved()
                && BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType()).getNamespace().equals("minecraft")) {
            ((ProjectileRayImpactInvoker) projectile).racmc$onHit(new SurfaceImpact(point));
        }
        projectile.discard();
    }

    /** Passed only to native onHit implementations so their base skips block/entity callbacks. */
    private static final class SurfaceImpact extends HitResult {
        private SurfaceImpact(Vec3 point) { super(point); }
        @Override public Type getType() { return Type.MISS; }
    }
}
