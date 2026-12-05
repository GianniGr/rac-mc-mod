package com.github.giannigr.racmc.gameplay.weapons.doom;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Class 230: short lob, diminishing rebounds, four staged releases, then shrink. */
public final class DoomCanister extends Entity {
    public enum Phase { FLIGHT, OPEN, FADING }

    private static final EntityDataAccessor<Byte> PHASE =
            SynchedEntityData.defineId(DoomCanister.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> PHASE_TICK =
            SynchedEntityData.defineId(DoomCanister.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CASTER =
            SynchedEntityData.defineId(DoomCanister.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> RELEASED =
            SynchedEntityData.defineId(DoomCanister.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> GOLD =
            SynchedEntityData.defineId(DoomCanister.class, EntityDataSerializers.BOOLEAN);

    private static final double REST_SPEED = .03;
    private static final int CAP_RETRY = 5; // 15 original counts
    private static final int FADE_TICKS = 11; // 128 to zero, four alpha steps per source tick

    private Supplier<? extends EntityType<DoomBot>> bots;
    private long deadline;
    private long opened;
    private long nextAgent;
    private long fadeUntil;
    private int agents;
    private int lerpSteps;
    private Vec3 lerpPosition;
    private float lerpYaw;

    public DoomCanister(EntityType<? extends DoomCanister> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(PHASE, (byte) Phase.FLIGHT.ordinal());
        data.define(PHASE_TICK, 0);
        data.define(CASTER, 0);
        data.define(RELEASED, (byte) 0);
        data.define(GOLD, false);
    }

    public Phase phase() { return Phase.values()[entityData.get(PHASE)]; }
    public int phaseAge() { return (int) level().getGameTime() - entityData.get(PHASE_TICK); }
    public int casterId() { return entityData.get(CASTER); }
    public int releasedAgents() { return entityData.get(RELEASED); }
    public boolean isGold() { return entityData.get(GOLD); }

    private void phase(Phase next, long now) {
        entityData.set(PHASE_TICK, (int) now);
        entityData.set(PHASE, (byte) next.ordinal());
    }

    @Override public boolean isPushedByFluid() { return false; }

    boolean release(ServerPlayer owner, Vec3 root, Vec3 palm, Vec3 velocity,
                    Supplier<? extends EntityType<DoomBot>> bots, boolean gold) {
        if (this.bots != null) throw new IllegalStateException("Doom canister was already released");
        var level = owner.serverLevel();
        setPos(root);
        var sweep = palm.subtract(root);
        if (!DoomRules.loaded(level, getBoundingBox().expandTowards(sweep)) || !level.noCollision(this)) return false;
        var advance = collideBoundingBox(this, sweep, getBoundingBox(), level, List.of());
        setPos(root.add(advance));
        if (advance.distanceToSqr(sweep) > 1e-8) velocity = bounce(sweep, advance, velocity, .6);
        if (!level.noCollision(this)) return false;
        setDeltaMovement(velocity);
        setYRot(owner.getYRot());
        this.bots = bots;
        entityData.set(GOLD, gold);
        return true;
    }

    void committed(ServerPlayer owner) {
        long now = level().getGameTime();
        phase(Phase.FLIGHT, now);
        entityData.set(CASTER, owner.getId());
        deadline = now + DoomRules.CANISTER_LIFE;
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        lerpPosition = new Vec3(x, y, z);
        lerpYaw = yaw;
        lerpSteps = Math.max(1, steps);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide() && lerpSteps > 0) {
            setPos(position().lerp(lerpPosition, 1d / lerpSteps));
            setYRot(net.minecraft.util.Mth.rotLerp(1f / lerpSteps, getYRot(), lerpYaw));
            lerpSteps--;
        }
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        var owner = DoomDeployments.owner(level, this);
        long now = level.getGameTime();
        if (owner == null || bots == null || now >= deadline || !DoomRules.loaded(level, getBoundingBox())) {
            discard();
            return;
        }
        switch (phase()) {
            case FLIGHT -> fly(level, owner, now);
            case OPEN -> { if (now >= nextAgent) releaseBot(level, owner, now); }
            case FADING -> { if (now >= fadeUntil) discard(); }
        }
    }

    private void fly(ServerLevel level, ServerPlayer owner, long now) {
        var velocity = getDeltaMovement().add(0, -DoomRules.GRAVITY, 0);
        var from = position();
        if (!DoomRules.loaded(level, getBoundingBox().expandTowards(velocity).inflate(.01))) {
            discard();
            return;
        }
        setDeltaMovement(velocity);
        move(MoverType.SELF, velocity);
        var advance = position().subtract(from);
        var fluid = level.clip(new ClipContext(from, position(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.ANY, this));
        if (!level.getFluidState(blockPosition()).isEmpty()
                || fluid.getType() != HitResult.Type.MISS && !level.getFluidState(fluid.getBlockPos()).isEmpty()) {
            fade(now);
            DoomCue.send(owner, DoomCue.Kind.POP, position(), isGold());
            return;
        }
        if (velocity.distanceToSqr(advance) < 1e-8) {
            setDeltaMovement(velocity);
            return;
        }
        var reflected = bounce(velocity, advance, velocity, .5);
        if (velocity.y < 0 && verticalCollisionBelow && reflected.lengthSqr() <= REST_SPEED * REST_SPEED) {
            setDeltaMovement(Vec3.ZERO);
            opened = now;
            nextAgent = DoomRules.nextAgentAt(now, 0);
            phase(Phase.OPEN, now);
        } else {
            setDeltaMovement(reflected);
        }
    }

    static Vec3 bounce(Vec3 desired, Vec3 actual, Vec3 velocity, double damping) {
        return new Vec3(reflect(desired.x, actual.x, velocity.x), reflect(desired.y, actual.y, velocity.y),
                reflect(desired.z, actual.z, velocity.z)).scale(damping);
    }

    private static double reflect(double desired, double actual, double velocity) {
        return Math.abs(desired - actual) > 1e-5 ? -velocity : velocity;
    }

    private void releaseBot(ServerLevel level, ServerPlayer owner, long now) {
        var agent = new DoomBot(bots.get(), level);
        agent.prepare(isGold());
        double angle = agents * Math.PI / 2;
        var direction = new Vec3(Math.cos(angle), 0, Math.sin(angle));
        var proposed = position().add(direction.scale(.05)).add(0, .04, 0);
        var velocity = direction.scale(.15).add(0, .06, 0);
        agent.setPos(proposed);
        agent.setYRot((float) Math.toDegrees(angle) - 90);
        agent.setDeltaMovement(velocity);
        if (DoomRules.loaded(level, agent.getBoundingBox()) && !level.noCollision(agent)) {
            // Same canister cell: a wall sometimes excludes one quarter-turn on Minecraft's larger bot box.
            agent.setPos(position().add(0, .04, 0));
        }
        var origin = agent.position();
        if (!DoomRules.loaded(level, agent.getBoundingBox()) || !level.noCollision(agent)
                || !DoomDeployments.reserve(level, owner, agent)) {
            agent.discard();
            nextAgent = now + CAP_RETRY;
            return;
        }
        boolean accepted = false;
        try {
            accepted = level.addFreshEntity(agent) && !agent.isRemoved() && !isRemoved() && phase() == Phase.OPEN
                    && owner == DoomDeployments.owner(level, this) && owner == DoomDeployments.owner(level, agent)
                    && origin.equals(agent.position()) && velocity.equals(agent.getDeltaMovement())
                    && DoomRules.loaded(level, agent.getBoundingBox()) && level.noCollision(agent);
        } finally {
            if (!accepted) {
                DoomDeployments.release(agent);
                agent.discard();
            }
        }
        if (accepted) {
            agent.committed();
            entityData.set(RELEASED, (byte) (agents + 1));
            if (++agents == DoomRules.AGENTS) {
                fade(now);
                return;
            }
        }
        nextAgent = Math.max(now + (accepted ? 2 : CAP_RETRY), DoomRules.nextAgentAt(opened, agents));
    }

    private void fade(long now) {
        setDeltaMovement(Vec3.ZERO);
        phase(Phase.FADING, now);
        fadeUntil = now + FADE_TICKS;
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
