package com.github.giannigr.racmc.gameplay.hoverboard;

import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.race.RaceProbePreview;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Native seating and tracking, with no vanilla controlling passenger and no client movement. */
public final class Rac1Hoverboard extends Entity {
    public static final double DECK_HEIGHT = HoverboardSpace.DECK;
    public static final float BOARD_WIDTH = HoverboardSpace.WIDTH;
    public static final float BOARD_HEIGHT = HoverboardSpace.HEIGHT;
    public record MovementPiece(Vec3 from, Vec3 to, double startFraction, double endFraction) {}
    public record RideSample(long gameTick, int mountSession, float heading, List<MovementPiece> pieces,
                             boolean jumped, boolean landed) {}

    public interface RideListener {
        void afterMove(Rac1Hoverboard board, ServerPlayer rider, RideSample sample);
        default void onDismount(Rac1Hoverboard board, ServerPlayer rider) {}
    }

    private static final EntityDataAccessor<Long> INPUT_EPOCH =
            SynchedEntityData.defineId(Rac1Hoverboard.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Byte> STATE =
            SynchedEntityData.defineId(Rac1Hoverboard.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> BANK =
            SynchedEntityData.defineId(Rac1Hoverboard.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> REBASE =
            SynchedEntityData.defineId(Rac1Hoverboard.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PICKUP_BEAT =
            SynchedEntityData.defineId(Rac1Hoverboard.class, EntityDataSerializers.INT);
    private static final byte RELEASED = 1;
    private static final byte GROUNDED = 2;
    private static final byte BOOSTING = 4;
    private static final byte RAMP_JUMP = 8;
    private static final String PLACED_FOR_FREE_RIDE = "PlacedForFreeRide";

    private final HoverboardMotion motion = new HoverboardMotion();
    private HoverboardInput input = new HoverboardInput();
    private @Nullable RideListener listener;
    private @Nullable UUID eventOwner;
    private @Nullable ServerPlayer mounting;
    private @Nullable Vec3 checkedExit;
    private Vec3 recoveryFeet;
    private float recoveryYaw;
    private int mountSession;
    private boolean placedForFreeRide;
    private boolean released;
    private boolean grounded;
    private boolean retired;
    private boolean removing;
    private Vec3 trackingTarget;
    private float trackingYaw;
    private int trackingSteps;
    private final RiderTracking riderTracking = new RiderTracking();
    private float priorBank;
    private float visualBank;
    private int visualAirTicks;

    public Rac1Hoverboard(EntityType<Rac1Hoverboard> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(INPUT_EPOCH, 0L);
        builder.define(STATE, (byte) 0);
        builder.define(BANK, 0F);
        builder.define(REBASE, 0);
        builder.define(PICKUP_BEAT, 0);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        placedForFreeRide = tag.getBoolean(PLACED_FOR_FREE_RIDE);
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if (placedForFreeRide) tag.putBoolean(PLACED_FOR_FREE_RIDE, true);
    }
    @Override public boolean shouldBeSaved() { return eventOwner == null && super.shouldBeSaved(); }
    @Override public boolean saveAsPassenger(CompoundTag tag) {
        return eventOwner == null && super.saveAsPassenger(tag);
    }
    @Override public boolean isPickable() { return isAlive(); }
    @Override public boolean shouldRiderSit() { return false; }
    @Override public boolean canChangeDimensions(Level oldLevel, Level newLevel) { return false; }
    // Position changes come from shape-clipped server ticks or validated recovery. Pistons cannot
    // move the board (and therefore the rider) outside the checked movement path.
    @Override public void move(MoverType type, Vec3 delta) {}

    public int mountSession() { return mountSession; }
    public long inputEpoch() { return entityData.get(INPUT_EPOCH); }
    public boolean isReleased() { return (entityData.get(STATE) & RELEASED) != 0; }
    public boolean isBoardGrounded() { return (entityData.get(STATE) & GROUNDED) != 0; }
    public boolean isBoosting() { return (entityData.get(STATE) & BOOSTING) != 0; }
    public boolean isRampJump() { return (entityData.get(STATE) & RAMP_JUMP) != 0; }
    public float visualBank(float partialTick) { return Mth.lerp(partialTick, priorBank, visualBank); }
    public int visualAirTicks() { return visualAirTicks; }
    public int pickupBeat() { return entityData.get(PICKUP_BEAT); }

    public boolean isMountedBy(ServerPlayer rider) {
        return !isRemoved() && rider.isAlive() && !rider.isRemoved() && !rider.isSpectator()
                && rider.level() == level() && rider.getVehicle() == this && getFirstPassenger() == rider;
    }

    static boolean placeForFreeRide(ServerPlayer placer, BlockPos support) {
        ServerLevel level = placer.serverLevel();
        BlockPos target = support.above();
        if (!placer.canInteractWithBlock(support, 0) || !level.mayInteract(placer, support)
                || !level.mayInteract(placer, target)) return false;

        var board = new Rac1Hoverboard(Hoverboards.TYPE.get(), level);
        Vec3 feet = Vec3.atBottomCenterOf(target);
        board.snap(feet, placer.getYRot());
        var bounds = HoverboardSpace.bounds(board, placer, feet);
        if (!HoverboardSpace.safeBoard(level, board, placer, feet)
                || !level.getEntities(board, bounds, entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) {
            return false;
        }
        board.placedForFreeRide = true;
        return level.addFreshEntity(board);
    }

    /** A transient race-owned board, parked until release. The rider must already be near the spot. */
    public static @Nullable Rac1Hoverboard spawnForEvent(ServerPlayer rider, Vec3 startFeet, float yaw,
                                                         RideListener listener) {
        ServerLevel level = rider.serverLevel();
        if (listener == null || !finite(startFeet) || !Float.isFinite(yaw)
                || startFeet.distanceToSqr(rider.position()) > 9) return null;
        var board = new Rac1Hoverboard(Hoverboards.TYPE.get(), level);
        board.eventOwner = rider.getUUID();
        board.snap(startFeet, yaw);
        if (!HoverboardSpace.safeBoard(level, board, rider, startFeet) || !level.addFreshEntity(board)) return null;
        if (!board.tryMount(rider)) {
            board.discard();
            return null;
        }
        board.listener = listener;
        return board;
    }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isPassenger() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer rider)) return InteractionResult.FAIL;
        boolean used = rider.isSecondaryUseActive() ? tryReclaim(rider) : tryMount(rider);
        return used ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    private boolean tryReclaim(ServerPlayer player) {
        if (!(level() instanceof ServerLevel level) || !placedForFreeRide || eventOwner != null || !isAlive()
                || isVehicle() || mounting != null || !player.isAlive() || player.level() != level
                || !canReachBoard(level, player)) return false;

        // Inventory.add can consume an undeliverable stack in Creative. Reserve an actual main slot.
        var inventory = player.getInventory();
        int slot = inventory.getFreeSlot();
        if (slot < 0) return false;
        inventory.setItem(slot, new ItemStack(RacMcItems.HOVERBOARD.get()));
        inventory.setChanged();
        discard();
        return true;
    }

    private boolean canReachBoard(ServerLevel level, ServerPlayer player) {
        return player.canInteractWithEntity(this, 0)
                && HoverboardSpace.loaded(level, new AABB(player.getEyePosition(), getEyePosition()))
                && player.hasLineOfSight(this);
    }

    public boolean tryMount(ServerPlayer rider) {
        if (isMountedBy(rider)) return true;
        if (!(level() instanceof ServerLevel level) || retired || isRemoved() || isVehicle() || rider.isPassenger()
                || rider.isVehicle() || rider.level() != level || !rider.isAlive() || rider.isRemoved()
                || rider.isSpectator() || rider.isSleeping() || rider.isFallFlying() || rider.getAbilities().flying
                || rider.isInWater()
                || eventOwner != null && !eventOwner.equals(rider.getUUID())
                || !canReachBoard(level, rider) || !HoverboardSpace.safeBoard(level, this, rider, position())) return false;
        mounting = rider;
        try {
            if (!rider.startRiding(this, eventOwner != null)) return false;
        } finally {
            mounting = null;
        }
        mountSession++;
        released = eventOwner == null;
        grounded = true;
        recoveryFeet = position();
        recoveryYaw = getYRot();
        resetInput();
        positionRider(rider);
        publishState();
        return true;
    }

    @Override protected boolean canAddPassenger(Entity passenger) {
        return passenger == mounting && !isVehicle();
    }

    @Override protected void positionRider(Entity passenger, MoveFunction move) {
        move.accept(passenger, getX(), getY() + HoverboardSpace.DECK, getZ());
        passenger.setDeltaMovement(Vec3.ZERO);
        passenger.resetFallDistance();
    }

    /** The normal requested exit requires a dry supported stand with enough headroom. */
    public boolean tryDismount(ServerPlayer rider) {
        if (!isMountedBy(rider) || !grounded) return false;
        Vec3 feet = HoverboardSpace.exit(rider.serverLevel(), this, rider);
        if (feet == null) return false;
        return detachAt(rider, feet);
    }

    void releaseForLogout(ServerPlayer rider) {
        if (eventOwner == null && !grounded && recoveryFeet != null
                && recoveryFeet.distanceToSqr(position()) <= 24 * 24 && !removing) {
            recover(rider, recoveryFeet, recoveryYaw);
        }
        if (tryDismount(rider)) return;
        var fallback = getDismountLocationForPassenger(rider);
        detachAt(rider, fallback);
    }

    @Override public void remove(RemovalReason reason) {
        if (removing || isRemoved()) return;
        removing = true;
        try {
            if (!level().isClientSide && getFirstPassenger() instanceof ServerPlayer rider) releaseForLogout(rider);
            super.remove(reason);
        } finally {
            removing = false;
        }
    }

    private boolean detachAt(ServerPlayer rider, Vec3 feet) {
        checkedExit = feet;
        try {
            rider.stopRiding();
        } finally {
            checkedExit = null;
        }
        return rider.getVehicle() != this;
    }

    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (checkedExit != null) return checkedExit;
        if (passenger instanceof ServerPlayer rider && rider.isAlive() && rider.level() == level()) {
            var level = rider.serverLevel();
            var safe = HoverboardSpace.exit(level, this, rider);
            if (safe != null) return safe;
            if (recoveryFeet != null && recoveryFeet.distanceToSqr(position()) <= 24 * 24
                    && HoverboardSpace.safeBoard(level, this, rider, recoveryFeet)) return recoveryFeet;
        }
        return passenger.position();
    }

    @Override protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (level().isClientSide && passenger instanceof Player rider && rider.isLocalPlayer()) {
            riderTracking.startSeat();
        }
    }

    @Override protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (level().isClientSide) return;
        released = false;
        grounded = false;
        recoveryFeet = null;
        resetInput();
        publishState();
        if (eventOwner != null) retired = true;
        if (passenger instanceof ServerPlayer rider && listener != null) listener.onDismount(this, rider);
    }

    /** Race control; repeating the current release state is idempotent. */
    public boolean setReleased(ServerPlayer rider, boolean value) {
        if (!isMountedBy(rider)) return false;
        if (released == value) return true;
        released = value;
        resetInput();
        publishState();
        return true;
    }

    /** Checked same-world reposition; never supplied by a client or published as course movement. */
    public boolean recover(ServerPlayer rider, Vec3 feet, float yaw) {
        if (!isMountedBy(rider) || !finite(feet) || !Float.isFinite(yaw)
                || !HoverboardSpace.safeBoard(rider.serverLevel(), this, rider, feet)) return false;
        snap(feet, yaw);
        grounded = true;
        resetInput();
        positionRider(rider);
        publishState();
        entityData.set(REBASE, entityData.get(REBASE) + 1);
        return true;
    }

    public boolean grantPickupBoost(ServerPlayer rider, int ticks) {
        if (!isMountedBy(rider) || !released || ticks <= 0) return false;
        motion.grantPickup(ticks);
        entityData.set(PICKUP_BEAT, entityData.get(PICKUP_BEAT) + 1);
        return true;
    }

    public boolean scrubSpeed(ServerPlayer rider, double retainedFraction) {
        if (!isMountedBy(rider) || !released || !Double.isFinite(retainedFraction)
                || retainedFraction < 0 || retainedFraction > 1) return false;
        motion.scrub(retainedFraction);
        return true;
    }

    boolean receive(ServerPlayer rider, HoverboardPayload frame) {
        int countdownMask = HoverboardInput.ACTIVE | HoverboardInput.EXIT;
        // Keep the heartbeat and steering while Shift is held, but only free ride can request exit.
        int flags = frame.flags();
        if (eventOwner != null && (flags & HoverboardInput.ACTIVE) != 0) flags &= ~HoverboardInput.EXIT;
        return isMountedBy(rider) && (released || (flags & ~countdownMask) == 0)
                && inputEpoch() != 0 && frame.epoch() == inputEpoch()
                && input.accept(frame.sequence(), flags, level().getGameTime());
    }

    private void resetInput() {
        input = new HoverboardInput();
        entityData.set(INPUT_EPOCH, isVehicle() ? random.nextLong() | 1L : 0L);
        motion.reset(getYRot(), eventOwner == null);
        setDeltaMovement(Vec3.ZERO);
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            tickTracking();
            return;
        }
        if (retired) {
            discard();
            return;
        }
        if (!(getFirstPassenger() instanceof ServerPlayer rider)) return;
        if (!isMountedBy(rider) || rider.isSleeping() || rider.isFallFlying() || rider.getAbilities().flying) {
            rider.stopRiding();
            return;
        }
        long now = level.getGameTime();
        var keys = input.sample(now);
        if (keys.exitPressed() && tryDismount(rider)) return;
        if (released) tickRide(level, rider, now, keys);
    }

    private void tickRide(ServerLevel level, ServerPlayer rider, long now, HoverboardInput.Keys keys) {
        boolean automatic = eventOwner != null;
        double probeRise = automatic ? RaceProbePreview.RISE : 0;
        motion.beginTick(keys, automatic);
        boolean jumped = false;
        boolean landed = false;
        var pieces = new ArrayList<MovementPiece>(HoverboardMotion.STEPS * 3);
        for (int step = 0; step < HoverboardMotion.STEPS; step++) {
            boolean takeoff = motion.advance(keys, grounded, automatic);
            jumped |= takeoff;
            Vec3 delta = motion.displacement();
            AABB body = HoverboardSpace.bounds(this, rider, position());
            var path = HoverboardSpace.move(level, rider, body, delta, grounded && !takeoff, probeRise);
            applyPath(pieces, path.offsets(), step);
            boolean support = !takeoff && (delta.y <= 0 || path.end().y <= 0)
                    && HoverboardSpace.supported(level, rider, body.move(path.end()), 0.001);
            landed |= !grounded && support;
            grounded = support;
            motion.contacts(grounded, delta.y, path.end().y, path.blocked());
        }
        setYRot(motion.heading());
        setOnGround(grounded);
        resetFallDistance();
        positionRider(rider);
        if (automatic) {
            publishState();
            if (listener != null && isMountedBy(rider)) {
                listener.afterMove(this, rider, new RideSample(now, mountSession, getYRot(),
                        List.copyOf(pieces), jumped, landed));
            }
            return;
        }
        if (grounded && HoverboardSpace.safeBoard(level, this, rider, position())) {
            recoveryFeet = position();
            recoveryYaw = getYRot();
        } else if (recoveryFeet != null && (isInWater() || isInLava() || getY() < recoveryFeet.y - 6
                || getY() <= level.getMinBuildHeight() + 1)) {
            if (!recover(rider, recoveryFeet, recoveryYaw)) rider.stopRiding();
        }
        publishState();
    }

    private void applyPath(List<MovementPiece> pieces, List<Vec3> offsets, int step) {
        double length = offsets.stream().mapToDouble(Vec3::length).sum();
        double progress = 0;
        for (Vec3 offset : offsets) {
            Vec3 from = position();
            Vec3 to = from.add(offset);
            double next = Math.min(1, progress + offset.length() / length);
            setPos(to);
            pieces.add(new MovementPiece(from, to, (step + progress) / HoverboardMotion.STEPS,
                    (step + next) / HoverboardMotion.STEPS));
            progress = next;
        }
    }

    private void publishState() {
        int flags = (released ? RELEASED : 0) | (grounded ? GROUNDED : 0)
                | (motion.boosting() ? BOOSTING : 0) | (!grounded && motion.rampJump() ? RAMP_JUMP : 0);
        entityData.set(STATE, (byte) flags);
        entityData.set(BANK, motion.bank());
    }

    private void snap(Vec3 feet, float yaw) {
        setPos(feet);
        setYRot(Mth.wrapDegrees(yaw));
        setXRot(0);
        setOldPosAndRot();
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        var target = new Vec3(x, y, z);
        riderTracking.sample(target.distanceToSqr(trackingTarget == null ? position() : trackingTarget),
                Mth.wrapDegrees(yaw - lerpTargetYRot()));
        trackingTarget = target;
        trackingYaw = yaw;
        trackingSteps = 2;
    }

    @Override public double lerpTargetX() { return trackingTarget == null ? getX() : trackingTarget.x; }
    @Override public double lerpTargetY() { return trackingTarget == null ? getY() : trackingTarget.y; }
    @Override public double lerpTargetZ() { return trackingTarget == null ? getZ() : trackingTarget.z; }
    @Override public float lerpTargetYRot() { return trackingTarget == null ? getYRot() : trackingYaw; }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (level().isClientSide) {
            if (INPUT_EPOCH.equals(key)) riderTracking.reset();
            if (REBASE.equals(key)) {
                riderTracking.rebase();
                if (trackingTarget != null) {
                    snap(trackingTarget, trackingYaw);
                    trackingSteps = 0;
                }
            }
        }
    }

    private void tickTracking() {
        priorBank = visualBank;
        visualBank = entityData.get(BANK);
        visualAirTicks = isVehicle() && isReleased() && !isBoardGrounded() ? visualAirTicks + 1 : 0;
        if (trackingSteps == 0) {
            riderTracking.reset();
            return;
        }
        boolean localReleasedRide = isReleased() && getFirstPassenger() instanceof Player rider && rider.isLocalPlayer();
        float weight = riderTracking.weight(localReleasedRide, trackingSteps, position().distanceToSqr(trackingTarget),
                Mth.wrapDegrees(trackingYaw - getYRot()));
        trackingSteps = weight == 1 ? 0 : trackingSteps - 1;
        setPos(position().lerp(trackingTarget, weight));
        setYRot(Mth.rotLerp(weight, getYRot(), trackingYaw));
    }

    private static boolean finite(Vec3 position) {
        return Double.isFinite(position.x) && Double.isFinite(position.y) && Double.isFinite(position.z);
    }
}
