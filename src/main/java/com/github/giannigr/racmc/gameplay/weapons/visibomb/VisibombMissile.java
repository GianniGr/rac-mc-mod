package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Kind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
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
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

/** Ephemeral tracked projectile. Only the server moves, steers and resolves contact. */
public final class VisibombMissile extends Projectile {
    private static final EntityDataAccessor<Boolean> COMMITTED = SynchedEntityData.defineId(
            VisibombMissile.class, EntityDataSerializers.BOOLEAN);
    private VisibombServer.Flight flight;
    private VisibombMotion.Flight motion;
    private int age;
    private boolean terminal;
    private Vec3 trackedPosition;
    private float trackedYaw, trackedPitch;

    public VisibombMissile(EntityType<? extends VisibombMissile> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(COMMITTED, false);
    }

    public boolean committed() { return entityData.get(COMMITTED); }

    void commitPresentation() { entityData.set(COMMITTED, true); }

    @Override public boolean isPushedByFluid() { return false; }

    void prepare(VisibombServer.Flight flight, Vec3 point) {
        this.flight = flight;
        var owner = flight.owner;
        setOwner(owner);
        motion = VisibombMotion.Flight.launch(owner.getYRot(), owner.getXRot());
        moveTo(point.x, point.y, point.z, motion.yaw(), motion.pitch());
        setNoGravity(true);
    }

    VisibombServer.Flight flight() { return flight; }

    boolean armed() { return age >= VisibombMotion.REARM_TICKS; }

    boolean inTickingChunk() {
        return level() instanceof ServerLevel server && server.isPositionEntityTicking(blockPosition());
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide() && trackedPosition != null) {
            setPos(trackedPosition);
            setYRot(trackedYaw);
            setXRot(trackedPitch);
            trackedPosition = null;
        }
        if (!(level() instanceof ServerLevel server) || isRemoved()) return;
        if (flight == null || !flight.active()) {
            discard();
            return;
        }
        if (terminal) return;
        if (++age >= VisibombMotion.FLIGHT_TICKS
                || server.getGameTime() - flight.lastInput > VisibombMotion.LEASE_TICKS) {
            VisibombServer.end(flight);
            return;
        }
        var control = flight.input;
        flight.input = null;
        if (flight.detonate) {
            blast(server, position(), null);
            return;
        }
        motion = motion.advance(age, control == null ? 0 : control.yawDelta(), control == null ? 0 : control.pitchDelta(),
                control != null && control.has(VisibombNetwork.BOOST));
        Vec3 from = position();
        Vec3 to = from.add(motion.direction().scale(motion.speed()));
        if (to.distanceToSqr(flight.anchor) > VisibombMotion.RANGE * VisibombMotion.RANGE
                || !loaded(server, new AABB(from, to).inflate(.5))
                || !server.isPositionEntityTicking(BlockPos.containing(to))) {
            VisibombServer.end(flight);
            return;
        }

        setYRot(motion.yaw());
        setXRot(motion.pitch());
        var solid = clip(server, from, to, this);
        var stop = solid.getType() == HitResult.Type.MISS ? to : solid.getLocation();
        var entity = traceEntity(server, from, stop);
        if (entity != null) {
            var target = entity.getEntity();
            var before = target.getBoundingBox();
            var crate = RangedCrateHits.capture(server, entity);
            if (target == flight.owner || EventHooks.onProjectileImpact(this, entity) || !flight.active()
                    || !position().equals(from) || !loaded(server, new AABB(from, stop).inflate(.5))
                    || !before.equals(target.getBoundingBox()) || !candidate(target)) {
                VisibombServer.end(flight);
            } else {
                blast(server, entity.getLocation(), entity, crate,
                        () -> stillDirect(server, from, to, entity));
            }
        } else if (solid instanceof TriangleRays.MeshHit mesh) {
            blast(server, stop.add(mesh.triangle().normal().scale(.02)), null);
        } else if (solid instanceof BlockHitResult block && !TriangleRays.misses(block)) {
            var state = server.getBlockState(block.getBlockPos());
            var crate = RangedCrateHits.capture(server, block);
            if (EventHooks.onProjectileImpact(this, block) || !flight.active()
                    || !position().equals(from) || !loaded(server, new AABB(from, stop).inflate(.5))
                    || state != server.getBlockState(block.getBlockPos())) {
                VisibombServer.end(flight);
            } else {
                var normal = block.getDirection().getNormal();
                blast(server, stop.add(.02 * normal.getX(), .02 * normal.getY(), .02 * normal.getZ()), block, crate,
                        () -> stillDirect(server, from, to, block));
            }
        } else {
            setPos(to);
            if (age % 2 == 0) VisibombNetwork.owner(flight.owner, server, this, Kind.VIEW);
        }
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        if (!level().isClientSide()) {
            super.lerpTo(x, y, z, yaw, pitch, steps);
            return;
        }
        trackedPosition = new Vec3(x, y, z);
        trackedYaw = yaw;
        trackedPitch = pitch;
    }

    private boolean candidate(Entity entity) {
        if (entity.isRemoved() || entity.level() != level()) return false;
        if (entity == flight.owner) return age >= VisibombMotion.OWNER_COLLISION_TICK;
        if (entity instanceof FallingBlockEntity crate) return RangedCrateHits.eligible(crate.getBlockState());
        return entity instanceof LivingEntity living && canHitEntity(entity) && mayHurt(living);
    }

    private EntityHitResult traceEntity(ServerLevel level, Vec3 from, Vec3 stop) {
        return ProjectileUtil.getEntityHitResult(level, this, from, stop, new AABB(from, stop).inflate(.5),
                this::candidate, .12F);
    }

    private boolean stillDirect(ServerLevel level, Vec3 from, Vec3 to, HitResult original) {
        if (!loaded(level, new AABB(from, to).inflate(.5))) return false;
        var solid = clip(level, from, to, this);
        var stop = solid.getType() == HitResult.Type.MISS ? to : solid.getLocation();
        var entity = traceEntity(level, from, stop);
        return RangedCrateHits.sameHit(original, entity == null ? solid : entity);
    }

    private boolean mayHurt(LivingEntity target) {
        var owner = flight.owner;
        if (!target.isAlive() || target.isRemoved() || target.isSpectator() || target == owner
                || target.level() != level() || owner.isAlliedTo(target) || target.isAlliedTo(owner)) return false;
        return !(target instanceof Player other)
                || owner.serverLevel().getServer().isPvpAllowed() && owner.canHarmPlayer(other);
    }

    private void blast(ServerLevel level, Vec3 point, @Nullable HitResult contact) {
        blast(level, point, contact, null, () -> true);
    }

    private void blast(ServerLevel level, Vec3 point, @Nullable HitResult contact,
                       @Nullable RangedCrateHits.Contact directCrate, BooleanSupplier currentDirect) {
        if (!flight.active() || terminal) return;
        terminal = true;
        setPos(point);
        flight.closeView();
        try {
            var bounds = new AABB(point, point).inflate(VisibombMotion.BLAST_RADIUS);
            // A partial/unknown blast volume cannot authorize contact beyond a chunk boundary.
            if (loaded(level, bounds)) {
                var wall = Rac1ExplosiveHits.captureBlast(level, damageSources().explosion(this, flight.owner),
                        point, point, VisibombMotion.BLAST_RADIUS);
                deliverBlast(level, point, bounds, contact, directCrate, currentDirect);
                if (wall != null) wall.commit(() -> blastCurrent(level, point, bounds));
            }
            if (flight.active() && position().equals(point)) VisibombNetwork.nearby(flight.owner, level, this, Kind.BLAST, point);
        } finally {
            VisibombServer.end(flight);
        }
    }

    private record GroundCrate(BlockPos position, RangedCrateHits.Contact contact, boolean direct) {}
    private record Contact(Entity entity, boolean direct, @Nullable RangedCrateHits.Contact carrier) {}

    private void deliverBlast(ServerLevel level, Vec3 point, AABB bounds, @Nullable HitResult hit,
                              @Nullable RangedCrateHits.Contact directCrate, BooleanSupplier currentDirect) {
        var entities = level.getEntities(this, bounds, e -> e instanceof LivingEntity || e instanceof FallingBlockEntity);
        entities.sort(Comparator.comparingInt(Entity::getId));
        var contacts = new ArrayList<Contact>();
        for (var entity : entities) {
            boolean direct = hit instanceof EntityHitResult contact && contact.getEntity() == entity;
            if (!eligibleForBlast(level, entity, direct)) continue;
            var captured = entity instanceof FallingBlockEntity carrier
                    ? direct ? directCrate : RangedCrateHits.capture(level, carrier) : null;
            contacts.add(new Contact(entity, direct, captured));
        }
        var crates = new ArrayList<GroundCrate>();
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
            boolean direct = hit instanceof BlockHitResult block && pos.equals(block.getBlockPos());
            var captured = direct ? directCrate : RangedCrateHits.capture(level, pos);
            if (captured != null && inRadius(new AABB(pos)) && visible(level, Vec3.atCenterOf(pos), pos))
                crates.add(new GroundCrate(pos.immutable(), captured, direct));
        }
        for (var contact : contacts) {
            if (!blastCurrent(level, point, bounds)) return;
            var entity = contact.entity();
            if (!eligibleForBlast(level, entity, contact.direct())) continue;
            if (entity instanceof LivingEntity living) {
                living.hurt(damageSources().explosion(this, flight.owner), VisibombMotion.DAMAGE);
            } else if (contact.carrier() != null) {
                contact.carrier().commit(flight.owner, RangedCrateHits.Fuse.IMPACT,
                        () -> blastCurrent(level, point, bounds) && eligibleForBlast(level, entity, contact.direct())
                                && (!contact.direct() || currentDirect.getAsBoolean()));
            }
        }
        for (var crate : crates) {
            if (!blastCurrent(level, point, bounds)) return;
            var pos = crate.position;
            crate.contact().commit(flight.owner, RangedCrateHits.Fuse.IMPACT,
                    () -> blastCurrent(level, point, bounds) && visible(level, Vec3.atCenterOf(pos), pos)
                            && (!crate.direct() || currentDirect.getAsBoolean()));
        }
    }

    private boolean eligibleForBlast(ServerLevel level, Entity entity, boolean direct) {
        if (entity.isRemoved() || entity.level() != level || !inRadius(entity.getBoundingBox())
                || !direct && !visible(level, entity.getBoundingBox().getCenter(), null)) return false;
        if (entity instanceof LivingEntity living) return mayHurt(living);
        return entity instanceof FallingBlockEntity carrier && RangedCrateHits.eligible(carrier.getBlockState());
    }

    private boolean blastCurrent(ServerLevel level, Vec3 point, AABB bounds) {
        return flight.active() && position().equals(point) && loaded(level, bounds);
    }

    private boolean inRadius(AABB box) {
        var nearest = new Vec3(Mth.clamp(getX(), box.minX, box.maxX), Mth.clamp(getY(), box.minY, box.maxY),
                Mth.clamp(getZ(), box.minZ, box.maxZ));
        return nearest.distanceToSqr(position()) <= VisibombMotion.BLAST_RADIUS * VisibombMotion.BLAST_RADIUS;
    }

    private boolean visible(ServerLevel level, Vec3 to, BlockPos allow) {
        var hit = clip(level, position(), to, this);
        return TriangleRays.misses(hit) || TriangleRays.hitsBlock(hit, allow);
    }

    static boolean clearMuzzle(ServerPlayer owner) {
        var level = owner.serverLevel();
        Vec3 eye = owner.getEyePosition();
        Vec3 muzzle = VisibombMotion.muzzle(owner);
        return loaded(level, new AABB(eye, muzzle).inflate(.25))
                && level.isPositionEntityTicking(BlockPos.containing(muzzle))
                && clip(level, eye, muzzle, owner).getType() == HitResult.Type.MISS;
    }

    private static HitResult clip(ServerLevel level, Vec3 from, Vec3 to, Entity source) {
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
    }

    private static boolean loaded(ServerLevel level, AABB area) {
        var lo = BlockPos.containing(area.minX, area.minY, area.minZ);
        var hi = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return level.hasChunksAt(lo, hi) && !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi)
                && level.getWorldBorder().isWithinBounds(lo) && level.getWorldBorder().isWithinBounds(hi);
    }
}
