package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.Rac1DamageConversion;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/** Class 153: a transient, accelerating missile with an admitted Gold variant. */
public final class Rac1DevastatorMissile extends Projectile {
    private static final EntityDataAccessor<Boolean> ACCEPTED = SynchedEntityData.defineId(
            Rac1DevastatorMissile.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> GOLD = SynchedEntityData.defineId(
            Rac1DevastatorMissile.class, EntityDataSerializers.BOOLEAN);
    private static final double BLAST_RADIUS = 2;
    private static final int MAX_GOLD_BLASTS = 3;
    private static final float ORIGINAL_DIRECT_DAMAGE = 3;
    private static final float ORIGINAL_SPLASH_DAMAGE = 3;
    private static final float DEVASTATOR_BOOST = 1.25F;

    private ServerPlayer shooter;
    private LivingEntity target;
    private DevastatorActionEvent.EquipIdentity equip;
    private int flightTicks;
    private int blasts;
    private @Nullable Entity ignoredReceiver;
    private long lastFlightTick;
    private boolean terminal;
    private boolean ticking;

    public Rac1DevastatorMissile(EntityType<? extends Rac1DevastatorMissile> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ACCEPTED, false);
        builder.define(GOLD, false);
    }

    /** Server-authored flight acceptance, synchronized for presentation. */
    public boolean isAccepted() { return entityData.get(ACCEPTED); }
    public boolean isGold() { return entityData.get(GOLD); }

    @Override public boolean isPushedByFluid() { return false; }

    void prepare(ServerPlayer shooter, DevastatorActionEvent.EquipIdentity equip, DevastatorFlight.Launch launch,
                 boolean gold) {
        this.shooter = shooter;
        this.equip = equip;
        this.target = launch.target();
        entityData.set(GOLD, gold);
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
                getDeltaMovement().normalize(), null, null, isGold(), 0, false);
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
        if (!loadedFlight(level, from, to)) {
            discard();
            return;
        }
        if (!inRange(to)) {
            expire(level, velocity);
            return;
        }
        setDeltaMovement(velocity);
        var solid = DevastatorFlight.clip(level, this, from, to);
        boolean hitsSolid = solid.getType() != HitResult.Type.MISS;
        var state = hitsSolid && solid instanceof BlockHitResult block ? level.getBlockState(block.getBlockPos()) : null;
        var groundedCrate = state != null && RangedCrateHits.ordinary(state) ? RangedCrateHits.capture(level, solid) : null;
        var redSolid = state != null && RangedCrateHits.redCrate(state)
                ? RangedCrateHits.captureDevastatorRed(this, solid) : null;
        var direct = firstEntity(level, from, hitsSolid ? solid.getLocation() : to, hitsSolid);
        if (direct != null) {
            var receiver = direct.getEntity();
            boolean redCarrier = receiver instanceof FallingBlockEntity carrier
                    && RangedCrateHits.redCrate(carrier.getBlockState());
            var red = redCarrier ? RangedCrateHits.captureDevastatorRed(this, direct) : null;
            var ordinary = receiver instanceof FallingBlockEntity && !redCarrier
                    ? RangedCrateHits.capture(level, direct) : null;
            boolean vetoed = EventHooks.onProjectileImpact(this, direct);
            if (!unchanged(level, from, velocity)) {
                discard();
                return;
            }
            if (!vetoed && redCarrier) {
                // This was the contact even if its incarnation was removed during the hook.
                impact(level, direct, from, to, velocity, null, red);
                return;
            }
            if (!vetoed && directCandidate(receiver)) {
                impact(level, direct, from, to, velocity, ordinary, null);
                return;
            }
        }
        if (solid instanceof TriangleRays.MeshHit mesh) {
            if (unchanged(level, from, velocity))
                blast(level, mesh.getLocation(), null, velocity, mesh.triangle().normal(), () -> {});
            else discard();
            return;
        }
        if (hitsSolid) {
            boolean vetoed = EventHooks.onProjectileImpact(this, solid);
            if (vetoed || !unchanged(level, from, velocity)) discard();
            else impact(level, solid, from, to, velocity, groundedCrate, redSolid);
            return;
        }
        setPos(to);
        updateRotation();
        if (++flightTicks >= DevastatorFlight.LIFE_TICKS) expire(level, velocity);
    }

    private boolean inFlightBounds(ServerLevel level, Vec3 from, Vec3 to) {
        return inRange(to) && loadedFlight(level, from, to);
    }

    private boolean inRange(Vec3 to) {
        double limit = DevastatorFlight.RANGE;
        return to.subtract(shooter.position()).horizontalDistanceSqr() <= limit * limit;
    }

    private boolean loadedFlight(ServerLevel level, Vec3 from, Vec3 to) {
        return DevastatorFlight.loaded(level, new AABB(from, to).inflate(.12))
                && level.isPositionEntityTicking(BlockPos.containing(to));
    }

    private void expire(ServerLevel level, Vec3 velocity) {
        if (isGold()) blast(level, position(), null, velocity, null, () -> {});
        else discard();
    }

    private @Nullable Vec3 guidance(ServerLevel level, Vec3 from) {
        if (target == null || flightTicks < DevastatorFlight.STRAIGHT_TICKS) return null;
        Vec3 point = target.getBoundingBox().getCenter();
        double limit = DevastatorFlight.RANGE;
        if (target.level() != level || level.getEntity(target.getUUID()) != target
                || !DevastatorFlight.mayDamage(shooter, target)
                || point.distanceToSqr(from) > limit * limit
                || !DevastatorFlight.visible(level, this, from, point)) {
            target = null; // No retarget until another admitted Gold blast.
            return null;
        }
        return point.subtract(from);
    }

    private boolean unchanged(ServerLevel level, Vec3 from, Vec3 velocity) {
        return !isRemoved() && validOwner(level) && position().equals(from) && getDeltaMovement().equals(velocity);
    }

    private boolean directCandidate(Entity receiver) {
        return receiver != ignoredReceiver && canHitEntity(receiver)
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

    private void impact(ServerLevel level, HitResult contact, Vec3 from, Vec3 to, Vec3 velocity,
                        @Nullable RangedCrateHits.Contact ordinary,
                        @Nullable RangedCrateHits.DevastatorRedContact red) {
        Vec3 point = contact.getLocation();
        Vec3 normal = contact instanceof BlockHitResult block
                ? Vec3.atLowerCornerOf(block.getDirection().getNormal()) : null;
        BooleanSupplier current = () -> acceptedContactOwner(point) == shooter && loadedFlight(level, from, to)
                && sameCrateContact(level, contact, from, to);
        blast(level, point, contact, velocity, normal, () -> {
            if (ordinary != null) ordinary.commit(shooter, RangedCrateHits.Fuse.IMPACT, current);
            else if (red != null) red.arm(current);
        });
    }

    private boolean sameCrateContact(ServerLevel level, HitResult contact, Vec3 from, Vec3 to) {
        var solid = DevastatorFlight.clip(level, this, from, to);
        if (contact instanceof BlockHitResult) return RangedCrateHits.sameHit(contact, solid);
        boolean stopped = solid.getType() == HitResult.Type.BLOCK;
        return RangedCrateHits.sameHit(contact, firstEntity(level, from, stopped ? solid.getLocation() : to, stopped));
    }

    private void blast(ServerLevel level, Vec3 point, @Nullable HitResult contact, Vec3 velocity,
                       @Nullable Vec3 normal, Runnable crateContact) {
        terminal = true;
        setPos(point);
        setDeltaMovement(Vec3.ZERO);
        int blastIndex = ++blasts;
        boolean continuing = false;
        try {
            Vec3 sightOrigin = normal == null ? point : point.add(normal.scale(.02));
            var area = new AABB(point, point).inflate(blastRadius());
            boolean loaded = DevastatorFlight.loaded(level, area);
            var wall = loaded ? Rac1ExplosiveHits.captureBlast(level, damageSources().explosion(this, shooter),
                    point, sightOrigin, blastRadius()) : null;
            List<LivingEntity> splash = loaded ? splashTargets(level, area, point, sightOrigin) : List.of();
            var delivered = new HashSet<UUID>();
            if (contact instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity direct) {
                damage(level, direct, delivered, true);
            }
            for (var receiver : splash) {
                if (!isGold() || acceptedContactOwner(point) == shooter && inSplash(level, receiver, point, sightOrigin))
                    damage(level, receiver, delivered, false);
            }
            // Keep the crate in place for the existing living splash visibility checks.
            crateContact.run();
            if (wall != null) wall.commit(() -> acceptedContactOwner(point) == shooter
                    && DevastatorFlight.loaded(level, area));
            continuing = isGold() && (contact != null || normal != null) && blastIndex < MAX_GOLD_BLASTS
                    && ++flightTicks < DevastatorFlight.LIFE_TICKS && acceptedContactOwner(point) == shooter
                    && ricochet(level, contact, velocity, normal);
        } finally {
            if (!continuing) discard();
            DevastatorActionEvent.missile(DevastatorActionEvent.Kind.BLAST, level, equip, getUUID(), point,
                    velocity.normalize(), normal, contact, isGold(), blastIndex, continuing);
        }
    }

    private boolean ricochet(ServerLevel level, @Nullable HitResult contact, Vec3 velocity, @Nullable Vec3 normal) {
        Vec3 face = normal == null ? new Vec3(0, 1, 0) : normal;
        Vec3 next = position().add(face.scale(.05));
        if (!inFlightBounds(level, position(), next)) return false;
        // The swept point may leave the contacted plane but may not jump through a second face.
        var clearance = DevastatorFlight.clip(level, this, next, next.add(face.scale(.01)));
        if (clearance instanceof TriangleRays.MeshHit
                || clearance instanceof BlockHitResult block && block.isInside()) return false;
        if (contact instanceof EntityHitResult entity) ignoredReceiver = entity.getEntity();
        Vec3 reflected = velocity.subtract(face.scale(2 * velocity.dot(face)));
        setPos(next);
        setDeltaMovement(reflected);
        target = DevastatorFlight.retarget(level, this, shooter, ignoredReceiver);
        updateRotation();
        hasImpulse = true;
        terminal = false;
        return true;
    }

    private List<LivingEntity> splashTargets(ServerLevel level, AABB area, Vec3 point, Vec3 sightOrigin) {
        return level.getEntitiesOfClass(LivingEntity.class, area, receiver -> inSplash(level, receiver, point, sightOrigin))
                .stream().sorted(Comparator.comparingInt(Entity::getId)).toList();
    }

    private double blastRadius() {
        return isGold() ? 2 * BLAST_RADIUS : BLAST_RADIUS;
    }

    private boolean inSplash(ServerLevel level, LivingEntity receiver, Vec3 point, Vec3 sightOrigin) {
        if (!DevastatorFlight.mayDamage(shooter, receiver)) return false;
        Vec3 nearest = DevastatorFlight.nearest(receiver.getBoundingBox(), point);
        double radius = blastRadius();
        return nearest.distanceToSqr(point) <= radius * radius && DevastatorFlight.visible(level, this, sightOrigin, nearest);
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
