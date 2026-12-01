package com.github.giannigr.racmc.item.weapon.devastator;

import com.github.giannigr.racmc.item.weapon.Rac1DamageConversion;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/** Class 153: a transient, accelerating missile with one contact-triggered blast. */
public final class Rac1DevastatorMissile extends Projectile {
    private static final EntityDataAccessor<Boolean> ACCEPTED = SynchedEntityData.defineId(
            Rac1DevastatorMissile.class, EntityDataSerializers.BOOLEAN);
    private static final double BLAST_RADIUS = 2;
    private static final float ORIGINAL_DIRECT_DAMAGE = 3;
    private static final float ORIGINAL_SPLASH_DAMAGE = 3;
    private static final float DEVASTATOR_BOOST = 1.25F;

    private ServerPlayer shooter;
    private LivingEntity target;
    private DevastatorActionEvent.EquipIdentity equip;
    private int flightTicks;
    private long lastFlightTick;
    private boolean terminal;
    private boolean ticking;

    public Rac1DevastatorMissile(EntityType<? extends Rac1DevastatorMissile> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ACCEPTED, false);
    }

    /** Server-authored flight acceptance, synchronized for presentation. */
    public boolean isAccepted() { return entityData.get(ACCEPTED); }

    @Override public boolean isPushedByFluid() { return false; }

    void prepare(ServerPlayer shooter, DevastatorActionEvent.EquipIdentity equip, DevastatorFlight.Launch launch) {
        this.shooter = shooter;
        this.equip = equip;
        this.target = launch.target();
        setOwner(shooter);
        setPos(launch.muzzle());
        setDeltaMovement(launch.heading().scale(DevastatorFlight.INITIAL_SPEED));
        double yaw = Math.toDegrees(Math.atan2(launch.heading().x, launch.heading().z));
        double pitch = Math.toDegrees(Math.atan2(launch.heading().y, launch.heading().horizontalDistance()));
        setYRot((float) yaw);
        setXRot((float) pitch);
        yRotO = getYRot();
        xRotO = getXRot();
    }

    void commit(ServerLevel level) {
        if (isAccepted() || isRemoved() || !validOwner(level)) return;
        lastFlightTick = level.getGameTime();
        entityData.set(ACCEPTED, true);
        DevastatorActionEvent.missile(DevastatorActionEvent.Kind.LAUNCH, level, equip, getUUID(), position(),
                getDeltaMovement().normalize(), null, null);
    }

    @Override public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            super.tick();
            return;
        }
        if (terminal || ticking || isRemoved()) return;
        if (!isAccepted()) {
            if (shooter == null) discard(); // summon or unresolved load, never an accepted missile
            return;
        }
        long now = level.getGameTime();
        if (!validOwner(level) || now - lastFlightTick > 1 || !inFlightBounds(level, position(), position())) {
            discard();
            return;
        }
        lastFlightTick = now;
        ticking = true;
        try {
            super.tick();
            if (!isRemoved() && validOwner(level)) fly(level);
            else discard();
        } finally {
            ticking = false;
        }
    }

    private boolean validOwner(ServerLevel level) {
        return shooter != null && level() == level && DevastatorLauncher.validOwner(shooter, level)
                && getOwner() == shooter;
    }

    public @Nullable ServerPlayer acceptedOwner() {
        return isAccepted() && !isRemoved() && level() instanceof ServerLevel level && validOwner(level)
                ? shooter : null;
    }

    public @Nullable ServerPlayer acceptedContactOwner(Vec3 point) {
        return terminal && position().equals(point) && getDeltaMovement().equals(Vec3.ZERO) ? acceptedOwner() : null;
    }

    private void fly(ServerLevel level) {
        Vec3 from = position();
        Vec3 current = getDeltaMovement();
        Vec3 velocity = DevastatorFlight.stepVelocity(current, guidance(level, from));
        Vec3 to = from.add(velocity);
        if (!inFlightBounds(level, from, to)) {
            discard();
            return;
        }
        setDeltaMovement(velocity);
        var solid = DevastatorFlight.clip(level, this, from, to);
        boolean hitsSolid = solid.getType() != HitResult.Type.MISS;
        var solidPos = solid.getBlockPos();
        var state = hitsSolid ? level.getBlockState(solidPos) : null;
        var groundedCrate = state != null && RangedCrateHits.ordinary(state) ? level.getBlockEntity(solidPos) : null;
        var redSolid = state != null && RangedCrateHits.redCrate(state)
                ? RangedCrateHits.captureDevastatorRed(this, solid) : null;
        var direct = firstEntity(level, from, hitsSolid ? solid.getLocation() : to, hitsSolid);
        if (direct != null) {
            var receiver = direct.getEntity();
            boolean redCarrier = receiver instanceof FallingBlockEntity carrier
                    && RangedCrateHits.redCrate(carrier.getBlockState());
            var red = redCarrier ? RangedCrateHits.captureDevastatorRed(this, direct) : null;
            boolean vetoed = EventHooks.onProjectileImpact(this, direct);
            if (!unchanged(level, from, velocity)) {
                discard();
                return;
            }
            if (!vetoed && redCarrier) {
                // This was the contact even if its incarnation was removed during the hook.
                blast(level, direct, velocity, redMutation(red));
                return;
            }
            if (!vetoed && directCandidate(receiver)) {
                blast(level, direct, velocity, receiver instanceof FallingBlockEntity
                        ? () -> breakOrdinaryContact(level, direct, null) : null);
                return;
            }
        }
        if (hitsSolid) {
            boolean vetoed = EventHooks.onProjectileImpact(this, solid);
            if (vetoed || !unchanged(level, from, velocity)) discard();
            else blast(level, solid, velocity, groundedCrate != null
                    ? () -> breakOrdinaryContact(level, solid, groundedCrate) : redMutation(redSolid));
            return;
        }
        setPos(to);
        updateRotation();
        if (++flightTicks >= DevastatorFlight.LIFE_TICKS) discard();
    }

    private boolean inFlightBounds(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 offset = to.subtract(shooter.position());
        double limit = DevastatorFlight.RANGE;
        return offset.horizontalDistanceSqr() <= limit * limit
                && DevastatorFlight.loaded(level, new AABB(from, to).inflate(.12))
                && level.isPositionEntityTicking(BlockPos.containing(to));
    }

    private @Nullable Vec3 guidance(ServerLevel level, Vec3 from) {
        if (target == null || flightTicks < DevastatorFlight.STRAIGHT_TICKS) return null;
        Vec3 point = target.getBoundingBox().getCenter();
        double limit = DevastatorFlight.RANGE;
        if (target.level() != level || level.getEntity(target.getUUID()) != target
                || !DevastatorFlight.mayDamage(shooter, target)
                || point.distanceToSqr(from) > limit * limit
                || !DevastatorFlight.visible(level, this, from, point)) {
            target = null; // loss is permanent; never search for another receiver in flight
            return null;
        }
        return point.subtract(from);
    }

    private boolean unchanged(ServerLevel level, Vec3 from, Vec3 velocity) {
        return !isRemoved() && validOwner(level) && position().equals(from) && getDeltaMovement().equals(velocity);
    }

    private boolean directCandidate(Entity receiver) {
        return canHitEntity(receiver)
                && (receiver instanceof LivingEntity living && DevastatorFlight.mayDamage(shooter, living)
                    || receiver instanceof FallingBlockEntity carrier
                        && RangedCrateHits.eligible(carrier.getBlockState()));
    }

    private @Nullable EntityHitResult firstEntity(ServerLevel level, Vec3 from, Vec3 end, boolean endsAtSolid) {
        // ProjectileUtil's nearest-entity overload discards the contact point. Keep the swept
        // point for both the native impact hook and the single authoritative blast.
        var area = new AABB(from, end).inflate(.12);
        Entity first = null;
        Vec3 contact = null;
        double bound = endsAtSolid ? from.distanceToSqr(end) : Double.POSITIVE_INFINITY;
        for (var candidate : level.getEntities(this, area, this::directCandidate)) {
            var box = candidate.getBoundingBox();
            var point = box.contains(from) ? from : box.clip(from, end).orElse(null);
            if (point == null) continue;
            double distance = point.distanceToSqr(from);
            if (distance < bound || distance == bound && first != null && candidate.getId() < first.getId()) {
                first = candidate;
                contact = point;
                bound = distance;
            }
        }
        return first == null ? null : new EntityHitResult(first, contact);
    }

    private static @Nullable Runnable redMutation(@Nullable RangedCrateHits.DevastatorRedContact contact) {
        return contact != null && contact.stillCurrent() ? contact::arm : null;
    }

    private void blast(ServerLevel level, HitResult contact, Vec3 velocity, @Nullable Runnable crateContact) {
        terminal = true;
        Vec3 point = contact.getLocation();
        Vec3 normal = contact instanceof BlockHitResult block
                ? Vec3.atLowerCornerOf(block.getDirection().getNormal()) : null;
        setPos(point);
        setDeltaMovement(Vec3.ZERO);
        try {
            Vec3 sightOrigin = normal == null ? point : point.add(normal.scale(.02));
            var splash = splashTargets(level, point, sightOrigin);
            var delivered = new HashSet<UUID>();
            if (contact instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity direct) {
                damage(level, direct, delivered, true);
            }
            for (var receiver : splash) damage(level, receiver, delivered, false);
            // Keep the crate in place for the existing living splash visibility checks.
            if (crateContact != null) crateContact.run();
        } finally {
            discard();
            DevastatorActionEvent.missile(DevastatorActionEvent.Kind.BLAST, level, equip, getUUID(), point,
                    velocity.normalize(), normal, contact);
        }
    }

    private void breakOrdinaryContact(ServerLevel level, HitResult contact, @Nullable BlockEntity groundedCrate) {
        if (isRemoved() || !validOwner(level)) return;
        if (contact instanceof BlockHitResult block && groundedCrate != null) {
            var pos = block.getBlockPos();
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) == groundedCrate
                    && RangedCrateHits.ordinary(level.getBlockState(pos))) {
                RangedCrateHits.grounded(this, pos);
            }
        } else if (contact instanceof EntityHitResult hit && hit.getEntity() instanceof FallingBlockEntity carrier
                && !carrier.isRemoved() && carrier.getBoundingBox().inflate(1.0E-6).contains(hit.getLocation())
                && RangedCrateHits.ordinary(carrier.getBlockState())) {
            RangedCrateHits.airborne(this, carrier);
        }
    }

    private List<LivingEntity> splashTargets(ServerLevel level, Vec3 point, Vec3 sightOrigin) {
        var area = new AABB(point, point).inflate(BLAST_RADIUS);
        if (!DevastatorFlight.loaded(level, area)) return List.of();
        return level.getEntitiesOfClass(LivingEntity.class, area, receiver -> {
            if (!DevastatorFlight.mayDamage(shooter, receiver)) return false;
            Vec3 nearest = DevastatorFlight.nearest(receiver.getBoundingBox(), point);
            return nearest.distanceToSqr(point) <= BLAST_RADIUS * BLAST_RADIUS
                    && DevastatorFlight.visible(level, this, sightOrigin, nearest);
        }).stream().sorted(Comparator.comparingInt(Entity::getId)).toList();
    }

    private void damage(ServerLevel level, LivingEntity receiver, Set<UUID> delivered, boolean direct) {
        if (!isRemoved() && validOwner(level) && receiver.level() == level
                && DevastatorFlight.mayDamage(shooter, receiver) && delivered.add(receiver.getUUID())) {
            var source = direct ? damageSources().thrown(this, shooter) : damageSources().explosion(this, shooter);
            float originalDamage = direct ? ORIGINAL_DIRECT_DAMAGE : ORIGINAL_SPLASH_DAMAGE;
            receiver.hurt(source, Rac1DamageConversion.rawHp(originalDamage, DEVASTATOR_BOOST));
        }
    }
}
