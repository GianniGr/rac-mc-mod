package com.github.giannigr.racmc.gameplay.weapons.drone;

import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** Transient class-479 actor. Spawning or loading an entity alone never grants combat authority. */
public final class DroneEntity extends Projectile {
    public enum Phase { DEPLOY, ORBIT, INTERCEPT, FADING }

    private static final EntityDataAccessor<Byte> PHASE = SynchedEntityData.defineId(
            DroneEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> OWNER = SynchedEntityData.defineId(
            DroneEntity.class, EntityDataSerializers.INT);
    private static final double FADE_DISTANCE = .12;
    static final float CONTACT_HP = 1 * 5 * 1.5f;

    private int slot;
    private long deployed;
    private long fadeEnds;
    private boolean paid;
    private Entity target;
    private DroneCrateContact crateTarget;
    private ServerPlayer receiver;
    private Vec3 lastOwnerPosition;
    private int fadeVisualAge;
    private Vec3 clientGoal;
    private float clientYaw;
    private float clientPitch;
    private int clientSteps;

    public DroneEntity(EntityType<? extends DroneEntity> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PHASE, (byte) Phase.DEPLOY.ordinal());
        builder.define(OWNER, 0);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        paid = false;
        receiver = null;
    }

    public Phase phase() { return Phase.values()[entityData.get(PHASE)]; }
    public int ownerId() { return entityData.get(OWNER); }
    public int fadeVisualAge() { return fadeVisualAge; }
    int slot() { return slot; }
    Entity target() { return target; }

    void prepare(ServerPlayer owner, int index, Vec3 point) {
        receiver = owner;
        setOwner(owner);
        entityData.set(OWNER, owner.getId());
        slot = index;
        lastOwnerPosition = owner.position();
        setPos(point);
        double spread = index * Math.PI / 3;
        setDeltaMovement(new Vec3(Math.cos(spread) * .22, .21, Math.sin(spread) * .22));
        face(owner.getLookAngle());
    }

    void commit() {
        deployed = level().getGameTime();
        paid = true;
    }

    boolean canAcquire(Entity candidate) {
        return paid && phase() == Phase.ORBIT && target == null
                && DroneGeometry.clear(receiver.serverLevel(), this, position(), DroneTargets.aim(candidate));
    }

    void acquire(Entity candidate) {
        crateTarget = null;
        target = candidate;
        phase(Phase.INTERCEPT);
        var voice = switch (random.nextInt(3)) {
            case 0 -> DroneCue.Kind.ACQUIRE_FIRST;
            case 1 -> DroneCue.Kind.ACQUIRE_SECOND;
            default -> DroneCue.Kind.ACQUIRE_THIRD;
        };
        DroneCue.send(receiver, voice, position());
    }

    void aimCrate(DroneCrateContact contact) {
        crateTarget = contact;
    }

    @Override public boolean isPushedByFluid() { return false; }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        clientGoal = new Vec3(x, y, z);
        clientYaw = yaw;
        clientPitch = pitch;
        clientSteps = Math.clamp(steps, 1, 2);
    }

    @Override public boolean isPickable() { return paid && phase() == Phase.INTERCEPT && !isRemoved(); }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel level) || !activeOwner(level) || !isPickable()
                || !(amount > 0) || isInvulnerableTo(source) || source.getEntity() == null
                || !DroneTargets.hostile(receiver, source.getEntity())) return false;
        fade(level);
        DroneCue.send(receiver, DroneCue.Kind.STRIKE, position());
        return true;
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            if (clientSteps > 0) {
                float fraction = 1f / clientSteps--;
                setPos(position().lerp(clientGoal, fraction));
                setYRot(Mth.rotLerp(fraction, getYRot(), clientYaw));
                setXRot(Mth.lerp(fraction, getXRot(), clientPitch));
            }
            if (phase() == Phase.FADING) fadeVisualAge++;
            return;
        }
        if (!activeOwner(level) || !DroneGeometry.loaded(level, getBoundingBox())
                || !DroneGeometry.within(receiver.position(), position(), DroneGeometry.OWNER_TETHER)
                || !DroneGeometry.within(receiver.position(), lastOwnerPosition, DroneGeometry.OWNER_TETHER)) {
            discard();
            return;
        }
        lastOwnerPosition = receiver.position();
        long now = level.getGameTime();
        if (phase() == Phase.FADING) {
            if (now >= fadeEnds) discard();
            else moveSafely(level, getDeltaMovement().scale(.7));
            return;
        }
        long age = now - deployed;
        if (age >= DroneGeometry.LIFETIME) {
            fade(level);
            return;
        }
        if (phase() == Phase.DEPLOY) {
            if (age < 4) {
                moveSafely(level, getDeltaMovement().scale(.82));
                return;
            }
            phase(Phase.ORBIT);
        }
        if (target != null && !eligibleTarget(level, target)) {
            target = null;
            phase(Phase.ORBIT);
        }
        if (crateTarget != null && interceptCrate(level)) return;

        Vec3 from = position();
        Vec3 movement = target == null
                ? DroneGeometry.limited(DroneGeometry.orbit(receiver.position(), now, slot)
                        .subtract(from).scale(.65), DroneGeometry.ORBIT_SPEED)
                : DroneGeometry.chase(from, DroneTargets.aim(target), target.getDeltaMovement(),
                        target instanceof Projectile ? 1 : 3.1);
        moveSafely(level, movement);
        tryContact(level, from, position());
    }

    private boolean interceptCrate(ServerLevel level) {
        var target = crateTarget;
        var aim = target.aim(level);
        var from = position();
        if (aim == null || !crateInSight(level, target, aim)
                || !target.matches(DroneCrateContact.trace(level, this, from, aim))) {
            crateTarget = null;
            phase(Phase.ORBIT);
            return false;
        }
        phase(Phase.INTERCEPT);
        var movement = DroneGeometry.chase(from, aim, Vec3.ZERO, 0);
        var end = from.add(movement);
        var hit = DroneCrateContact.trace(level, this, from, end);
        if (!target.matches(hit)) {
            if (hit != null && hit.getType() == HitResult.Type.MISS) moveSafely(level, movement);
            return true;
        }
        var crate = RangedCrateHits.capture(level, hit);
        crateTarget = null;
        fade(level);
        var motion = getDeltaMovement();
        if (crate != null && !EventHooks.onProjectileImpact(this, hit)) {
            crate.commit(receiver, RangedCrateHits.Fuse.SHORT, () -> activeOwner(level)
                    && phase() == Phase.FADING && from.equals(position()) && motion.equals(getDeltaMovement())
                    && crateInSight(level, target, aim)
                    && RangedCrateHits.sameHit(hit, DroneCrateContact.trace(level, this, from, end)));
        }
        if (activeOwner(level)) DroneCue.send(receiver, DroneCue.Kind.STRIKE, hit.getLocation());
        return true;
    }

    private boolean crateInSight(ServerLevel level, DroneCrateContact target, Vec3 point) {
        return DroneGeometry.within(receiver.position(), point, DroneGeometry.INTERCEPT_RADIUS)
                && target.matches(DroneCrateContact.trace(level, receiver, receiver.getEyePosition(), point));
    }

    private boolean activeOwner(ServerLevel level) {
        return paid && !isRemoved() && receiver != null && receiver.level() == level
                && getOwner() == receiver && DroneSwarm.eligible(receiver);
    }

    private boolean eligibleTarget(ServerLevel level, Entity candidate) {
        Vec3 aim = DroneTargets.aim(candidate);
        return DroneTargets.candidate(receiver, candidate)
                && DroneGeometry.clear(level, receiver, receiver.getEyePosition(), aim)
                && DroneGeometry.clear(level, this, position(), aim);
    }

    private void moveSafely(ServerLevel level, Vec3 movement) {
        Vec3 start = position();
        Vec3 end = start.add(movement);
        AABB volume = getBoundingBox().expandTowards(movement);
        if (!DroneGeometry.loaded(level, volume) || !DroneGeometry.clear(level, this, start, end)) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        var permitted = Entity.collideBoundingBox(this, movement, getBoundingBox(), level, java.util.List.of());
        setPos(start.add(permitted));
        setDeltaMovement(permitted);
        if (permitted.lengthSqr() > 1e-5) face(permitted);
    }

    private void tryContact(ServerLevel level, Vec3 from, Vec3 to) {
        Entity nearest = target;
        Vec3 hit = nearest == null ? null : contact(from, to, nearest);
        if (nearest == null) {
            double best = Double.POSITIVE_INFINITY;
            for (var candidate : DroneSwarm.candidates(receiver)) {
                if (DroneSwarm.reserved(receiver, this, candidate)) continue;
                Vec3 point = contact(from, to, candidate);
                if (point == null || from.distanceToSqr(point) >= best || !eligibleTarget(level, candidate)) continue;
                nearest = candidate;
                hit = point;
                best = from.distanceToSqr(point);
            }
        }
        if (hit == null || !eligibleTarget(level, nearest) || !DroneGeometry.clear(level, this, from, hit)
                || !DroneGeometry.clear(level, this, DroneTargets.aim(nearest), hit)) return;
        // Seal the single contact before the NeoForge and vanilla receiver callbacks.
        target = nearest;
        fade(level);
        Vec3 at = hit;
        if (EventHooks.onProjectileImpact(this, new EntityHitResult(nearest, at)) || !activeOwner(level)
                || !eligibleTarget(level, nearest) || contact(from, to, nearest) == null
                || !DroneGeometry.clear(level, this, from, at)) return;
        if (nearest instanceof LivingEntity living) {
            living.hurt(damageSources().thrown(this, receiver), CONTACT_HP);
        } else if (nearest instanceof Projectile incoming) {
            incoming.discard();
        }
        if (!isRemoved() && receiver.level() == level) DroneCue.send(receiver, DroneCue.Kind.STRIKE, at);
    }

    private static Vec3 contact(Vec3 from, Vec3 to, Entity other) {
        if (other instanceof Projectile)
            return DroneGeometry.movingContact(from, to, other.getBoundingBox(), other.getDeltaMovement());
        return DroneGeometry.contact(from, to, other.getBoundingBox(), DroneGeometry.CONTACT_RADIUS);
    }

    private void fade(ServerLevel level) {
        // Keep the reservation during fade, like the source's dying slot.
        fadeEnds = level.getGameTime() + DroneGeometry.FADE;
        setDeltaMovement(DroneGeometry.limited(getDeltaMovement(), FADE_DISTANCE));
        phase(Phase.FADING);
    }

    private void phase(Phase phase) { entityData.set(PHASE, (byte) phase.ordinal()); }

    private void face(Vec3 movement) {
        setYRot((float) (Mth.atan2(-movement.x, movement.z) * Mth.RAD_TO_DEG));
        setXRot((float) (-Mth.atan2(movement.y, movement.horizontalDistance()) * Mth.RAD_TO_DEG));
    }
}
