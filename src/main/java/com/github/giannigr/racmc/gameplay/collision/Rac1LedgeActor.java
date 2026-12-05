package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankTravel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Opt-in authoritative actor for a driver that already owns and resolves ordinary 60 Hz travel. */
public final class Rac1LedgeActor {
    private static final int SOURCE_STEPS_PER_TICK = 3;
    private static final Step UNAVAILABLE = new Step(Action.UNAVAILABLE, Vec3.ZERO, null);
    private static final Step YIELDED = new Step(Action.YIELDED, Vec3.ZERO, null);

    public enum Action { UNAVAILABLE, YIELDED, ORDINARY, GRAB, HANG, CLIMB, LAND, DROP }

    /** Movement actually accepted in this source step, and an approach sample only after an ordinary move. */
    public record Step(Action action, Vec3 accepted, @Nullable Rac1LedgeProbe.Sample approach) {}

    /** One driver's accepted end-of-tick pose. A released endpoint carries no continuing travel ownership. */
    public record AcceptedEndpoint(long epoch, long gameTime, long sourceStep, Vec3 feet,
                                   boolean onGround, boolean released) {}

    private record Climbing(Rac1LedgeProbe.Contact anchor, Rac1LedgeClimb motion) {}

    private final ServerPlayer player;
    private final ServerLevel level;
    private final NovalisCollisionMedia.Prepared original;
    private final @Nullable AABB site;
    private final BooleanSupplier allowMoving;
    private final Predicate<Rac1MovingLedge.Stamp> admitsMover;
    private final Rac1LedgeHang hang = new Rac1LedgeHang();
    private final Rac1LedgeShimmy shimmy = new Rac1LedgeShimmy();
    private final Rac1LedgeHandoff handoff;
    private @Nullable Climbing climbing;
    private @Nullable AABB heldBox;
    private @Nullable Rac1MovingLedge.Snapshot landedOn;
    private long lastTick = Long.MIN_VALUE;
    private long lastStep = -1;
    private int stepsThisTick;
    private int gripSequence;
    private int gripKey;

    private Rac1LedgeActor(ServerPlayer player, ServerLevel level, NovalisCollisionMedia.Prepared original,
                          @Nullable AABB site, BooleanSupplier allowMoving, Predicate<Rac1MovingLedge.Stamp> admitsMover) {
        this.player = player;
        this.level = level;
        this.original = original;
        this.site = site;
        this.allowMoving = allowMoving;
        this.admitsMover = admitsMover;
        handoff = new Rac1LedgeHandoff(new Rac1LedgeHandoff.Scope(level, player.connection, original));
    }

    /** Allocate one driver per actor and admission; this does not register events or arbitrate packets. */
    public static Optional<Rac1LedgeActor> attach(ServerPlayer player) {
        return attach(player, null, () -> false, unused -> false);
    }

    static Optional<Rac1LedgeActor> attach(ServerPlayer player, @Nullable AABB site, BooleanSupplier allowMoving,
                                           Predicate<Rac1MovingLedge.Stamp> admitsMover) {
        var level = player.serverLevel();
        return level.getServer().isSameThread()
                ? NovalisCollisionWorld.activeOriginal(level)
                        .map(original -> new Rac1LedgeActor(player, level, original, site, allowMoving, admitsMover))
                : Optional.empty();
    }

    /**
     * The caller supplies one ordinary displacement request (including its gravity) and fresh controls
     * after competing travel owners have run. This replaces that one ordinary move. It never consumes
     * packet endpoints or turns a completed 20 Hz move into three source observations. While hanging/climbing
     * the ordinary request is ignored. The exclusive driver may resume ordinary travel after DROP.
     */
    public Step step(long sourceStep, Vec3 ordinaryDelta, double gravityStep, Rac1LedgeHang.Controls controls) {
        return advance(sourceStep, ordinaryDelta, gravityStep, controls, false);
    }

    boolean holding() {
        return heldBox != null;
    }

    long epoch() {
        return handoff.epoch();
    }

    @Nullable Rac1MovingLedge.Snapshot mover() {
        var anchor = climbing == null ? hang.anchor() : climbing.anchor();
        return anchor == null ? null : anchor.mover();
    }

    @Nullable Rac1MovingLedge.Snapshot landedOn() {
        return landedOn;
    }

    boolean matchingHeldBody() {
        return heldBox != null && heldBox.equals(player.getBoundingBox()) && !player.onGround();
    }

    /** Run only once, at the held native driver, after the mover has finished Post for this tick. */
    boolean followPost() {
        var before = mover();
        if (before == null) return true;
        long tick = level.getGameTime();
        var after = followTarget(before);
        if (after == null) return false;
        var delta = after.stamp().pivot().subtract(before.stamp().pivot());
        applyMoving(delta);
        if (climbing == null) hang.continueOn(hang.anchor().at(after));
        else climbing = new Climbing(climbing.anchor().at(after), climbing.motion());
        if (!delta.equals(Vec3.ZERO)) handoff.followed(handoffPose(tick));
        return true;
    }

    boolean canFollowPost() {
        var before = mover();
        return before != null && followTarget(before) != null;
    }

    private @Nullable Rac1MovingLedge.Snapshot followTarget(Rac1MovingLedge.Snapshot before) {
        if (!matchingHeldBody()) return null;
        var after = MovingTriangleViews.ledge(level, before.stamp().key());
        if (after == null || !after.follows(before, level.getGameTime())) return null;
        var delta = after.stamp().pivot().subtract(before.stamp().pivot());
        return Rac1MovingLedge.clearFollow(player, heldBox, delta, before, after) ? after : null;
    }

    boolean endpointStillLive() {
        if (!admitted() || competing() || !compatible()
                || Rac1LedgeProbe.space(player, player.getBoundingBox()) != Rac1LedgeProbe.Status.HIT) {
            return false;
        }
        if (heldBox == null) return landedOn == null || landedStillLive();
        var anchor = climbing == null ? hang.anchor() : climbing.anchor();
        var current = new Rac1LedgeProbe.Pose(lastStep, level.getGameTime(), player.position(),
                player.getBoundingBox().getXsize() * .5);
        return heldBox.equals(player.getBoundingBox()) && anchorStillLive(anchor, current);
    }

    void cancel() {
        stop(Action.DROP);
        landedOn = null;
        handoff.suppress(level.getGameTime());
    }

    /** Observe the result of vanilla's accepted move. Never replay it or synthesize 60 Hz samples. */
    void observeNativeMove(long sourceStep, Vec3 actual, Rac1LedgeHang.Controls controls) {
        if (heldBox != null || player.onGround() || actual.equals(Vec3.ZERO)
                || !Rac1LedgeProbe.slowEnoughToCatch(actual.y, original.collision().blocksPerSourceUnit(),
                        SOURCE_STEPS_PER_TICK)) return;
        advance(sourceStep, actual, 0, controls, true);
    }

    boolean canCatchNative(long sourceStep, Vec3 actual) {
        if (holding() || !admitted() || actual.equals(Vec3.ZERO) || player.onGround()) return false;
        var pose = new Rac1LedgeProbe.Pose(sourceStep, level.getGameTime(), player.position(),
                player.getBoundingBox().getXsize() * .5);
        var sample = sample(pose, actual, 0);
        return liveContact(sample, Rac1LedgeProbe.findNative(player, sample, allowMoving.getAsBoolean()).contact());
    }

    private Step advance(long sourceStep, Vec3 delta, double gravityStep, Rac1LedgeHang.Controls controls, boolean nativeMove) {
        if (!level.getServer().isSameThread() || sourceStep <= lastStep) return UNAVAILABLE;
        long tick = level.getGameTime();
        if (tick < lastTick || tick == lastTick && stepsThisTick >= SOURCE_STEPS_PER_TICK) return UNAVAILABLE;
        boolean continuous = sourceStep == lastStep + 1 && (tick == lastTick || tick == lastTick + 1);
        stepsThisTick = tick == lastTick ? stepsThisTick + 1 : 1;
        if (tick != lastTick) landedOn = null;
        lastTick = tick;
        lastStep = sourceStep;

        gripSequence = 0;
        var result = resolveStep(delta, gravityStep, controls, continuous, nativeMove);
        if (level.getGameTime() == tick) handoff.observe(handoffPose(tick), sourceStep, result);
        else handoff.suppress(tick);
        return result;
    }

    /** Call once after the driver's real steps. The snapshot neither moves the actor nor owns packet dispatch. */
    public Optional<AcceptedEndpoint> finishTravelTick() {
        if (!level.getServer().isSameThread()) return Optional.empty();
        long tick = level.getGameTime();
        if (!handoff.hasCandidate(tick)) return Optional.empty();
        boolean allowed = admitted() && !competing() && compatible()
                && Rac1LedgeProbe.loaded(level, player.getBoundingBox().inflate(1));
        return handoff.finish(handoffPose(level.getGameTime()), allowed);
    }

    /** Read the grip only for the endpoint this driver has just finished and is publishing. */
    @Nullable Rac1LedgeNetwork.Grip grip(AcceptedEndpoint endpoint, Rac1LedgeNetwork.Frame frame,
                                        Rac1LedgeNetwork.Channel channel, @Nullable Rac1MovingLedge.Snapshot mover) {
        var anchor = hang.anchor();
        if (gripSequence == 0 || anchor == null || !holding() || climbing != null || endpoint.released()
                || endpoint.sourceStep() != lastStep || endpoint.gameTime() != lastTick || endpoint.epoch() != frame.epoch()
                || frame.tick() != lastTick || !endpoint.feet().equals(frame.feet())
                || (mover == null ? anchor.mover() != null : anchor.mover() == null || !mover.samePose(anchor.mover()))) {
            return null;
        }
        var geometry = anchor.geometry();
        var lip = geometry.lastSupported().lerp(geometry.firstFree(), .5).subtract(pivot(anchor));
        var grip = new Rac1LedgeNetwork.Grip(frame, channel, mover == null ? null : mover.stamp(), lastStep,
                gripSequence, gripKey, lip, geometry.outward());
        return grip.valid() ? grip : null;
    }

    private Rac1LedgeHandoff.Pose handoffPose(long tick) {
        var scope = new Rac1LedgeHandoff.Scope(player.level(), player.connection,
                NovalisCollisionWorld.activeOriginal(level).orElse(null));
        return new Rac1LedgeHandoff.Pose(scope, tick, player.position(), player.getBoundingBox(), player.onGround());
    }

    private Step resolveStep(Vec3 ordinaryDelta, double gravityStep, Rac1LedgeHang.Controls controls,
                             boolean continuous, boolean nativeMove) {
        if (!admitted() || !Rac1LedgeProbe.loaded(level, player.getBoundingBox().inflate(1))) {
            return stop(Action.UNAVAILABLE);
        }
        if (competing() || !compatible()) return stop(Action.YIELDED);
        if (heldBox != null) {
            if (!continuous || !heldBox.equals(player.getBoundingBox())) return stop(Action.DROP);
            return holdOrClimb(pose(), controls);
        }
        if (!continuous) hang.clearControls();
        if (!Double.isFinite(ordinaryDelta.lengthSqr()) || ordinaryDelta.lengthSqr() > 4
                || !Double.isFinite(gravityStep) || gravityStep < 0 || gravityStep > 1) return stop(Action.UNAVAILABLE);
        return nativeMove ? observe(ordinaryDelta, 0, controls, true) : ordinary(ordinaryDelta, gravityStep, controls);
    }

    private Step ordinary(Vec3 request, double gravityStep, Rac1LedgeHang.Controls controls) {
        if (!loadedMove(request)) return stop(Action.UNAVAILABLE);
        var actual = move(request);
        if (!admitted() || competing() || !compatible()) {
            hang.clearControls();
            return new Step(Action.ORDINARY, actual, null);
        }
        return observe(actual, gravityStep, controls, false);
    }

    private Step observe(Vec3 actual, double gravityStep, Rac1LedgeHang.Controls controls, boolean nativeMove) {
        var sample = sample(pose(), actual, gravityStep);
        var result = nativeMove ? Rac1LedgeProbe.findNative(player, sample, allowMoving.getAsBoolean())
                : Rac1LedgeProbe.findBaked(player, sample);
        var contact = result.contact();
        boolean live = liveContact(sample, contact);
        var command = nativeMove ? hang.observeNative(sample, contact, live, controls)
                : hang.step(sample, contact, live, true, controls);
        if (command.action() != Rac1LedgeHang.Action.HOLD) return new Step(Action.ORDINARY, actual, sample);
        // Entry observes the already accepted ordinary move. The first pull is a separate source step.
        heldBox = player.getBoundingBox();
        if (!nativeMove) player.setDeltaMovement(Vec3.ZERO);
        return new Step(Action.GRAB, actual, sample);
    }

    private boolean liveContact(Rac1LedgeProbe.Sample sample, @Nullable Rac1LedgeProbe.Contact contact) {
        return contact != null && withinSite(contact)
                && (contact.mover() == null || admitsMover.test(contact.mover().stamp()))
                && Rac1LedgeProbe.recheck(player, original, contact, sample.pose(), sample.feet(), sample.ground())
                        == Rac1LedgeProbe.Status.HIT;
    }

    private Step holdOrClimb(Rac1LedgeProbe.Pose pose, Rac1LedgeHang.Controls controls) {
        var anchor = climbing == null ? hang.anchor() : climbing.anchor();
        if (!anchorStillLive(anchor, pose)) return stop(Action.DROP);
        if (climbing != null) return climb(pose.feet(), climbing);
        var command = hang.continueAt(pose, controls);
        if (command.action() == Rac1LedgeHang.Action.DROP) return stop(Action.DROP);
        if (command.action() == Rac1LedgeHang.Action.CLIMB) {
            shimmy.end();
            if (!TriangleMovement.reaches(pose.feet(), anchor.geometry().hangFeet())) return stop(Action.DROP);
            var landing = Rac1LedgeProbe.landing(player, original, anchor);
            if (landing == null) return stop(Action.DROP);
            climbing = new Climbing(anchor, new Rac1LedgeClimb(anchor.blocksPerUnit(), landing.subtract(pivot(anchor))));
            return new Step(Action.CLIMB, Vec3.ZERO, null);
        }
        gripSequence = command.sequence();
        gripKey = gripSequence == 0x20 ? command.key() : 0;
        if (command.action() == Rac1LedgeHang.Action.HOLD && command.sequence() == 0x21
                && TriangleMovement.reaches(pose.feet(), anchor.geometry().hangFeet())) {
            var lateral = shimmy(pose, anchor, controls);
            if (lateral != null) return lateral;
        } else {
            shimmy.end();
        }
        return ownedMove(command.displacement(), Action.HANG);
    }

    private @Nullable Step shimmy(Rac1LedgeProbe.Pose pose, Rac1LedgeProbe.Contact anchor, Rac1LedgeHang.Controls controls) {
        Vec3 side = shimmy.direction(controls, anchor.geometry().outward());
        if (side.equals(Vec3.ZERO)) return null;
        var current = Rac1LedgeProbe.reprobeLateral(player, original, anchor, pose, Vec3.ZERO);
        var beside = current == null ? null : Rac1LedgeProbe.reprobeLateral(player, original, current, pose,
                side.scale(Rac1LedgeShimmy.LOOK_AHEAD * anchor.blocksPerUnit()));
        if (beside == null || !withinSite(beside)) {
            shimmy.end();
            return null;
        }
        int key = shimmy.key();
        var delta = shimmy.displacement(current.geometry().hangFeet(), beside.geometry().hangFeet(), anchor.blocksPerUnit());
        if (delta.lengthSqr() == 0) return null;
        var receiving = Rac1LedgeProbe.reprobeLateral(player, original, current, pose, delta);
        if (receiving == null || !withinSite(receiving)) {
            shimmy.end();
            return null;
        }
        var moved = ownedMove(delta, Action.HANG);
        if (moved.action() == Action.HANG) {
            hang.continueOn(receiving);
            if (moved.accepted().lengthSqr() > 0) {
                // This was the lateral leg, after provider follow, with both probes and the sweep accepted.
                gripSequence = shimmy.sequence();
                gripKey = key;
            }
        }
        return moved;
    }

    private boolean anchorStillLive(Rac1LedgeProbe.Contact anchor, Rac1LedgeProbe.Pose pose) {
        var feet = climbing == null ? pose.feet() : anchor.geometry().hangFeet();
        var mover = anchor.mover();
        if (mover != null) {
            var live = MovingTriangleViews.ledge(level, mover.stamp().key());
            if (live == null || !mover.samePose(live)) return false;
        }
        var ground = mover == null ? Rac1LedgeProbe.ground(player, original, feet, pose.sourceStep())
                : Rac1LedgeProbe.MissingFloor.LOADED_MISS;
        return withinSite(anchor) && Rac1LedgeProbe.recheck(player, original, anchor, pose, feet, ground) == Rac1LedgeProbe.Status.HIT
                && (climbing == null || sameLanding(climbing, Rac1LedgeProbe.landing(player, original, anchor)));
    }

    private boolean withinSite(Rac1LedgeProbe.Contact anchor) {
        return site == null || site.contains(anchor.geometry().top().hit().point())
                && site.contains(anchor.geometry().wall().hit().point()) && site.contains(anchor.geometry().firstFree());
    }

    private Step climb(Vec3 feet, Climbing phase) {
        var landing = Rac1LedgeProbe.landing(player, original, phase.anchor());
        if (!sameLanding(phase, landing)) return stop(Action.DROP);
        var displacement = phase.motion().next(feet, phase.anchor().geometry().top().hit().point().y, pivot(phase.anchor()));
        if (displacement == null) return stop(Action.DROP);
        var moved = ownedMove(displacement, Action.CLIMB);
        if (moved.action() != Action.CLIMB || !TriangleMovement.reaches(player.position(), landing)) return moved;
        var mover = phase.anchor().mover();
        var body = player.getBoundingBox();
        if (!(mover == null ? TriangleMovement.supported(original.mesh(), body) : Rac1MovingLedge.supported(mover, body))) {
            stop(Action.DROP);
            return new Step(Action.DROP, moved.accepted(), null);
        }
        if (mover != null) {
            player.setOnGround(true);
            player.resetFallDistance();
            landedOn = mover;
        }
        stop(Action.LAND);
        return new Step(Action.LAND, moved.accepted(), null);
    }

    private Step ownedMove(Vec3 request, Action action) {
        var start = player.getBoundingBox();
        if (mover() != null) {
            if (!Rac1MovingLedge.clearTravel(player, start, request)) return stop(Action.DROP);
            applyMoving(request);
            return new Step(action, request, null);
        }
        if (!Rac1LedgeProbe.clearTravel(player, start, request)) {
            return stop(Action.DROP);
        }
        var actual = request.equals(Vec3.ZERO) ? Vec3.ZERO : move(request);
        boolean lostAuthority = !admitted() || competing() || !compatible();
        if (lostAuthority) handoff.suppress(lastTick);
        if (lostAuthority || !TriangleMovement.reaches(actual, request)) {
            stop(Action.DROP);
            return new Step(Action.DROP, actual, null);
        }
        heldBox = player.getBoundingBox();
        player.setDeltaMovement(Vec3.ZERO);
        return new Step(action, actual, null);
    }

    private void applyMoving(Vec3 request) {
        if (!request.equals(Vec3.ZERO)) player.setPos(player.position().add(request));
        player.setDeltaMovement(Vec3.ZERO);
        heldBox = player.getBoundingBox();
    }

    private static Vec3 pivot(Rac1LedgeProbe.Contact anchor) {
        var mover = anchor.mover();
        return mover == null ? Vec3.ZERO : mover.stamp().pivot();
    }

    private static boolean sameLanding(Climbing phase, @Nullable Vec3 landing) {
        return landing != null && TriangleMovement.reaches(phase.motion().landing(pivot(phase.anchor())), landing);
    }

    boolean landedStillLive() {
        var landed = landedOn;
        if (landed == null || landed.postTick() != level.getGameTime()) return false;
        var live = MovingTriangleViews.ledge(level, landed.stamp().key());
        return live != null && live.samePose(landed) && Rac1MovingLedge.supported(live, player.getBoundingBox())
                && Rac1MovingLedge.clearTravel(player, player.getBoundingBox(), Vec3.ZERO);
    }

    private Rac1LedgeProbe.Sample sample(Rac1LedgeProbe.Pose pose, Vec3 actual, double gravityStep) {
        double yaw = Math.toRadians(player.getYRot());
        var facing = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        var air = player.onGround() ? Rac1LedgeProbe.Airborne.INELIGIBLE
                : actual.y > 0 ? Rac1LedgeProbe.Airborne.JUMPING : Rac1LedgeProbe.Airborne.FALLING;
        return new Rac1LedgeProbe.Sample(pose.sourceStep(), pose.gameTime(), pose.feet(), actual, facing,
                Rac1LedgeProbe.ground(player, original, pose.feet(), pose.sourceStep()), pose.radius(), gravityStep, air);
    }

    private Rac1LedgeProbe.Pose pose() {
        return new Rac1LedgeProbe.Pose(lastStep, lastTick, player.position(), player.getBoundingBox().getXsize() * .5);
    }

    private Vec3 move(Vec3 request) {
        var before = player.position();
        player.move(MoverType.SELF, request);
        if (player.level() != level) return Vec3.ZERO;
        var accepted = player.position().subtract(before);
        if (admitted()) player.doCheckFallDamage(accepted.x, accepted.y, accepted.z, player.onGround());
        return accepted;
    }

    private boolean loadedMove(Vec3 request) {
        return Rac1LedgeProbe.loaded(level, player.getBoundingBox().expandTowards(request)
                .inflate(1, 1 + player.maxUpStep(), 1));
    }

    private boolean admitted() {
        return player.level() == level && player.isAlive() && !player.isRemoved()
                && NovalisCollisionWorld.activeOriginal(level).orElse(null) == original;
    }

    private boolean compatible() {
        return !player.noPhysics && player.hurtTime == 0 && Rac1ClankNativeCollision.compatible(player);
    }

    private boolean competing() {
        return !level.tickRateManager().runsNormally()
                || !(player.connection instanceof Rac1ClankConnectionAccess access) || access.racmc$clankAwaitingTeleport()
                || Rac1ClankTravel.replace(player) != Rac1ClankTravel.Result.VANILLA
                || WaterworksSlide.suppressBasinContact(player);
    }

    private Step stop(Action action) {
        if (heldBox == null) hang.clearControls();
        else hang.cancel();
        climbing = null;
        shimmy.end();
        heldBox = null;
        return new Step(action, Vec3.ZERO, null);
    }
}
