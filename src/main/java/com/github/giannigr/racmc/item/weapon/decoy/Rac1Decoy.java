package com.github.giannigr.racmc.item.weapon.decoy;

import com.github.giannigr.racmc.item.weapon.Rac1ActorBurst;
import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import com.github.giannigr.racmc.item.weapon.bomb.BombGlovePose;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Class 203. A temporary living target so selected melee mobs can use their own goals and hit events. */
public final class Rac1Decoy extends PathfinderMob {
    public enum Phase { FLIGHT, WALL, INFLATED, DEFLATE, SHRINK }

    private static final EntityDataAccessor<Byte> PHASE =
            SynchedEntityData.defineId(Rac1Decoy.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> PHASE_START =
            SynchedEntityData.defineId(Rac1Decoy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> SURFACE =
            SynchedEntityData.defineId(Rac1Decoy.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> SHRINKS_INFLATED =
            SynchedEntityData.defineId(Rac1Decoy.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> GOLD =
            SynchedEntityData.defineId(Rac1Decoy.class, EntityDataSerializers.BOOLEAN);

    private final Set<UUID> redirected = new HashSet<>();
    private UUID owner;
    private int ownerEntityId;
    private long admittedAt;
    private boolean committed;
    private boolean crateTouched;
    private DecoyCrateContact releaseCrate;
    private int flightTicks;
    private long lastBounce = Long.MIN_VALUE / 2;
    private UUID lastAttacker;
    private long lastHit = Long.MIN_VALUE / 2;
    private boolean deliveringHit;
    private boolean finished;

    public Rac1Decoy(EntityType<? extends Rac1Decoy> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
        setPersistenceRequired();
        refreshDimensions();
    }

    public static EntityType<Rac1Decoy> entityType() {
        return EntityType.Builder.<Rac1Decoy>of(Rac1Decoy::new, net.minecraft.world.entity.MobCategory.MISC)
                .sized(.58f, 1.0f).clientTrackingRange(6).updateInterval(1).noSave().fireImmune().build("decoy");
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeSupplier attributes() {
        // Four original units, using the mod's five Minecraft HP per unit.
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 20).add(Attributes.KNOCKBACK_RESISTANCE, 1).build();
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, (byte) Phase.FLIGHT.ordinal());
        builder.define(PHASE_START, 0);
        builder.define(SURFACE, (byte) Direction.UP.get3DDataValue());
        builder.define(SHRINKS_INFLATED, false);
        builder.define(GOLD, false);
    }

    public Phase phase() { return Phase.values()[entityData.get(PHASE)]; }
    public boolean isGold() { return entityData.get(GOLD); }
    public int phaseAge() { return Math.max(0, (int) level().getGameTime() - entityData.get(PHASE_START)); }
    public Direction surface() { return Direction.from3DDataValue(entityData.get(SURFACE)); }
    public boolean shrinksInflated() { return entityData.get(SHRINKS_INFLATED); }
    private void enter(Phase next) {
        entityData.set(PHASE_START, (int) level().getGameTime());
        entityData.set(PHASE, (byte) next.ordinal());
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PHASE.equals(key)) refreshDimensions();
    }

    @Override public EntityDimensions getDefaultDimensions(Pose pose) {
        var dimensions = super.getDefaultDimensions(pose);
        return phase() == Phase.INFLATED ? dimensions : dimensions.scale(.5f);
    }

    void release(ServerPlayer player, Vec3 point, Vec3 velocity) {
        release(player, point, velocity, false);
    }

    void release(ServerPlayer player, Vec3 point, Vec3 velocity, boolean gold) {
        if (owner != null) throw new IllegalStateException("Decoy was already released");
        owner = player.getUUID();
        ownerEntityId = player.getId();
        admittedAt = level().getGameTime();
        if (gold) {
            entityData.set(GOLD, true);
            getAttribute(Attributes.MAX_HEALTH).addTransientModifier(new AttributeModifier(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("racmc", "gold_decoy_health"),
                    1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            setHealth(getMaxHealth());
        }
        setPos(point);
        setYRot(player.getYRot());
        setDeltaMovement(velocity);
        enter(Phase.FLIGHT);
    }

    void probeRelease(ServerPlayer player) {
        Vec3 from = BombGlovePose.palmRoot(player);
        Vec3 to = position().add(position().subtract(from).normalize().scale(getBbWidth() / 2));
        releaseCrate = DecoyCrateContact.take(player.serverLevel(), this,
                getBoundingBox().move(from.subtract(position())), position().subtract(from));
        var hit = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (hit.getType() == HitResult.Type.MISS && level().noCollision(this, getBoundingBox())) return;
        if (hit.getType() != HitResult.Type.MISS) {
            var face = hit.getDirection();
            entityData.set(SURFACE, (byte) face.get3DDataValue());
            Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
            double clearance = face.getAxis() == Direction.Axis.Y
                    ? (face == Direction.DOWN ? getBbHeight() : 0) : getBbWidth() / 2;
            setPos(hit.getLocation().add(normal.scale(clearance + .01)));
        } else {
            setPos(from);
        }
        setDeltaMovement(Vec3.ZERO);
        enter(Phase.WALL);
    }

    void commit(ServerLevel world) {
        committed = true;
        var player = validOwner(world);
        if (player == null) {
            discard();
            return;
        }
        var crate = releaseCrate;
        releaseCrate = null;
        if (crate != null) touchCrate(world, player, crate);
        if (isRemoved() || validOwner(world) != player) return;
        DecoySignal.world(world, position(), DecoySignal.Kind.RELEASE, player, isGold());
        var owned = new ArrayList<Rac1Decoy>();
        for (var entity : world.getAllEntities()) {
            if (entity instanceof Rac1Decoy decoy && decoy.committed && !decoy.isRemoved()
                    && decoy.phase().ordinal() < Phase.DEFLATE.ordinal() && owner.equals(decoy.owner)) owned.add(decoy);
        }
        owned.sort(Comparator.comparingLong((Rac1Decoy decoy) -> decoy.admittedAt).thenComparingInt(Entity::getId));
        for (int i = 0; i < owned.size() - DecoyRules.CAP; i++) owned.get(i).deflate(true);
    }

    private ServerPlayer validOwner(ServerLevel world) {
        var player = owner == null ? null : world.getServer().getPlayerList().getPlayer(owner);
        return player != null && player.getId() == ownerEntityId && player.level() == world
                && player.isAlive() && !player.isRemoved()
                && !player.hasDisconnected()
                && !player.isSpectator() ? player : null;
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel world) || isRemoved()) return;
        var player = validOwner(world);
        if (!committed || player == null || !withinLoadedWorld(world, getBoundingBox())) {
            discard();
            return;
        }
        if (isDeadOrDying()) {
            finish(world, DecoySignal.Kind.BURST);
            return;
        }
        if (phase() == Phase.INFLATED && world.getGameTime() - admittedAt >= DecoyRules.SAFETY_LIFETIME)
            deflate(false);
        switch (phase()) {
            case FLIGHT -> fly(world, player);
            case WALL -> { if (phaseAge() >= DecoyRules.WALL_TICKS) deflate(false); }
            case INFLATED -> stand(world, player);
            case DEFLATE -> { if (phaseAge() >= DecoyRules.DEFLATE_TICKS) enter(Phase.SHRINK); }
            case SHRINK -> { if (phaseAge() >= 38) discard(); }
        }
    }

    private void fly(ServerLevel world, ServerPlayer player) {
        if (++flightTicks > DecoyRules.FLIGHT_LIMIT) {
            discard();
            return;
        }
        var velocity = getDeltaMovement().add(0, -DecoyRules.GRAVITY, 0);
        if (!withinLoadedWorld(world, getBoundingBox().expandTowards(velocity))) {
            discard();
            return;
        }
        var from = position();
        var contact = crateTouched ? null : DecoyCrateContact.take(world, this, getBoundingBox(), velocity);
        move(MoverType.SELF, velocity);
        if (touchesFluid(world, from, position())) {
            finish(world, DecoySignal.Kind.POP);
            return;
        }
        if (contact != null) {
            var at = position();
            touchCrate(world, player, contact);
            if (isRemoved() || phase() != Phase.FLIGHT || validOwner(world) != player || !position().equals(at)) return;
        }
        if (verticalCollisionBelow && Math.abs(velocity.y) < .07) {
            var standing = getType().getDimensions().makeBoundingBox(position());
            if (!withinLoadedWorld(world, standing) || !world.noCollision(this, standing)) {
                enter(Phase.WALL);
            } else {
                enter(Phase.INFLATED);
                retarget(world, player);
            }
            setDeltaMovement(Vec3.ZERO);
        } else if (horizontalCollision || verticalCollision) {
            var moved = position().subtract(from);
            setDeltaMovement(DecoyRules.bounce(velocity, Math.abs(moved.x - velocity.x) > 1e-6,
                    verticalCollision, Math.abs(moved.z - velocity.z) > 1e-6));
            if (world.getGameTime() - lastBounce >= DecoyRules.CAST_LOCK) {
                lastBounce = world.getGameTime();
                DecoySignal.world(world, position(), DecoySignal.Kind.BOUNCE, null, isGold());
            }
        } else setDeltaMovement(velocity);
        hasImpulse = true;
    }

    private void touchCrate(ServerLevel world, ServerPlayer player, DecoyCrateContact contact) {
        if (!committed || crateTouched) return;
        crateTouched = true; // One accepted throw can attempt only its first genuine crate contact.
        var expectedPhase = phase();
        var expectedPosition = position();
        var expectedMotion = getDeltaMovement();
        contact.crate().commit(player, RangedCrateHits.Fuse.SHORT,
                () -> !isRemoved() && validOwner(world) == player && phase() == expectedPhase
                        && position().equals(expectedPosition) && getDeltaMovement().equals(expectedMotion)
                        && contact.stillVisible(world, this));
    }

    private void stand(ServerLevel world, ServerPlayer player) {
        if (touchesFluid(world, position(), position())) {
            finish(world, DecoySignal.Kind.POP);
            return;
        }
        AABB below = getBoundingBox().move(0, -.05, 0);
        if (!withinLoadedWorld(world, below)) {
            discard();
            return;
        }
        if (world.noCollision(this, below)) {
            enter(Phase.FLIGHT);
            releaseTargets();
            flightTicks = 0;
        } else if ((phaseAge() + getId()) % 4 == 0) {
            retarget(world, player);
        }
    }

    private void retarget(ServerLevel world, ServerPlayer player) {
        double radius = DecoyRules.LURE_RADIUS;
        // Iterate a snapshot because target listeners may remove either participant.
        for (var id : new ArrayList<>(redirected)) {
            if (!(world.getEntity(id) instanceof Mob mob) || mob.getTarget() != this) {
                redirected.remove(id);
                continue;
            }
            if (eligibleTarget(world, player, mob, radius)) continue;
            mob.setTarget(null);
            if (mob.getTarget() != this) redirected.remove(id);
        }
        for (var mob : world.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(radius),
                candidate -> DecoyRules.responder(candidate.getType()))) {
            if (isRemoved() || phase() != Phase.INFLATED || validOwner(world) != player) return;
            var previous = mob.getTarget();
            boolean ownerTarget = previous == null || previous == player;
            boolean nearer = previous instanceof Rac1Decoy other && other != this && owner.equals(other.owner)
                    && (distanceToSqr(mob) < other.distanceToSqr(mob) || !other.isAlive());
            if (!(ownerTarget || nearer) || !eligibleTarget(world, player, mob, radius)) continue;
            // Dispatches NeoForge's target event; a veto or substituted target stays authoritative.
            mob.setTarget(this);
            if (mob.getTarget() == this) {
                if (isRemoved() || phase() != Phase.INFLATED) mob.setTarget(null);
                else redirected.add(mob.getUUID());
            }
        }
    }

    private boolean eligibleTarget(ServerLevel world, ServerPlayer player, Mob mob, double radius) {
        return mob.isAlive() && !mob.isNoAi() && !mob.isAlliedTo(this) && !mob.isAlliedTo(player)
                && mob.canAttackType(getType()) && mob.canAttack(this)
                && mob.isWithinRestriction(blockPosition()) && distanceToSqr(mob) < radius * radius
                && withinLoadedWorld(world, new AABB(mob.getEyePosition(), getEyePosition()))
                && mob.getSensing().hasLineOfSight(this);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel world) || !committed || deliveringHit
                || phase() != Phase.INFLATED || !(source.getEntity() instanceof Mob mob)
                || source.getDirectEntity() != mob || mob.getTarget() != this || !DecoyRules.responder(mob.getType())
                || !(amount > 0) || !Float.isFinite(amount)) return false;
        var player = validOwner(world);
        if (player == null || mob.isAlliedTo(player) || mob.isAlliedTo(this)) return false;
        if (mob.getUUID().equals(lastAttacker) && world.getGameTime() - lastHit < 10) return false;
        deliveringHit = true;
        try {
            if (!super.hurt(source, amount)) return false;
            lastAttacker = mob.getUUID();
            lastHit = world.getGameTime();
            if (!isRemoved()) DecoySignal.world(world, position(), DecoySignal.Kind.HIT, null, isGold());
            return true;
        } finally {
            deliveringHit = false;
        }
    }

    private void deflate(boolean displaced) {
        entityData.set(SHRINKS_INFLATED, displaced && (phase() == Phase.INFLATED || phase() == Phase.WALL));
        setDeltaMovement(Vec3.ZERO);
        enter(displaced ? Phase.SHRINK : Phase.DEFLATE);
        releaseTargets();
    }

    private void finish(ServerLevel world, DecoySignal.Kind kind) {
        if (finished) return;
        finished = true;
        var point = position();
        try {
            var player = validOwner(world);
            if (isGold() && kind == DecoySignal.Kind.BURST && player != null) {
                Rac1ActorBurst.hurt(world, this, player, point.add(0, .35, 0), 3, 15,
                        () -> !isRemoved() && validOwner(world) == player && position().equals(point));
            }
            if (!isRemoved()) DecoySignal.world(world, point, kind, isGold() ? player : null, isGold());
        } finally {
            discard();
        }
    }

    private void releaseTargets() {
        if (!(level() instanceof ServerLevel world) || redirected.isEmpty()) return;
        var ids = new ArrayList<>(redirected);
        redirected.clear();
        for (var id : ids) {
            if (world.getEntity(id) instanceof Mob mob && mob.getTarget() == this) mob.setTarget(null);
        }
    }

    @Override public void remove(RemovalReason reason) {
        super.remove(reason);
        releaseTargets();
    }

    boolean withinLoadedWorld(ServerLevel world, AABB bounds) {
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        return !world.isOutsideBuildHeight(min) && !world.isOutsideBuildHeight(max)
                && world.getWorldBorder().isWithinBounds(min) && world.getWorldBorder().isWithinBounds(max)
                && world.hasChunksAt(min, max);
    }

    private boolean touchesFluid(ServerLevel world, Vec3 from, Vec3 to) {
        if (!world.getFluidState(blockPosition()).isEmpty() || isInWater() || isInLava()) return true;
        if (from.equals(to)) return false;
        var hit = world.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        return hit.getType() != HitResult.Type.MISS && !world.getFluidState(hit.getBlockPos()).isEmpty();
    }

    @Override public void travel(Vec3 movement) {} // movement is owned entirely by the deployment clock
    @Override public boolean isPickable() { return phase() == Phase.INFLATED && super.isPickable(); }
    @Override public boolean canBeSeenAsEnemy() { return phase() == Phase.INFLATED && super.canBeSeenAsEnemy(); }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isPushedByFluid() { return false; }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public boolean causeFallDamage(float distance, float multiplier, DamageSource source) { return false; }
    @Override protected boolean shouldDropLoot() { return false; }
    @Override public boolean shouldDropExperience() { return false; }
    @Override protected MovementEmission getMovementEmission() { return MovementEmission.NONE; }
}
