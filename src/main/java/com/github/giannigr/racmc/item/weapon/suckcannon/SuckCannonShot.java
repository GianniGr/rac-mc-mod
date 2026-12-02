package com.github.giannigr.racmc.item.weapon.suckcannon;

import com.github.giannigr.racmc.collision.TriangleRays;
import com.github.giannigr.racmc.item.weapon.Rac1ActorBurst;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import com.github.giannigr.racmc.item.weapon.suckcannon.SuckCannonNetwork.Kind;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** A spent creature never becomes a living entity, drop, or retrievable projectile. */
public final class SuckCannonShot extends Projectile {
    static final double SPEED = .4462 * 3;
    static final int MAX_TICKS = 100;
    static final float DAMAGE = 2 * 5 * 1.5f;
    private static final double MAX_TURN = Math.toRadians(10);
    private static final EntityDataAccessor<Byte> CREATURE = SynchedEntityData.defineId(
            SuckCannonShot.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> GOLD = SynchedEntityData.defineId(
            SuckCannonShot.class, EntityDataSerializers.BOOLEAN);

    private boolean prepared;
    private boolean armed;
    private boolean terminal;
    private boolean rolling;
    private LivingEntity target;
    private Vec3 remotePosition;
    private int remoteSteps;

    public SuckCannonShot(EntityType<? extends SuckCannonShot> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CREATURE, (byte) -1);
        builder.define(GOLD, false);
    }

    public SuckCannonMagazine.Creature creature() {
        return SuckCannonMagazine.Creature.byIndex(entityData.get(CREATURE));
    }

    public boolean isGold() { return entityData.get(GOLD); }

    void prepare(ServerPlayer owner, SuckCannonAim.Mouth mouth, LivingEntity target, boolean gold) {
        if (prepared) throw new IllegalStateException("Creature shot was already prepared");
        prepared = true;
        entityData.set(GOLD, gold);
        setOwner(owner);
        setPos(mouth.point());
        var aim = mouth.forward();
        shoot(aim.x, aim.y, aim.z, (float) SPEED, 0);
        setDeltaMovement(getDeltaMovement().add(owner.getKnownMovement()));
        this.target = target;
    }

    void arm(SuckCannonMagazine.Creature creature) {
        entityData.set(CREATURE, (byte) creature.ordinal());
        armed = true;
    }

    @Override public boolean shouldBeSaved() { return false; }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (!level().isClientSide) {
            super.lerpTo(x, y, z, yaw, pitch, steps);
            return;
        }
        remotePosition = new Vec3(x, y, z);
        remoteSteps = Math.clamp(steps, 1, 2);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide && remoteSteps > 0) {
            setPos(position().lerp(remotePosition, 1.0 / remoteSteps--));
            return;
        }
        if (!(level() instanceof ServerLevel level) || isRemoved() || terminal) return;
        ServerPlayer owner = activeOwner();
        if (!armed || owner == null) {
            discard();
            return;
        }
        Vec3 from = position(), velocity = getDeltaMovement();
        if (tickCount >= MAX_TICKS || from.distanceToSqr(owner.position()) > 60 * 60 || velocity.lengthSqr() < .0009) {
            finish(owner, from, null, from);
            return;
        }
        velocity = home(level, owner, from, velocity);
        Vec3 to = from.add(velocity);
        HitResult wall = SuckCannonAim.clip(level, this, from, to);
        if (wall == null) {
            discard();
            return;
        }
        boolean solid = wall.getType() == HitResult.Type.BLOCK;
        Vec3 end = solid ? wall.getLocation() : to;
        var hit = firstContact(level, owner, from, end);
        if (hit != null && (!solid || hit.getLocation().distanceToSqr(from) < end.distanceToSqr(from))) {
            finish(owner, hit.getLocation(), hit, to);
            return;
        }
        if (solid) {
            if (wall instanceof BlockHitResult block && block.getDirection().getAxis().isVertical()
                    && block.getDirection().getStepY() > 0
                    && !RangedCrateHits.eligible(level.getBlockState(block.getBlockPos()))) {
                if (EventHooks.onProjectileImpact(this, block) || activeOwner() != owner || isRemoved()) {
                    discard();
                    return;
                }
                rolling = true;
                target = null;
                setPos(end.add(0, .01, 0));
                setDeltaMovement(velocity.multiply(.82, -.42, .82));
            } else {
                finish(owner, end, wall, to);
            }
            return;
        }
        setPos(to);
        setDeltaMovement(rolling ? velocity.multiply(.92, 1, .92).add(0, -.10, 0)
                : velocity.add(0, -.08325, 0));
    }

    private Vec3 home(ServerLevel level, ServerPlayer owner, Vec3 from, Vec3 velocity) {
        if (target == null) return velocity;
        Vec3 point = SuckCannonAim.center(target);
        if (!SuckCannonAim.canDamage(owner, target) || !SuckCannonAim.clear(level, this, from, point)) {
            target = null;
            return velocity;
        }
        return turn(velocity, point.subtract(from));
    }

    static Vec3 turn(Vec3 velocity, Vec3 destination) {
        if (destination.lengthSqr() < 1e-8) return velocity;
        Vec3 unit = velocity.normalize(), desired = destination.normalize();
        double alignment = Math.clamp(unit.dot(desired), -1, 1);
        double angle = Math.acos(alignment);
        if (angle <= MAX_TURN) return desired.scale(velocity.length());
        Vec3 tangent = desired.subtract(unit.scale(alignment)).normalize();
        if (tangent.lengthSqr() < 1e-8) return velocity;
        return unit.scale(Math.cos(MAX_TURN)).add(tangent.scale(Math.sin(MAX_TURN))).scale(velocity.length());
    }

    private EntityHitResult firstContact(ServerLevel level, ServerPlayer owner, Vec3 from, Vec3 to) {
        EntityHitResult nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (var candidate : level.getEntities(this, new AABB(from, to).inflate(.45),
                entity -> isContact(owner, entity))) {
            var box = candidate.getBoundingBox().inflate(.08);
            Vec3 entry = box.contains(from) ? from : box.clip(from, to).orElse(null);
            if (entry == null) continue;
            double squared = entry.distanceToSqr(from);
            if (squared < distance || squared == distance && candidate.getId() < nearest.getEntity().getId()) {
                nearest = new EntityHitResult(candidate, entry);
                distance = squared;
            }
        }
        return nearest;
    }

    private boolean isContact(ServerPlayer owner, Entity entity) {
        if (entity instanceof FallingBlockEntity crate) return SuckCannonAim.crate(crate);
        return entity instanceof LivingEntity living && super.canHitEntity(entity)
                && SuckCannonAim.canDamage(owner, living);
    }

    private void finish(ServerPlayer owner, Vec3 at, HitResult hit, Vec3 end) {
        terminal = true;
        var level = owner.serverLevel();
        var crate = RangedCrateHits.capture(level, hit);
        var from = position();
        var motion = getDeltaMovement();
        try {
            if (hit != null && !(hit instanceof TriangleRays.MeshHit)
                    && (EventHooks.onProjectileImpact(this, hit) || activeOwner() != owner)) return;
            java.util.function.BooleanSupplier current = () -> activeOwner() == owner
                    && from.equals(position()) && motion.equals(getDeltaMovement());
            if (isGold() && (!current.getAsBoolean() || hit != null && !sameContact(level, owner, hit, from, end))) {
                return;
            }
            LivingEntity primary = null;
            if (crate != null) {
                crate.commit(owner, RangedCrateHits.Fuse.IMPACT,
                        () -> current.getAsBoolean() && sameContact(level, owner, hit, from, end));
            } else if (hit instanceof EntityHitResult direct && direct.getEntity() instanceof LivingEntity target
                    && target.level() == level && target.getBoundingBox().inflate(.081).contains(at)
                    && SuckCannonAim.canDamage(owner, target)) {
                primary = target;
                target.hurt(damageSources().thrown(this, owner), DAMAGE);
            }
            if (isGold() && current.getAsBoolean()) {
                var origin = hit instanceof BlockHitResult || hit instanceof TriangleRays.MeshHit
                        ? at.add(TriangleRays.normal(hit).scale(.01)) : at;
                Rac1ActorBurst.hurt(level, this, owner, origin, 3, DAMAGE, primary, current);
            }
            if (activeOwner() == owner) SuckCannonNetwork.send(owner, Kind.IMPACT, at, at, isGold());
        } finally {
            discard();
        }
    }

    private boolean sameContact(ServerLevel level, ServerPlayer owner, HitResult original, Vec3 from, Vec3 end) {
        var wall = SuckCannonAim.clip(level, this, from, end);
        if (wall == null) return false;
        boolean solid = wall.getType() == HitResult.Type.BLOCK;
        var stop = solid ? wall.getLocation() : end;
        var first = firstContact(level, owner, from, stop);
        var current = first != null && (!solid || first.getLocation().distanceToSqr(from) < stop.distanceToSqr(from))
                ? first : wall;
        if (original instanceof TriangleRays.MeshHit mesh)
            return current instanceof TriangleRays.MeshHit other && mesh.triangle().equals(other.triangle());
        return RangedCrateHits.sameHit(original, current);
    }

    private ServerPlayer activeOwner() {
        if (getOwner() instanceof ServerPlayer owner && owner.level() == level() && !isRemoved()
                && SuckCannonUse.eligible(owner)
                && owner.serverLevel().getServer().getPlayerList().getPlayer(owner.getUUID()) == owner) return owner;
        return null;
    }
}
