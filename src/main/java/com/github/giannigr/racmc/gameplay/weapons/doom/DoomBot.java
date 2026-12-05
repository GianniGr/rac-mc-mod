package com.github.giannigr.racmc.gameplay.weapons.doom;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Owner-scoped temporary class-186 agent, using native ground navigation and jumps. */
public final class DoomBot extends PathfinderMob {
    private static final EntityDataAccessor<Byte> SEQUENCE =
            SynchedEntityData.defineId(DoomBot.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> GOLD =
            SynchedEntityData.defineId(DoomBot.class, EntityDataSerializers.BOOLEAN);
    private static final int CONTACT_GRACE = 3;
    private static final int STUCK_LIMIT = 134; // nine failed +500 probes over the retail 4000 patience threshold
    private static final double PROXIMITY = .28;

    private long started = Long.MAX_VALUE;
    private Vec3 progress = Vec3.ZERO;
    private int stuckTicks;
    private boolean landed;
    private boolean spent;
    private boolean detonateOnHit;
    private boolean prepared;

    public DoomBot(EntityType<? extends DoomBot> type, Level level) { super(type, level); }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, .26)
                .add(Attributes.FOLLOW_RANGE, DoomRules.SEARCH_RANGE).add(Attributes.STEP_HEIGHT, 1);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(SEQUENCE, (byte) 3);
        data.define(GOLD, false);
    }

    public int sequence() { return entityData.get(SEQUENCE); }
    public boolean isGold() { return entityData.get(GOLD); }
    public float animationSpeed() {
        int sequence = sequence();
        return isGold() && (sequence == 0 || sequence == 6 || sequence == 7) ? .75f : 1;
    }

    void prepare(boolean gold) {
        if (prepared) throw new IllegalStateException("Doom agent was already prepared");
        prepared = true;
        entityData.set(GOLD, gold);
        if (gold) {
            getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(.52);
            getAttribute(Attributes.STEP_HEIGHT).setBaseValue(1.5);
            getAttribute(Attributes.JUMP_STRENGTH).setBaseValue(.63);
        }
    }

    void committed() {
        started = level().getGameTime();
        progress = position();
    }

    @Override public boolean isPushable() { return false; }
    @Override public boolean canBeLeashed() { return false; }
    @Override protected boolean shouldDropLoot() { return false; }
    @Override public boolean shouldDropExperience() { return false; }

    @Override public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            super.tick();
            return;
        }
        var owner = DoomDeployments.owner(level, this);
        if (owner == null || started == Long.MAX_VALUE || !DoomRules.loaded(level, getBoundingBox().inflate(1))) {
            discard();
            return;
        }
        if (isGold()) grow(level);
        super.tick();
        long age = level.getGameTime() - started;
        if (isRemoved()) return;
        if (detonateOnHit || DoomRules.expired(level.getGameTime(), started, DoomRules.AGENT_LIFE) || isInWater() || isInLava()
                || age >= CONTACT_GRACE && contact(level, owner)) {
            detonate(level, owner);
            return;
        }
        if (onGround() && !landed) {
            landed = true;
            entityData.set(SEQUENCE, (byte) 4);
        } else if (age >= CONTACT_GRACE) {
            entityData.set(SEQUENCE, (byte) (!onGround() ? 3 : getTarget() != null ? 7
                    : getNavigation().isInProgress() ? 6 : 0));
        }
        if (age >= CONTACT_GRACE && age % DoomRules.SEARCH_INTERVAL == 0) drive(level, owner);
    }

    private void grow(ServerLevel level) {
        var scale = getAttribute(Attributes.SCALE);
        double before = scale.getBaseValue();
        if (before >= 2) return;
        // Equivalent to the source lerp across three 60 Hz updates. Grow only into clear native space.
        float next = (float) (before > 1.99 ? 2 : before + (2 - before) * (1 - .95 * .95 * .95));
        var bounds = getType().getDimensions().scale(next).makeBoundingBox(position());
        if (DoomRules.loaded(level, bounds) && level.noCollision(this, bounds)) scale.setBaseValue(next);
    }

    private void drive(ServerLevel level, ServerPlayer owner) {
        var current = getTarget();
        if (current != null && !DoomRules.huntable(owner, current)) {
            setTarget(null);
            getNavigation().stop();
        }
        var proposed = chooseTarget(level, owner);
        if (proposed != getTarget()) setTarget(proposed);
        var focus = getTarget();
        if (focus != null && !DoomRules.huntable(owner, focus)) {
            getNavigation().stop();
            return;
        }
        LivingEntity goal = focus != null ? focus : owner;
        if (focus == null && horizontalDistance(owner) <= 3.2 * 3.2) {
            getNavigation().stop();
            stuckTicks = 0;
            return;
        }
        boolean advancing = getNavigation().isInProgress() && (current == focus && focus != null
                || getNavigation().getTargetPos() != null
                && getNavigation().getTargetPos().distSqr(goal.blockPosition()) <= 2);
        if (!advancing) {
            var path = getNavigation().createPath(goal, 0);
            advancing = path != null && getNavigation().moveTo(path, focus != null ? 1.15 : 1);
        }
        if (!advancing && onGround() && horizontalCollision && Math.abs(goal.getY() - getY()) < 2) {
            // Native jump supplies the short obstacle-hop if a grounded path runs out.
            getMoveControl().setWantedPosition(goal.getX(), goal.getY(), goal.getZ(), 1);
            getJumpControl().jump();
            entityData.set(SEQUENCE, (byte) 2);
        }
        if (progress.distanceToSqr(position()) > .04) {
            progress = position();
            stuckTicks = 0;
        } else if ((stuckTicks += DoomRules.SEARCH_INTERVAL) > STUCK_LIMIT) {
            detonate(level, owner);
        }
    }

    private double horizontalDistance(Entity target) {
        double x = target.getX() - getX(), z = target.getZ() - getZ();
        return x * x + z * z;
    }

    private LivingEntity chooseTarget(ServerLevel level, ServerPlayer owner) {
        double range = DoomRules.SEARCH_RANGE;
        LivingEntity best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (var candidate : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(range),
                target -> DoomRules.huntable(owner, target) && DoomRules.withinLeash(owner.position(), target.position()))) {
            double distance = distanceToSqr(candidate);
            if (distance > range * range) continue;
            Vec3 delta = candidate.getEyePosition().subtract(getEyePosition());
            double score = Math.sqrt(distance) + (delta.y > 3.25 ? 15 : 0)
                    + 2 * (1 - getLookAngle().dot(delta.normalize()));
            if (score > bestScore) continue;
            if (!DoomRules.visible(level, this, getEyePosition(), candidate.getEyePosition(), null)) score += 5;
            if (score < bestScore || score == bestScore && best != null && candidate.getId() < best.getId()) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private boolean contact(ServerLevel level, ServerPlayer owner) {
        var center = getBoundingBox().getCenter();
        var previous = center.add(xo - getX(), yo - getY(), zo - getZ());
        double reach = isGold() ? 2 * PROXIMITY : PROXIMITY;
        double margin = getBbWidth() / 2 + reach;
        var sweep = getBoundingBox().expandTowards(previous.subtract(center)).inflate(reach);
        if (!DoomRules.loaded(level, sweep)) return false;
        for (var target : level.getEntities(this, sweep, entity -> entity instanceof LivingEntity living
                && DoomRules.huntable(owner, living)
                || entity instanceof FallingBlockEntity crate && RangedCrateHits.eligible(crate.getBlockState()))) {
            if (DoomRules.crossesContact(previous, center, target.getBoundingBox(), margin)
                    && DoomRules.visible(level, this, getEyePosition(),
                    DoomRules.nearest(target.getBoundingBox(), getEyePosition()), null)) return true;
        }
        if (!horizontalCollision && !verticalCollisionBelow) return false;
        var area = getBoundingBox().inflate(.075);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            if (RangedCrateHits.eligible(level.getBlockState(pos))
                    && DoomRules.visible(level, this, getEyePosition(), Vec3.atCenterOf(pos), pos)) return true;
        }
        return false;
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel level) || spent || !Float.isFinite(amount) || amount <= 0) return false;
        var owner = DoomDeployments.owner(level, this);
        if (owner == null || source.getEntity() instanceof LivingEntity attacker && !DoomRules.mayDamage(owner, attacker))
            return false;
        if (source.getEntity() == null && !source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) return false;
        boolean accepted = super.hurt(source, Math.min(amount, Math.max(.01f, getHealth() - .01f)));
        if (accepted) detonateOnHit = true;
        return accepted;
    }

    private void detonate(ServerLevel level, ServerPlayer owner) {
        if (spent || DoomDeployments.owner(level, this) != owner) return;
        spent = true; // Seal before damage and protection hooks can reenter.
        var origin = position().add(0, isGold() ? .76 : .38, 0);
        var area = new AABB(origin, origin).inflate(blastRadius());
        if (DoomRules.loaded(level, area)) {
            var targets = level.getEntities(this, area, e -> e instanceof LivingEntity || e instanceof FallingBlockEntity);
            var carriers = new IdentityHashMap<FallingBlockEntity, RangedCrateHits.Contact>();
            for (var target : targets) {
                if (target instanceof FallingBlockEntity carrier && inBlast(level, origin, carrier))
                    carriers.put(carrier, RangedCrateHits.capture(level, carrier));
            }
            var grounded = new ArrayList<GroundContact>();
            for (var cursor : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                    BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
                var crate = RangedCrateHits.capture(level, cursor);
                if (crate != null && inBlast(level, origin, cursor)) {
                    grounded.add(new GroundContact(cursor.immutable(), crate));
                }
            }
            var at = position();
            var explosion = damageSources().explosion(this, owner);
            var wall = Rac1ExplosiveHits.captureBlast(level, explosion, origin, origin, blastRadius());
            for (var target : targets) {
                if (!current(level, owner) || !position().equals(at)) break;
                if (!inBlast(level, origin, target)) continue;
                if (target instanceof LivingEntity living && DoomRules.mayDamage(owner, living)
                        && living.hurt(explosion, DoomRules.BLAST_DAMAGE)) {
                    var direction = living.position().subtract(origin).multiply(1, 0, 1).normalize();
                    living.push(direction.x * .25, .25, direction.z * .25);
                    living.hurtMarked = true;
                } else if (target instanceof FallingBlockEntity carrier && carriers.get(carrier) != null) {
                    carriers.get(carrier).commit(owner, RangedCrateHits.Fuse.SHORT,
                            () -> current(level, owner) && position().equals(at) && inBlast(level, origin, carrier));
                }
            }
            for (var crate : grounded) {
                if (!current(level, owner) || !position().equals(at)) break;
                crate.contact().commit(owner, RangedCrateHits.Fuse.SHORT,
                        () -> current(level, owner) && position().equals(at) && inBlast(level, origin, crate.pos()));
            }
            if (wall != null) wall.commit(() -> current(level, owner) && position().equals(at)
                    && DoomRules.loaded(level, area));
        }
        if (current(level, owner)) DoomCue.send(owner, DoomCue.Kind.BLAST, origin, isGold());
        discard();
    }

    private record GroundContact(BlockPos pos, RangedCrateHits.Contact contact) {}

    double blastRadius() { return isGold() ? 1.5 : DoomRules.BLAST_RADIUS; }

    private boolean inBlast(ServerLevel level, Vec3 origin, Entity target) {
        return !target.isRemoved() && target.level() == level
                && DoomRules.withinBlast(origin, target.getBoundingBox(), blastRadius())
                && DoomRules.visible(level, this, origin, DoomRules.nearest(target.getBoundingBox(), origin), null);
    }

    private boolean inBlast(ServerLevel level, Vec3 origin, BlockPos pos) {
        return DoomRules.withinBlast(origin, new AABB(pos), blastRadius())
                && DoomRules.visible(level, this, origin, Vec3.atCenterOf(pos), pos);
    }

    private boolean current(ServerLevel level, ServerPlayer owner) {
        return !isRemoved() && DoomDeployments.owner(level, this) == owner;
    }
}
