package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankTravel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpTraversal;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** Opt-in adapter for the native on-foot movement path. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Rac1LedgeTraversal {
    private static final Map<ServerLevel, Enrollment> LEVELS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Session> SESSIONS = new IdentityHashMap<>();
    private static BiPredicate<Player, Boolean> mirror = (player, replaced) -> false;

    /** Bounds supplied only for a verified authored site. A shimmy site never falls back to level-wide scope. */
    public record Site(AABB bounds, boolean shimmy) {
        public Site {
            if (!Double.isFinite(bounds.getSize()) || bounds.getXsize() <= 0
                    || bounds.getYsize() <= 0 || bounds.getZsize() <= 0) {
                throw new IllegalArgumentException("Invalid ledge site bounds");
            }
        }
    }

    record MovingOwner(Predicate<ServerPlayer> ready, Predicate<Rac1MovingLedge.Stamp> admits,
                       BiPredicate<ServerPlayer, Rac1MovingLedge.Stamp> sync) {}

    private static final MovingOwner KERWAN_OWNER =
            new MovingOwner(KerwanTowerPreview::permitsLedgeOwner, KerwanTowerPreview::isLedgeProvider,
                    KerwanTowerPreview::syncLedgeOwner);

    private record Enrollment(Prepared geometry, Predicate<ServerPlayer> competing, @Nullable Site site,
                              MovingOwner moving) {
        boolean allowsShimmy() {
            return site == null || site.shimmy();
        }
    }

    private static final class Session {
        final Enrollment enrollment;
        final ServerLevel level;
        final ServerGamePacketListenerImpl connection;
        final Rac1LedgeNetwork.Channel channel;
        final Rac1LedgeActor actor;
        final Rac1LedgeNetwork.Controls input;
        long sampled = -1;
        long driven = -1;
        long published = -1;
        boolean mirrored;
        long firstMovingHold = -1;
        @Nullable Rac1LedgeActor.AcceptedEndpoint endpoint;
        @Nullable AABB body;

        Session(Enrollment enrollment, ServerPlayer player, Rac1LedgeActor actor, Rac1LedgeNetwork.Channel channel) {
            this.enrollment = enrollment;
            level = player.serverLevel();
            connection = player.connection;
            this.channel = channel;
            this.actor = actor;
            input = new Rac1LedgeNetwork.Controls(actor.epoch());
        }

        void publish(ServerPlayer player, long tick) {
            publish(player, tick, null, Vec3.ZERO, List.of());
        }

        void publish(ServerPlayer player, long tick, @Nullable Rac1MovingLedge.Snapshot mover,
                     Vec3 start, List<Vec3> ends) {
            var applied = endpoint;
            var phase = applied == null ? Rac1LedgeNetwork.Phase.IDLE
                    : applied.released() ? Rac1LedgeNetwork.Phase.RELEASE : Rac1LedgeNetwork.Phase.HOLD;
            var frame = new Rac1LedgeNetwork.Frame(player.getId(), player.getUUID(), player.level().dimension().location(),
                    enrollment.geometry.identity(), actor.epoch(), tick, input.acknowledged(), phase,
                    player.position(), player.onGround());
            if (mover == null || phase == Rac1LedgeNetwork.Phase.IDLE) {
                connection.send(channel.encode(frame));
            } else {
                var previous = mover.predecessor();
                if (previous == null) throw new IllegalStateException("Moving ledge endpoint without a Post predecessor");
                var moving = new Rac1LedgeNetwork.MovingFrame(frame, mover.stamp(), previous.pivot(), start, ends);
                if (!moving.valid() || !enrollment.moving.sync.test(player, mover.stamp())) {
                    release(player, this, tick);
                    return;
                }
                connection.send(moving);
            }
            if (phase == Rac1LedgeNetwork.Phase.HOLD && connection.hasChannel(Rac1LedgeNetwork.Grip.TYPE)) {
                var grip = actor.grip(applied, frame, channel, mover);
                if (grip != null) connection.send(grip);
            }
            if (phase != Rac1LedgeNetwork.Phase.HOLD) {
                input.cutShimmy();
                firstMovingHold = -1;
            } else if (channel == Rac1LedgeNetwork.Channel.SHIMMY) {
                input.recordHeldFrame(tick);
                if (mover != null && firstMovingHold < 0) firstMovingHold = tick;
            }
            published = tick;
            mirrored = phase == Rac1LedgeNetwork.Phase.HOLD;
        }

    }

    private Rac1LedgeTraversal() {}

    /** Call after exact admission. A null site enables the shared baked grab, climb and shimmy probes. */
    public static boolean enroll(ServerLevel level, TriangleMesh expectedMesh, NovalisCollisionIdentity expectedIdentity,
                                 @Nullable Site site, Predicate<ServerPlayer> competing) {
        return enroll(level, expectedMesh, expectedIdentity, site, competing, KERWAN_OWNER);
    }

    /** The moving owner must supply readiness and sync the exact admitted tracked pose. */
    static boolean enroll(ServerLevel level, TriangleMesh expectedMesh, NovalisCollisionIdentity expectedIdentity,
                          @Nullable Site site, Predicate<ServerPlayer> competing, MovingOwner moving) {
        if (!level.getServer().isSameThread()) return false;
        var admission = NovalisCollisionWorld.activeOriginal(level).orElse(null);
        if (admission == null || !admission.identity().original() || admission.mesh() != expectedMesh
                || admission.collision().bakedSolidCount() == 0 || !admission.identity().equals(expectedIdentity)) return false;
        if (LEVELS.containsKey(level)) return false;
        LEVELS.put(level, new Enrollment(admission, java.util.Objects.requireNonNull(competing), site, moving));
        return true;
    }

    public static void unenroll(ServerLevel level) {
        LEVELS.remove(level);
        SESSIONS.values().removeIf(session -> session.level == level);
    }

    public static void installMirror(BiPredicate<Player, Boolean> delegate) {
        mirror = delegate;
    }

    /** Called after incumbent travel owners have made their normal decision. */
    public static boolean travel(Player player, boolean replaced) {
        if (player.level().isClientSide()) return mirror.test(player, replaced);
        if (!(player instanceof ServerPlayer server)) return false;
        var session = replaced ? SESSIONS.get(server) : session(server, true);
        if (session == null) return false;
        long tick = player.level().getGameTime();
        // The wall jump already moved the player this tick. Preserve the new grip without moving twice.
        if (replaced && WallJumpTraversal.handedOffThisTick(server)) return false;
        if (replaced || !available(server, session.enrollment)) {
            release(server, session, tick);
            return false;
        }
        if (session.driven == tick) return ownsPacket(server);
        session.driven = tick;
        session.endpoint = null;
        var controls = session.input.at(tick, session.channel == Rac1LedgeNetwork.Channel.SHIMMY);
        if (controls == null) {
            release(server, session, tick);
            if (session.published < 0 || tick - session.published >= 20) session.publish(server, tick);
            return false;
        }
        if (!session.actor.holding()) {
            if (tick - session.published >= 20) session.publish(server, tick);
            return false;
        }
        if (session.sampled == tick) return false; // The ordinary grab was already this tick's last sample.

        Vec3 start = player.position();
        if (session.actor.mover() != null && !freshMovingOwner(server, session, tick)) {
            release(server, session, tick);
            return false;
        }
        if (!session.actor.followPost()) {
            release(server, session, tick);
            return false;
        }
        var mover = session.actor.mover();
        var ends = mover == null ? null : new ArrayList<Vec3>(4);
        if (ends != null) ends.add(player.position());
        for (int step = 0; step < 3 && session.actor.holding(); step++) {
            session.actor.step(tick * 3 + step, Vec3.ZERO, 0, controls);
            if (ends != null) ends.add(player.position());
            if (session(server, false) != session) return !player.position().equals(start);
            if (!available(server, session.enrollment, false, session.actor.landedStillLive())) {
                release(server, session, tick);
                return !player.position().equals(start);
            }
        }
        session.endpoint = session.actor.finishTravelTick().orElse(null);
        if (session.endpoint != null && server.onGround() && !session.endpoint.released()) {
            release(server, session, tick);
            return !player.position().equals(start);
        }
        if (session.endpoint != null) {
            session.body = player.getBoundingBox();
            session.connection.resetPosition();
            var actual = player.position().subtract(start);
            server.setKnownMovement(actual);
            server.checkMovementStatistics(actual.x, actual.y, actual.z);
            server.serverLevel().getChunkSource().move(server);
            if (mover != null && session.endpoint.onGround()) {
                if (session.actor.landedStillLive()) {
                    confirmMovingLanding(server, session);
                } else {
                    server.setOnGround(false);
                    release(server, session, tick);
                }
                return true;
            }
            session.publish(server, tick, mover, start, ends == null ? List.of() : ends);
        } else if (session.mirrored) {
            session.publish(server, tick);
        }
        return session.endpoint != null || !player.position().equals(start);
    }

    private static boolean freshMovingOwner(ServerPlayer player, Session session, long tick) {
        return session.enrollment.moving.ready.test(player)
                && (session.firstMovingHold < 0 || tick - session.firstMovingHold <= Rac1LedgeNetwork.TIMEOUT
                        || session.input.appliedHold(tick));
    }

    /** Ordinary carry uses vanilla's pending absolute-position gate until this landing is applied. */
    private static void confirmMovingLanding(ServerPlayer player, Session session) {
        var feet = session.endpoint.feet();
        session.actor.cancel();
        SESSIONS.remove(player);
        player.setKnownMovement(Vec3.ZERO);
        player.connection.teleport(feet.x, feet.y, feet.z, player.getYRot(), player.getXRot(),
                Set.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT));
    }

    /** Called only after vanilla committed a position-bearing ordinary movement packet. */
    public static void acceptedOrdinary(ServerPlayer player, Vec3 actual) {
        sampleApproach(player, actual, false);
    }

    /** Called after the real wall-jump move, before the wall driver claims this tick's endpoint. */
    public static boolean acceptedWallJump(ServerPlayer player, Vec3 actual) {
        return sampleApproach(player, actual, true);
    }

    private static boolean sampleApproach(ServerPlayer player, Vec3 actual, boolean wallJump) {
        var session = session(player, false);
        if (session == null || session.actor.holding() || !available(player, session.enrollment, wallJump)) return false;
        long tick = player.level().getGameTime();
        var controls = session.input.at(tick);
        if (controls == null || session.sampled == tick || actual.equals(Vec3.ZERO) || player.onGround()
                || !Rac1LedgeProbe.slowEnoughToCatch(actual.y, session.enrollment.geometry.collision().blocksPerSourceUnit(), 3)) {
            return false;
        }
        session.sampled = tick;
        session.actor.observeNativeMove(tick * 3 + 2, actual, controls);
        return session.actor.holding();
    }

    /** Same applied tick only. No fallback to a previous frame after unload, edit or another owner. */
    public static boolean ownsPacket(ServerPlayer player) {
        var session = session(player, false);
        if (session == null || session.endpoint == null) return false;
        var accepted = session.endpoint;
        long tick = player.level().getGameTime();
        boolean movingLanding = accepted.onGround() && session.actor.landedStillLive();
        return accepted.gameTime() == tick && session.input.at(tick) != null
                && accepted.feet().equals(player.position()) && session.body.equals(player.getBoundingBox())
                && accepted.onGround() == player.onGround()
                && available(player, session.enrollment, false, movingLanding)
                && session.actor.endpointStillLive()
                && (!accepted.onGround() || movingLanding
                        || TriangleMovement.supported(session.enrollment.geometry.mesh(), session.body));
    }

    /** Observe the current grip without creating, retiring, or advancing a traversal session. */
    public static boolean hasGrip(ServerPlayer player) {
        var session = liveSession(player);
        if (session == null || !session.actor.holding()) return false;
        var mover = session.actor.mover();
        if (mover == null) return true;
        long tick = session.level.getGameTime();
        var current = MovingTriangleViews.ledge(session.level, mover.stamp().key());
        return current != null && session.actor.matchingHeldBody() && session.input.at(tick) != null
                && freshMovingOwner(player, session, tick)
                && (current.postTick() == tick && mover.postTick() == tick && current.samePose(mover)
                        || current.follows(mover, tick));
    }

    private static @Nullable Session liveSession(ServerPlayer player) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread()) return null;
        var session = SESSIONS.get(player);
        return session != null && session.level == level && session.enrollment == LEVELS.get(level)
                && session.connection == player.connection
                && NovalisCollisionWorld.activeOriginal(level).orElse(null) == session.enrollment.geometry ? session : null;
    }

    /** A provider may hold its step only for the grip on the exact pose it would otherwise carry/push. */
    public static boolean vetoMoverCarry(ServerPlayer player, Rac1MovingLedge.Snapshot pose) {
        var session = liveSession(player);
        if (session == null || !session.actor.matchingHeldBody()) return false;
        long tick = session.level.getGameTime();
        var anchor = session.actor.mover();
        var installed = MovingTriangleViews.ledge(session.level, pose.stamp().key());
        return installed != null && installed.postTick() == tick - 1 && pose.postTick() == installed.postTick()
                && installed.samePose(pose) && anchor != null && pose.samePose(anchor)
                && anchor.postTick() == installed.postTick() && session.input.at(tick) != null
                && freshMovingOwner(player, session, tick)
                && available(player, session.enrollment);
    }

    /** Read the last accepted native approach; only the real movement driver may take a grip. */
    public static boolean hasGlidePriority(ServerPlayer player, Vec3 actual) {
        var session = liveSession(player);
        if (session == null || !available(player, session.enrollment, true)) return false;
        long tick = player.level().getGameTime();
        return session.input.at(tick) != null
                && (session.actor.mover() == null || freshMovingOwner(player, session, tick)) && (session.actor.holding()
                && (session.actor.endpointStillLive() || session.actor.canFollowPost())
                || session.sampled != tick && session.actor.canCatchNative(tick * 3 + 2, actual));
    }

    static void accept(ServerPlayer player, Rac1LedgeNetwork.Input input) {
        var session = session(player, false);
        if (session != null) session.input.offer(input, player.level().getGameTime());
    }

    static void accept(ServerPlayer player, Rac1LedgeNetwork.ShimmyInput input) {
        var session = session(player, false);
        if (session == null || session.channel != Rac1LedgeNetwork.Channel.SHIMMY) return;
        long tick = player.level().getGameTime();
        if (session.actor.holding()) {
            session.input.offer(input, tick);
        } else {
            session.input.offer(input.base(), tick);
        }
    }

    private static @Nullable Session session(ServerPlayer player, boolean create) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread()) return null;
        var enrollment = LEVELS.get(level);
        var current = SESSIONS.get(player);
        var connection = player.connection;
        if (enrollment == null || connection == null
                || NovalisCollisionWorld.activeOriginal(level).orElse(null) != enrollment.geometry) {
            invalidate(player);
            return null;
        }
        var channel = Rac1LedgeNetwork.Channel.negotiate(enrollment.allowsShimmy(), connection::hasChannel);
        if (channel == null || channel != Rac1LedgeNetwork.Channel.SHIMMY && enrollment.site != null
                && enrollment.site.shimmy()) {
            invalidate(player);
            return null;
        }
        if (current != null && current.level == level && current.enrollment == enrollment
                && current.connection == connection && current.channel == channel) return current;
        invalidate(player);
        if (!create || !available(player, enrollment)) return null;
        var site = enrollment.site;
        var actor = Rac1LedgeActor.attach(player, site == null ? null : site.bounds(),
                () -> channel == Rac1LedgeNetwork.Channel.SHIMMY && connection.hasChannel(Rac1LedgeNetwork.MovingFrame.TYPE)
                        && enrollment.moving.ready.test(player), enrollment.moving.admits).orElseThrow();
        var next = new Session(enrollment, player, actor, channel);
        SESSIONS.put(player, next);
        return next;
    }

    private static boolean available(ServerPlayer player, Enrollment enrollment) {
        return available(player, enrollment, false);
    }

    private static boolean available(ServerPlayer player, Enrollment enrollment, boolean wallJump) {
        return available(player, enrollment, wallJump, false);
    }

    private static boolean available(ServerPlayer player, Enrollment enrollment, boolean wallJump,
                                     boolean exactLedgeLanding) {
        return !player.wonGame && !player.noPhysics && player.hurtTime == 0 && player.getPose() == Pose.STANDING
                && player.serverLevel().tickRateManager().runsNormally()
                && player.connection instanceof Rac1ClankConnectionAccess access && !access.racmc$clankAwaitingTeleport()
                && Rac1ClankTravel.replace(player) == Rac1ClankTravel.Result.VANILLA
                && (wallJump || !WallJumpTraversal.hasContactPriority(player))
                && (enrollment.site == null || enrollment.site.bounds().intersects(player.getBoundingBox()))
                && !WaterworksSlide.suppressBasinContact(player) && !enrollment.competing.test(player)
                && (exactLedgeLanding || !NovalisPlatforms.hasCurrentDeckFooting(player))
                && !(player.connection instanceof PlatformMovement platform && platform.hasPendingPlatformCarry())
                && Rac1LedgeProbe.loaded(player.serverLevel(), player.getBoundingBox().inflate(1))
                && Rac1ClankNativeCollision.compatible(player);
    }

    private static void release(ServerPlayer player, Session session, long tick) {
        session.actor.cancel();
        session.endpoint = null;
        session.firstMovingHold = -1;
        session.input.cutShimmy();
        if (session.mirrored && session.connection == player.connection && session.published < tick) {
            session.publish(player, tick);
        }
    }

    public static void invalidate(ServerPlayer player) {
        SESSIONS.remove(player);
    }

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void changeLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) unenroll(level);
    }
}
