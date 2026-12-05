package com.github.giannigr.racmc.gameplay.weapons.drone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class DroneTargets {
    private static final int QUERY_CAP = 48;
    private static final int RECENT_ATTACK_TICKS = 100;

    private DroneTargets() {}

    static boolean live(Entity entity) {
        return entity.isAlive() && !entity.isRemoved() && !entity.isSpectator();
    }

    static boolean hostile(ServerPlayer owner, Entity other) {
        if (!live(owner) || !live(other) || other == owner || other.level() != owner.level()
                || owner.isAlliedTo(other) || other.isAlliedTo(owner)
                || other instanceof OwnableEntity pet && owner.getUUID().equals(pet.getOwnerUUID())) return false;
        boolean attackedOwner = owner.getLastHurtByMob() == other
                && owner.tickCount - owner.getLastHurtByMobTimestamp() <= RECENT_ATTACK_TICKS;
        if (other instanceof Player player) {
            return attackedOwner && !player.getAbilities().invulnerable
                    && owner.serverLevel().getServer().isPvpAllowed()
                    && owner.canHarmPlayer(player) && player.canHarmPlayer(owner);
        }
        return other instanceof Mob mob && (attackedOwner || mob.getTarget() == owner
                || mob instanceof Enemy && !(mob instanceof NeutralMob));
    }

    private static boolean allowedProjectile(Projectile projectile) {
        var type = projectile.getType();
        return type == EntityType.ARROW || type == EntityType.SPECTRAL_ARROW || type == EntityType.FIREBALL
                || type == EntityType.SMALL_FIREBALL || type == EntityType.SHULKER_BULLET
                || type == EntityType.WITHER_SKULL;
    }

    static boolean candidate(ServerPlayer owner, Entity target) {
        if (!live(target) || target.level() != owner.level()) return false;
        if (target instanceof LivingEntity) {
            return DroneGeometry.within(owner.position(), target.position(), DroneGeometry.GUARD_RADIUS)
                    && hostile(owner, target);
        }
        if (!(target instanceof Projectile projectile) || !allowedProjectile(projectile)
                || !(projectile.getOwner() instanceof LivingEntity attacker) || !hostile(owner, attacker)
                || !DroneGeometry.within(owner.position(), projectile.position(), DroneGeometry.INTERCEPT_RADIUS)) {
            return false;
        }
        // Only a supported hostile projectile currently moving into the owner's guard volume.
        Vec3 movement = projectile.getDeltaMovement();
        return movement.lengthSqr() > .001 && DroneGeometry.contact(projectile.position(),
                projectile.position().add(DroneGeometry.limited(movement.scale(8), 8)),
                owner.getBoundingBox(), .45) != null;
    }

    static Vec3 aim(Entity entity) {
        return entity instanceof LivingEntity living ? living.getBoundingBox().getCenter() : entity.position();
    }

    static List<Entity> scan(ServerPlayer owner, ServerLevel level) {
        var center = owner.position();
        var area = new AABB(center, center).inflate(DroneGeometry.INTERCEPT_RADIUS);
        var candidates = new ArrayList<Entity>();
        // Entity sections are already loaded by vanilla. Only the actual sight lines need
        // loaded terrain, so an unrelated boundary above or beside the owner cannot mute the guard.
        level.getEntities(EntityTypeTest.forClass(Entity.class), area, entity -> candidate(owner, entity),
                candidates, QUERY_CAP);
        candidates.sort(Comparator.comparingDouble((Entity entity) -> entity.position().distanceToSqr(center))
                .thenComparingInt(Entity::getId));
        candidates.removeIf(entity -> !DroneGeometry.clear(level, owner, owner.getEyePosition(), aim(entity)));
        return candidates;
    }
}
