package com.github.giannigr.racmc.gameplay.weapons.mine;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveAction.Kind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** Class 74: thrown, then armed and resting or seeking. All transitions are owned by the server. */
public final class MineGloveMine extends Projectile {
    public enum Phase { FLIGHT, ARMED, SEEKING, WATER, TERMINAL }

    static final int AIR_TICKS = 40;
    static final int SEEK_TICKS = 200;
    static final double BLAST_RANGE = 2;
    private static final double CONTACT_RANGE = 1.5;
    private static final double SEEK_RANGE = 4;
    private static final double PUSH_RANGE = .75;
    private static final float BLAST_DAMAGE = 22.5f; // 3 original units × 5 × 1.5
    private static final EntityDataAccessor<Byte> PHASE = SynchedEntityData.defineId(
            MineGloveMine.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Long> PHASE_START = SynchedEntityData.defineId(
            MineGloveMine.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> GOLD = SynchedEntityData.defineId(
            MineGloveMine.class, EntityDataSerializers.BOOLEAN);
    private UUID ownerId;
    private UUID targetId;
    private int airTicks;
    private int seekTicks;
    private double seekSpeed;

    public MineGloveMine(EntityType<? extends MineGloveMine> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(PHASE, (byte) Phase.FLIGHT.ordinal());
        data.define(PHASE_START, 0L);
        data.define(GOLD, false);
    }

    public Phase phase() { return Phase.values()[entityData.get(PHASE)]; }
    public boolean isGold() { return entityData.get(GOLD); }
    double blastRange() { return isGold() ? 3 : BLAST_RANGE; }
    double seekRange() { return isGold() ? 8 : SEEK_RANGE; }
    public long phaseAge() { return Math.max(0, level().getGameTime() - entityData.get(PHASE_START)); }
    private void phase(Phase next) {
        entityData.set(PHASE, (byte) next.ordinal());
        entityData.set(PHASE_START, level().getGameTime());
    }

    @Override public boolean isPickable() { return phase() == Phase.ARMED || phase() == Phase.SEEKING; }
    @Override public boolean isPushedByFluid() { return false; }

    @Override public void remove(RemovalReason reason) {
        if (level() instanceof ServerLevel level && ownerId != null
                && (reason.shouldDestroy() || reason == RemovalReason.CHANGED_DIMENSION))
            MineGloveRoster.get(level).remove(ownerId, getUUID());
        super.remove(reason);
    }

    void prepare(ServerPlayer owner, MineGloveCast cast, boolean gold) {
        if (getOwner() != null || ownerId != null) throw new IllegalStateException("Mine was already prepared");
        setOwner(owner);
        setPos(cast.origin());
        setDeltaMovement(cast.velocity());
        entityData.set(GOLD, gold);
    }

    void commit(ServerLevel level, ServerPlayer owner) {
        ownerId = owner.getUUID();
        phase(Phase.FLIGHT);
        UUID oldest = MineGloveRoster.get(level).add(ownerId, getUUID());
        if (oldest != null && level.getEntity(oldest) instanceof MineGloveMine mine) mine.retire(level);
        MineGloveHeld.cast(owner);
        MineGloveAction.near(level, Kind.RELEASE, ownerId, position(), getUUID(),
                BombGlovePose.palm(owner).equals(position()), isGold());
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        if (phase() == Phase.TERMINAL || ownerId == null) {
            discard();
            return;
        }
        if (!MineGloveRoster.get(level).contains(ownerId, getUUID())) {
            retire(level);
            return;
        }
        switch (phase()) {
            case FLIGHT -> fly(level);
            case ARMED -> armed(level);
            case SEEKING -> seek(level);
            case WATER -> finish(level, Kind.WATER_BURST, null, null);
            case TERMINAL -> throw new IllegalStateException("Terminal mine tick");
        }
    }

    private void fly(ServerLevel level) {
        Vec3 from = position();
        Vec3 velocity = getDeltaMovement();
        Vec3 to = from.add(velocity);
        if (!MineGloveCast.loaded(level, MineGloveCast.sweptBounds(from, to))) {
            retire(level);
            return;
        }
        var solid = clip(level, from, to, ClipContext.Fluid.NONE);
        var fluid = clip(level, from, to, ClipContext.Fluid.WATER);
        boolean wet = level.getFluidState(blockPosition()).is(FluidTags.WATER)
                || fluid instanceof BlockHitResult water && !miss(water)
                && level.getFluidState(water.getBlockPos()).is(FluidTags.WATER)
                && (miss(solid) || from.distanceToSqr(fluid.getLocation()) < from.distanceToSqr(solid.getLocation()));
        Vec3 stop = wet ? (miss(fluid) || fluid instanceof TriangleRays.MeshHit ? from : fluid.getLocation())
                : solid.getLocation();
        var target = ProjectileUtil.getEntityHitResult(level, this, from, stop,
                MineGloveCast.sweptBounds(from, stop).inflate(.3), this::flightCandidate, .15f);
        var entityCrate = RangedCrateHits.capture(level, target);
        var blockCrate = RangedCrateHits.capture(level, solid);
        if (target != null && !EventHooks.onProjectileImpact(this, target)) {
            boolean unchanged = from.equals(position()) && velocity.equals(getDeltaMovement());
            setPos(target.getLocation());
            if (target.getEntity() instanceof MineGloveMine) {
                var reverse = velocity.scale(-.4);
                setPos(position().add(reverse.normalize().scale(.025)));
                setDeltaMovement(reverse);
            } else {
                finish(level, Kind.BLAST, target.getEntity(), null, unchanged ? entityCrate : null);
            }
        } else if (wet) {
            setPos(stop.add(0, -.02, 0));
            setDeltaMovement(new Vec3(0, -1.5 / 20, 0));
            phase(Phase.WATER);
            emit(level, Kind.WATER_ENTRY);
        } else if (!miss(solid)) {
            var block = solid instanceof BlockHitResult hit ? hit : null;
            if (block != null && EventHooks.onProjectileImpact(this, block)) {
                retire(level);
                return;
            }
            var normal = TriangleRays.normal(solid);
            boolean unchanged = from.equals(position()) && velocity.equals(getDeltaMovement());
            setPos(stop.add(normal.scale(.025)));
            if (blockCrate != null || velocity.y < -.49 || normal.y <= 0) {
                finish(level, Kind.BLAST, null, block == null ? null : block.getBlockPos(),
                        unchanged ? blockCrate : null);
            } else {
                Vec3 bounced = new Vec3(.6 * velocity.x, -.3 * velocity.y, .6 * velocity.z);
                if (bounced.lengthSqr() <= .025 * .025) {
                    setDeltaMovement(Vec3.ZERO);
                    phase(Phase.ARMED);
                } else {
                    setDeltaMovement(bounced.add(0, -MineGloveCast.GRAVITY, 0));
                }
            }
        } else {
            setPos(to);
            setDeltaMovement(velocity.add(0, -MineGloveCast.GRAVITY, 0));
        }
        if (phase() == Phase.FLIGHT && ++airTicks >= AIR_TICKS) finish(level, Kind.BLAST, null, null);
    }

    private void armed(ServerLevel level) {
        if (!supported(level)) {
            releaseFromGround();
            return;
        }
        var owner = activeOwner(level);
        if (owner == null) return;
        if (owner.position().distanceToSqr(position()) < PUSH_RANGE * PUSH_RANGE) {
            var offset = position().subtract(owner.position()).multiply(1, 0, 1).normalize().scale(.12);
            if (offset.lengthSqr() > 0) step(level, offset);
            return;
        }
        double seekRange = seekRange();
        var area = getBoundingBox().inflate(seekRange + 1, 2, seekRange + 1);
        var targets = level.getEntities(this, area, e -> proximityCandidate(level, owner, e));
        targets.sort(Comparator.comparingDouble(this::horizontalDistanceSqr).thenComparingInt(Entity::getId));
        for (var target : targets) {
            if (position().distanceToSqr(nearest(target.getBoundingBox())) < CONTACT_RANGE * CONTACT_RANGE) {
                finish(level, Kind.BLAST, null, null);
                return;
            }
        }
        for (var target : targets) {
            if (!(target instanceof LivingEntity) || Math.abs(target.getY() - getY()) >= 2) continue;
            double radius = seekRange + target.getBbWidth() / 16;
            if (horizontalDistanceSqr(target) >= radius * radius) continue;
            targetId = target.getUUID();
            seekTicks = 0;
            seekSpeed = 0;
            phase(Phase.SEEKING);
            emit(level, Kind.SEEK);
            return;
        }
    }

    private void seek(ServerLevel level) {
        var owner = activeOwner(level);
        var target = targetId == null ? null : level.getEntity(targetId);
        if (owner == null || !(target instanceof LivingEntity) || !proximityCandidate(level, owner, target)) {
            releaseFromGround();
            return;
        }
        if (++seekTicks >= SEEK_TICKS || owner.distanceToSqr(this) < PUSH_RANGE * PUSH_RANGE
                || nearest(target.getBoundingBox()).distanceToSqr(position()) <= .35 * .35) {
            finish(level, Kind.BLAST, null, null);
            return;
        }
        var course = target.position().subtract(position()).multiply(1, 0, 1).normalize();
        seekSpeed = Math.min(4d / 20, seekSpeed + 15d / 400);
        var from = position().add(0, .30, 0);
        var next = from.add(course.scale(seekSpeed));
        if (!MineGloveCast.loaded(level, MineGloveCast.sweptBounds(from, next))) return;
        if (LevelTriangleMeshes.get(level).isPresent()) {
            next = clip(level, from, next, ClipContext.Fluid.NONE).getLocation();
        }
        var contact = ProjectileUtil.getEntityHitResult(level, this, from, next,
                MineGloveCast.sweptBounds(from, next).inflate(.35), e -> proximityCandidate(level, owner, e), .35f);
        var crate = RangedCrateHits.capture(level, contact);
        if (contact != null && !EventHooks.onProjectileImpact(this, contact)) {
            finish(level, Kind.BLAST, contact.getEntity(), null, crate);
        } else {
            step(level, course.scale(seekSpeed));
            if (!supported(level)) releaseFromGround();
        }
    }

    private void step(ServerLevel level, Vec3 offset) {
        Vec3 at = position().add(offset);
        Vec3 top = at.add(0, .26, 0);
        Vec3 bottom = at.add(0, -.20, 0);
        if (!MineGloveCast.loaded(level, MineGloveCast.sweptBounds(top, bottom))) return;
        if (!miss(clip(level, position().add(0, .26, 0), top, ClipContext.Fluid.NONE))) return;
        var ground = clip(level, top, bottom, ClipContext.Fluid.NONE);
        setPos(miss(ground) ? at : ground.getLocation().add(0, .025, 0));
        setYRot((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)));
    }

    private boolean supported(ServerLevel level) {
        var low = position().add(0, -.12, 0);
        return MineGloveCast.loaded(level, new AABB(position(), low))
                && !miss(clip(level, position(), low, ClipContext.Fluid.NONE));
    }

    private void releaseFromGround() {
        phase(Phase.FLIGHT);
        airTicks = 0;
        targetId = null;
        setDeltaMovement(new Vec3(0, -MineGloveCast.GRAVITY, 0));
    }

    private ServerPlayer activeOwner(ServerLevel level) {
        var owner = ownerId == null ? null : level.getServer().getPlayerList().getPlayer(ownerId);
        return owner != null && owner.level() == level && owner.isAlive() && !owner.hasDisconnected()
                && !owner.isSpectator() ? owner : null;
    }

    private boolean flightCandidate(Entity entity) {
        return entity instanceof MineGloveMine other && !other.isRemoved() && other.phase() != Phase.TERMINAL
                || crate(entity) || entity instanceof LivingEntity living && mayHit(living, activeOwner((ServerLevel) level()));
    }

    private static boolean mayHit(LivingEntity target, ServerPlayer owner) {
        if (owner == null || target == owner || !target.isAlive() || target.isSpectator()
                || owner.isAlliedTo(target) || target.isAlliedTo(owner)) return false;
        return !(target instanceof Player player) || owner.getServer().isPvpAllowed() && owner.canHarmPlayer(player);
    }

    private static boolean crate(Entity entity) {
        return entity instanceof FallingBlockEntity carrier && !carrier.isRemoved()
                && RangedCrateHits.eligible(carrier.getBlockState());
    }

    private boolean proximityCandidate(ServerLevel level, ServerPlayer owner, Entity target) {
        return (crate(target) || target instanceof LivingEntity living && mayHit(living, owner))
                && visible(level, nearest(target.getBoundingBox()), null);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel level) || !isPickable() || !(amount > 0)
                || source.getDirectEntity() instanceof MineGloveMine || isInvulnerableTo(source)) return false;
        var owner = activeOwner(level);
        if (source.getEntity() instanceof Player attacker && attacker != owner
                && !mayHit(attacker, owner)) return false;
        finish(level, Kind.BLAST, null, null);
        return true;
    }

    private void retire(ServerLevel level) { finish(level, Kind.RETIRE, null, null); }

    private void finish(ServerLevel level, Kind kind, Entity direct, BlockPos block) {
        finish(level, kind, direct, block, null);
    }

    private void finish(ServerLevel level, Kind kind, Entity direct, BlockPos block,
                        @org.jetbrains.annotations.Nullable RangedCrateHits.Contact directCrate) {
        if (phase() == Phase.TERMINAL || isRemoved() || ownerId == null) return;
        phase(Phase.TERMINAL); // no duplicate contact even when native damage/protection callbacks re-enter
        MineGloveRoster.get(level).remove(ownerId, getUUID());
        try {
            Kind presentation = kind;
            if (kind == Kind.BLAST) {
                var below = position().add(0, -2, 0);
                if (MineGloveCast.loaded(level, new AABB(position(), below))
                        && miss(clip(level, position(), below, ClipContext.Fluid.NONE))) presentation = Kind.AIR_BLAST;
                blast(level, direct, block, directCrate);
            }
            emit(level, presentation);
        } finally {
            discard();
        }
    }

    private record GroundCrate(BlockPos pos, RangedCrateHits.Contact contact) {}

    private void blast(ServerLevel level, Entity direct, BlockPos block,
                       @org.jetbrains.annotations.Nullable RangedCrateHits.Contact directCrate) {
        var owner = activeOwner(level);
        if (owner == null) return;
        var origin = position();
        var area = new AABB(origin, origin).inflate(blastRange());
        var wall = MineGloveCast.loaded(level, area) ? Rac1ExplosiveHits.captureBlast(level,
                damageSources().explosion(this, owner), origin, origin.add(0, .12, 0), blastRange()) : null;
        var targets = level.getEntities(this, area, e -> (e == direct || inBlast(e.getBoundingBox()))
                && (crate(e) || e instanceof LivingEntity living && mayHit(living, owner))
                && (e == direct || visible(level, nearest(e.getBoundingBox()), null)));
        targets.sort(Comparator.comparingInt(Entity::getId));
        var carriers = new java.util.IdentityHashMap<Entity, RangedCrateHits.Contact>();
        for (var target : targets) {
            if (target instanceof FallingBlockEntity carrier) {
                carriers.put(carrier, carrier == direct ? directCrate : RangedCrateHits.capture(level, carrier));
            }
        }
        var crates = new ArrayList<GroundCrate>();
        var motion = getDeltaMovement();
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            var contact = pos.equals(block) ? directCrate : RangedCrateHits.capture(level, pos);
            if (contact != null && (pos.equals(block) || inBlast(new AABB(pos)))
                    && visible(level, Vec3.atCenterOf(pos), pos)) {
                crates.add(new GroundCrate(pos.immutable(), contact));
            }
        }
        java.util.function.BooleanSupplier current = () -> !isRemoved() && activeOwner(level) == owner
                && origin.equals(position()) && motion.equals(getDeltaMovement());
        for (var e : targets) {
            if (isRemoved() || activeOwner(level) != owner) return;
            if (e.isRemoved() || e.level() != level || e != direct
                    && (!inBlast(e.getBoundingBox()) || !visible(level, nearest(e.getBoundingBox()), null))) continue;
            if (e instanceof LivingEntity living && mayHit(living, owner)) {
                DamageSource source = e == direct ? damageSources().thrown(this, owner) : damageSources().explosion(this, owner);
                if (living.hurt(source, BLAST_DAMAGE)) {
                    var push = living.position().subtract(position()).multiply(1, 0, 1).normalize().scale(.25);
                    living.push(push.x, .25, push.z);
                    living.hurtMarked = true;
                }
            } else {
                var contact = carriers.get(e);
                if (contact != null) contact.commit(owner, RangedCrateHits.Fuse.SHORT,
                        () -> current.getAsBoolean() && (e == direct || inBlast(e.getBoundingBox()))
                                && visible(level, nearest(e.getBoundingBox()), null));
            }
        }
        for (var crate : crates) {
            if (!current.getAsBoolean()) return;
            crate.contact().commit(owner, RangedCrateHits.Fuse.SHORT,
                    () -> current.getAsBoolean() && visible(level, Vec3.atCenterOf(crate.pos()), crate.pos()));
        }
        if (wall != null) wall.commit(() -> current.getAsBoolean() && MineGloveCast.loaded(level, area));
    }

    private void emit(ServerLevel level, Kind kind) {
        MineGloveAction.near(level, kind, getUUID(), position(), null, false, isGold());
    }

    private boolean inBlast(AABB box) {
        double radius = blastRange();
        return nearest(box).distanceToSqr(position()) <= radius * radius;
    }
    private double horizontalDistanceSqr(Entity entity) { return entity.position().subtract(position()).horizontalDistanceSqr(); }
    private Vec3 nearest(AABB box) {
        return new Vec3(Mth.clamp(getX(), box.minX, box.maxX), Mth.clamp(getY(), box.minY, box.maxY),
                Mth.clamp(getZ(), box.minZ, box.maxZ));
    }

    private boolean visible(ServerLevel level, Vec3 target, BlockPos allowed) {
        var from = position().add(0, .12, 0);
        if (!MineGloveCast.loaded(level, new AABB(from, target))) return false;
        var hit = clip(level, from, target, ClipContext.Fluid.NONE);
        return miss(hit) || TriangleRays.hitsBlock(hit, allowed);
    }

    private HitResult clip(ServerLevel level, Vec3 from, Vec3 to, ClipContext.Fluid fluids) {
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, fluids, this));
    }

    private static boolean miss(HitResult result) { return result.getType() == HitResult.Type.MISS; }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (ownerId != null) tag.putUUID("MineOwner", ownerId);
        if (targetId != null) tag.putUUID("MineTarget", targetId);
        tag.putInt("MinePhase", phase().ordinal());
        tag.putLong("MinePhaseStart", entityData.get(PHASE_START));
        tag.putInt("AirTicks", airTicks);
        tag.putInt("SeekTicks", seekTicks);
        tag.putDouble("SeekSpeed", seekSpeed);
        tag.putBoolean("Gold", isGold());
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ownerId = tag.hasUUID("MineOwner") ? tag.getUUID("MineOwner") : null;
        entityData.set(GOLD, tag.getBoolean("Gold"));
        targetId = tag.hasUUID("MineTarget") ? tag.getUUID("MineTarget") : null;
        int state = tag.getInt("MinePhase");
        phase(state >= 0 && state < Phase.values().length ? Phase.values()[state] : Phase.TERMINAL);
        entityData.set(PHASE_START, Mth.clamp(tag.getLong("MinePhaseStart"), 0, level().getGameTime()));
        airTicks = Mth.clamp(tag.getInt("AirTicks"), 0, AIR_TICKS);
        seekTicks = Mth.clamp(tag.getInt("SeekTicks"), 0, SEEK_TICKS);
        double speed = tag.getDouble("SeekSpeed");
        seekSpeed = Double.isFinite(speed) ? Mth.clamp(speed, 0, .2) : 0;
    }
}
