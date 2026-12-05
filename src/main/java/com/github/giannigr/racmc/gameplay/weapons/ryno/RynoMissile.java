package com.github.giannigr.racmc.gameplay.weapons.ryno;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/** Class 457: transferred only by native tracking, with one optional terminal contact. */
public final class RynoMissile extends Projectile {
    private static final EntityDataAccessor<Integer> BARREL = SynchedEntityData.defineId(
            RynoMissile.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> LAUNCHED = SynchedEntityData.defineId(
            RynoMissile.class, EntityDataSerializers.LONG);

    private ServerPlayer shooter;
    private LivingEntity target;
    private RynoBallistics.Flight flight;
    private RynoAim.Launch launch;
    private RangedCrateHits.Contact launchCrate;
    private Vec3 launchEye;
    private Vec3 previousAim;
    private int sourceAge;
    private long lastFlightTick;
    private boolean terminal;
    private boolean ticking;

    public RynoMissile(EntityType<? extends RynoMissile> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(BARREL, 0).define(LAUNCHED, -1L);
    }

    public int barrel() { return entityData.get(BARREL); }
    public long launchTick() { return entityData.get(LAUNCHED); }
    public boolean accepted() { return launchTick() >= 0; }
    @Override public boolean isPushedByFluid() { return false; }

    void prepare(ServerPlayer owner, int barrel, RynoAim.Launch start, @Nullable LivingEntity lock) {
        shooter = owner;
        target = lock;
        previousAim = lock == null ? null : RynoAim.aimPoint(lock);
        setOwner(owner);
        entityData.set(BARREL, barrel);
        launch = start;
        launchEye = owner.getEyePosition();
        launchCrate = RangedCrateHits.capture(owner.serverLevel(), start.obstruction());
        var random = level().random;
        flight = new RynoBallistics.Flight(start.muzzle(), start.bearing(), (2 * random.nextDouble() - 1) * Math.PI,
                (2 * random.nextDouble() - 1) * Math.PI, (2 * random.nextDouble() - 1) * .00967,
                (2 * random.nextDouble() - 1) * .02406);
        setPos(start.obstruction() == null ? start.muzzle() : start.obstruction().getLocation());
        orient(start.bearing());
        xRotO = getXRot();
        yRotO = getYRot();
    }

    boolean canCommit(ServerLevel level) {
        return validOwner(level) && !isRemoved() && !accepted()
                && position().equals(launch.obstruction() == null ? launch.muzzle() : launch.obstruction().getLocation());
    }

    void commit(ServerLevel level) {
        lastFlightTick = level.getGameTime();
        entityData.set(LAUNCHED, lastFlightTick);
        RynoPayload.flight(RynoPayload.Kind.LAUNCH, level, shooter, this, position(), launch.bearing(), Vec3.ZERO);
        if (launch.obstruction() != null) {
            var obstruction = launch.obstruction();
            impact(level, obstruction, launch.bearing(), launchCrate, shooter, launchEye, launch.muzzle(), () ->
                    launchEye.equals(shooter.getEyePosition())
                    && RynoAim.loaded(level, launchEye, launch.muzzle())
                    && RangedCrateHits.sameHit(obstruction,
                            RynoAim.contact(level, shooter, launchEye, launch.muzzle(), false)));
        }
        launch = null;
        launchCrate = null;
        launchEye = null;
    }

    @Override public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            super.tick();
            return;
        }
        if (terminal || ticking || isRemoved()) return;
        if (!accepted() || !validOwner(level) || level.getGameTime() - lastFlightTick > 1) {
            discard();
            return;
        }
        lastFlightTick = level.getGameTime();
        ticking = true;
        try {
            super.tick();
            if (!validOwner(level) || isRemoved()) {
                discard();
                return;
            }
            fly(level);
        } finally {
            ticking = false;
        }
    }

    private boolean validOwner(ServerLevel level) {
        return shooter != null && RynoAim.activeOwner(shooter, level) && getOwner() == shooter;
    }

    boolean mayStrike(LivingEntity receiver) {
        return canHitEntity(receiver) && RynoAim.mayDamage(shooter, receiver);
    }

    private void fly(ServerLevel level) {
        Vec3 starting = position();
        Vec3 aim = resolveAim(level);
        Vec3 perCount = aim == null || previousAim == null ? Vec3.ZERO
                : aim.subtract(previousAim).scale(1d / RynoBallistics.STEPS_PER_TICK);
        if (!RynoPayload.finite(perCount, 1)) perCount = Vec3.ZERO;
        previousAim = aim;
        for (int step = 0; step < RynoBallistics.STEPS_PER_TICK; step++) {
            Vec3 from = position();
            if (sourceAge >= RynoBallistics.LIFE_COUNTS || !inFlightBounds(level, from, from)) {
                discard();
                return;
            }
            flight.advance(sourceAge++, aim, perCount);
            Vec3 to = flight.path(flight.wobble);
            if (!inFlightBounds(level, from, to)) {
                discard();
                return;
            }
            if (flight.wobble > .1 && RynoAim.terrain(level, this, from, to).getType() == HitResult.Type.BLOCK) {
                do {
                    flight.wobble *= .7;
                    to = flight.path(flight.wobble);
                } while (flight.wobble > .1 && inFlightBounds(level, from, to)
                        && RynoAim.terrain(level, this, from, to).getType() == HitResult.Type.BLOCK);
                flight.align(to.subtract(from));
            }
            if (!inFlightBounds(level, from, to)) {
                discard();
                return;
            }
            Vec3 heading = to.subtract(from).normalize();
            if (heading.lengthSqr() < .9) heading = flight.heading();
            var contact = RynoAim.contact(level, this, from, to, true);
            if (contact.getType() != HitResult.Type.MISS) {
                var endpoint = to;
                impact(level, contact, heading, RangedCrateHits.capture(level, contact), this, from, endpoint,
                        () -> RynoAim.loaded(level, from, endpoint) && RangedCrateHits.sameHit(contact,
                                RynoAim.contact(level, this, from, endpoint, true)));
                return;
            }
            setPos(to);
            orient(heading);
            if (sourceAge % 32 == RynoBallistics.LIFE_COUNTS % 32) changePhaseRates();
        }
        setDeltaMovement(position().subtract(starting));
    }

    private void changePhaseRates() {
        if (random.nextBoolean()) flight.rateA *= -.7 - random.nextDouble() * .8;
        if (random.nextBoolean()) flight.rateB *= -.6 - random.nextDouble();
    }

    private @Nullable Vec3 resolveAim(ServerLevel level) {
        if (target != null && target.level() == level && level.getEntity(target.getUUID()) == target
                && RynoAim.mayDamage(shooter, target)
                && position().distanceToSqr(RynoAim.aimPoint(target)) <= RynoBallistics.MAX_RANGE * RynoBallistics.MAX_RANGE) {
            return RynoAim.aimPoint(target);
        }
        target = null;
        return null;
    }

    private boolean inFlightBounds(ServerLevel level, Vec3 from, Vec3 to) {
        return to.subtract(shooter.position()).horizontalDistanceSqr() <= RynoBallistics.MAX_RANGE * RynoBallistics.MAX_RANGE
                && RynoAim.loaded(level, from, to) && level.isPositionEntityTicking(BlockPos.containing(to));
    }

    private void orient(Vec3 heading) {
        setYRot((float) Math.toDegrees(RynoBallistics.yaw(heading)));
        setXRot((float) Math.toDegrees(RynoBallistics.pitch(heading)));
    }

    private void impact(ServerLevel level, HitResult contact, Vec3 direction,
                         @Nullable RangedCrateHits.Contact crate, Entity rayActor, Vec3 from, Vec3 to,
                         BooleanSupplier visible) {
        terminal = true;
        Vec3 before = position();
        Vec3 motion = getDeltaMovement();
        boolean surface = contact instanceof BlockHitResult || contact instanceof TriangleRays.MeshHit;
        var entity = contact instanceof EntityHitResult hit ? hit.getEntity() : null;
        try {
            if (!(contact instanceof TriangleRays.MeshHit) && EventHooks.onProjectileImpact(this, contact)
                    || !validOwner(level) || isRemoved()
                    || !before.equals(position()) || !motion.equals(getDeltaMovement())) return;
            Vec3 point = contact.getLocation();
            Vec3 normal = surface ? TriangleRays.normal(contact) : Vec3.ZERO;
            setPos(point);
            setDeltaMovement(Vec3.ZERO);
            if (entity instanceof LivingEntity living && mayStrike(living)
                    && living.getBoundingBox().inflate(1e-6).contains(point)) {
                living.hurt(damageSources().thrown(this, shooter), RynoBallistics.DAMAGE);
            } else if (crate != null) {
                crate.commit(shooter, RangedCrateHits.Fuse.IMPACT,
                        () -> currentContact(level, point) && visible.getAsBoolean());
            } else if (contact instanceof TriangleRays.MeshHit mesh) {
                // R.Y.N.O.'s terminal explosion has zero splash; only this exact impact can affect the receiver.
                Rac1ExplosiveHits.impact(level, damageSources().explosion(this, shooter), rayActor, from, to, mesh,
                        () -> currentContact(level, point) && visible.getAsBoolean());
            }
            if (currentContact(level, point)) {
                RynoPayload.flight(RynoPayload.Kind.IMPACT, level, shooter, this, point, direction, normal);
            }
        } finally {
            discard();
        }
    }

    private boolean currentContact(ServerLevel level, Vec3 point) {
        return !isRemoved() && validOwner(level) && position().equals(point) && getDeltaMovement().equals(Vec3.ZERO);
    }
}
