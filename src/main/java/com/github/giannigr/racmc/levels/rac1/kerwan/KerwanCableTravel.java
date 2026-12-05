package com.github.giannigr.racmc.levels.rac1.kerwan;

import static com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout.*;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableNetwork.Update;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Owns live server cable travel only while the matching original Kerwan instance is attached. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class KerwanCableTravel {
    private static final int REGRAB_SOURCE_STEPS = 8;
    // Native presentation blend; the source grab and ride slots remain distinct.
    private static final int GRAB_BLEND_TICKS = 6;
    private static final Map<ServerLevel, Course> COURSES = new WeakHashMap<>();
    private static final Map<ServerPlayer, Rider> RIDERS = new WeakHashMap<>();
    // The tracker can run after a stopped ride has already been removed.
    private static final Set<ServerPlayer> OBSERVER_RELEASES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final AtomicLong OWNER_EPOCH = new AtomicLong();
    private static final Set<RelativeMovement> KEEP_LOOK = Set.of(RelativeMovement.Y_ROT, RelativeMovement.X_ROT);

    private record Course(TriangleMesh mesh, List<Route> routes) {}

    static final class Rider {
        private Course course;
        Route route;
        Vec3 lastFeet;
        Vec3 expectedFeet;
        double progress;
        double speed;
        int exitStep;
        int poseTicks;
        long regrabAfter;
        long controlledTick = Long.MIN_VALUE;
        long lastTick = Long.MIN_VALUE;
        long attackTick = Long.MIN_VALUE;
        boolean syncingPosition;
        boolean sendingRelease;
        boolean releasedOwner;
        long ownerEpoch;
        long ownerStep;
        int entryTeleport;

        boolean slideNow() {
            return ++poseTicks == GRAB_BLEND_TICKS;
        }
    }

    private KerwanCableTravel() {}

    public static void attach(Level level, TriangleMesh mesh, List<Route> routes) {
        if (level instanceof ServerLevel server && KerwanLevel.LEVEL.equals(level.dimension())) {
            COURSES.put(server, new Course(mesh, List.copyOf(routes)));
        }
    }

    private static Course course(ServerPlayer player) {
        var course = COURSES.get(player.serverLevel());
        return course != null && LevelTriangleMeshes.get(player.level()).orElse(null) == course.mesh() ? course : null;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void tick(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var course = course(player);
        if (course == null) {
            var rider = RIDERS.get(player);
            if (rider != null && rider.route != null && rider.ownerEpoch != 0) stop(player, rider, Vec3.ZERO);
            invalidate(player);
            return;
        }
        if (!player.serverLevel().tickRateManager().runsNormally()) return;
        long now = player.serverLevel().getGameTime();
        var rider = RIDERS.computeIfAbsent(player, ignored -> new Rider());
        if (rider.lastTick == now) return;
        rider.lastTick = now;
        Vec3 feet = player.position();
        Vec3 motion = rider.lastFeet == null ? player.getDeltaMovement() : feet.subtract(rider.lastFeet);
        rider.lastFeet = feet;
        if (!eligible(player)) {
            if (rider.route != null) stop(player, rider, Vec3.ZERO);
            return;
        }
        if (rider.route != null && (!course.equals(rider.course) || rider.expectedFeet == null
                || !TriangleMovement.reaches(feet, rider.expectedFeet))) {
            stop(player, rider, Vec3.ZERO);
            return;
        }
        if (!(player.connection instanceof Rac1ClankConnectionAccess access)
                || access.racmc$clankAwaitingTeleport()) return;
        boolean entering = rider.route == null;
        boolean negotiatedRide = !entering && rider.ownerEpoch != 0;
        if (entering) {
            if (now < rider.regrabAfter || player.onGround() || Math.abs(motion.y) < EPSILON
                    || !grab(player, course, rider, motion, now)) return;
        } else {
            player.setDeltaMovement(Vec3.ZERO);
            Vec3 velocity = advance(rider, player::position,
                    (requested, accepted) -> move(player, course.mesh(), requested, accepted)
                            && RIDERS.get(player) == rider,
                    () -> KerwanCableSpace.landingReady(player, rider.route.landing()),
                    () -> ((KerwanCablePose) player).racmc$cableHeading(Float.NaN));
            if (RIDERS.get(player) != rider) return; // A real teleport during a movement callback won.
            if (velocity != null) stop(player, rider, velocity);
            else {
                player.resetFallDistance();
                if (rider.slideNow()) pose(player, KerwanCablePose.SLIDE);
            }
        }
        rider.controlledTick = now;
        rider.expectedFeet = rider.lastFeet = player.position();
        if (entering && player.connection.hasChannel(Update.TYPE)) {
            rider.ownerEpoch = OWNER_EPOCH.incrementAndGet();
            rider.ownerStep = 0;
            // Pre runs inside doTick, before the listener's final absMoveTo(firstGood).
            rebaseAcceptedPosition(player);
            if (RIDERS.get(player) == rider) sync(player, rider, KEEP_LOOK);
        } else if (negotiatedRide) {
            if (rider.route != null) {
                rebaseAcceptedPosition(player);
                if (RIDERS.get(player) != rider) return;
                rider.ownerStep++;
                player.connection.send(ownerUpdate(player, rider));
            }
        } else if (!TriangleMovement.reaches(feet, player.position())) {
            sync(player, rider, Set.of());
        }
    }

    static void rebaseAcceptedPosition(ServerPlayer player) {
        // Keep the accepted feet through doTick and keep inbound look packets zero-displacement.
        player.connection.resetPosition();
        // The owner may send no movement packet to advance vanilla's distance-manager origin.
        if (!SectionPos.of(player).equals(player.getLastSectionPos())) {
            player.serverLevel().getChunkSource().move(player);
        }
    }

    private static boolean grab(ServerPlayer player, Course course, Rider rider, Vec3 motion, long now) {
        boolean attack = rider.attackTick == now || rider.attackTick == now - 1;
        rider.attackTick = Long.MIN_VALUE;
        Vec3 feet = player.position();
        Vec3 hand = feet.add(handOffset(Vec3.directionFromRotation(0, player.getYRot())));
        for (var route : course.routes()) {
            var delta = feet.subtract(route.entry());
            if (delta.horizontalDistanceSqr() > 2.25 || delta.y < -.15 || delta.y > 1.65) continue;
            double progress = contact(route, hand, attack);
            Vec3 align = grabAlignment(player, course.mesh(), route, progress);
            if (align == null) {
                double centered = contactBelowEntry(route, feet, attack);
                if (centered == progress) continue;
                progress = centered;
                align = grabAlignment(player, course.mesh(), route, progress);
                if (align == null) continue;
            }
            if (!KerwanCableSpace.landingReady(player, route.landing())) return false;
            player.move(MoverType.SELF, align);
            if (RIDERS.get(player) != rider || !TriangleMovement.reaches(player.position().subtract(feet), align)) return false;
            rider.course = course;
            rider.route = route;
            rider.releasedOwner = false;
            OBSERVER_RELEASES.remove(player);
            rider.progress = progress;
            rider.speed = Math.clamp(motion.dot(route.direction()) * .5 / SUBSTEPS, 0, CRUISE);
            rider.exitStep = rider.poseTicks = 0;
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            var downhill = route.direction();
            ((KerwanCablePose) player).racmc$cableHeading((float) Math.toDegrees(Math.atan2(-downhill.x, downhill.z)));
            pose(player, KerwanCablePose.GRAB);
            return true;
        }
        return false;
    }

    private static Vec3 grabAlignment(ServerPlayer player, TriangleMesh mesh, Route route, double progress) {
        if (progress < 0 || progress > ENTRY_PROGRESS) return null;
        Vec3 align = route.railFeet(progress).subtract(player.position());
        return align.lengthSqr() <= 1.75 * 1.75
                && KerwanCableSpace.accepts(player, mesh, player.getBoundingBox(), align, align) ? align : null;
    }

    @FunctionalInterface
    interface CableMove {
        boolean accept(Vec3 requested, Vec3 accepted);
    }

    /** Null continues the ride. Any other result surrenders control with that native velocity. */
    static Vec3 advance(Rider rider, Supplier<Vec3> feet, CableMove move, BooleanSupplier landingReady,
                        Runnable clearHeading) {
        var route = rider.route;
        for (int step = 0; step < SUBSTEPS; step++) {
            if (rider.progress < route.length()) {
                double to = Math.min(route.length(), rider.progress + rider.speed);
                Vec3 movement = route.railFeet(to).subtract(feet.get());
                if (!move.accept(movement, movement)) return Vec3.ZERO;
                rider.progress = to;
                rider.speed = Math.min(CRUISE, rider.speed + ACCELERATION);
            } else {
                if (!landingReady.getAsBoolean()) return Vec3.ZERO;
                if (rider.exitStep == 0) clearHeading.run();
                var exit = route.exit().get(rider.exitStep++);
                if (!move.accept(exit.request(), exit.accepted())) return Vec3.ZERO;
                if (rider.exitStep == route.exit().size()) return exit.accepted().scale(SUBSTEPS);
            }
        }
        return null;
    }

    private static boolean move(ServerPlayer player, TriangleMesh mesh, Vec3 requested, Vec3 accepted) {
        Vec3 feet = player.position();
        if (!KerwanCableSpace.accepts(player, mesh, player.getBoundingBox(), requested, accepted)) return false;
        player.move(MoverType.SELF, accepted);
        return TriangleMovement.reaches(player.position().subtract(feet), accepted);
    }

    private static boolean eligible(ServerPlayer player) {
        var box = player.getBoundingBox();
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isPassenger()
                && !player.isVehicle() && !player.isSleeping() && !player.getAbilities().flying && !player.noPhysics
                && !player.isFallFlying() && !player.isUsingItem() && !player.isInWater() && !player.isInLava()
                && player.getPose() == Pose.STANDING && Math.abs(box.getXsize() - .6) < EPSILON
                && Math.abs(box.getYsize() - 1.8) < EPSILON && player.hurtTime == 0
                && player.getCamera() == player && player.inventoryMenu == player.containerMenu
                && Float.isFinite(player.getYRot()) && Float.isFinite(player.getXRot())
                && !Rac1GoldBoltStage.blocks(player) && !Rac1ClankRuntime.ownsTravel(player)
                && !SwingshotServer.replacesTravel(player) && !CrankServer.ownsTravel(player) && !WrenchActions.busy(player)
                && player.getInventory().contains(stack -> stack.is(RacMcItems.OMNIWRENCH.get()));
    }

    private static void pose(ServerPlayer player, int phase) {
        var pose = (KerwanCablePose) player;
        if (phase == KerwanCablePose.IDLE) pose.racmc$cableHeading(Float.NaN);
        pose.racmc$cablePose(phase);
    }

    private static void stop(ServerPlayer player, Rider rider, Vec3 velocity) {
        rider.route = null;
        rider.course = null;
        rider.regrabAfter = player.serverLevel().getGameTime() + (REGRAB_SOURCE_STEPS + SUBSTEPS - 1) / SUBSTEPS;
        pose(player, KerwanCablePose.IDLE);
        player.resetFallDistance();
        player.setDeltaMovement(velocity);
        if (rider.ownerEpoch == 0) {
            player.hurtMarked = true;
        } else if (player.connection.isAcceptingMessages()) {
            rider.releasedOwner = true;
            rider.sendingRelease = true;
            try {
                sync(player, rider, KEEP_LOOK);
            } finally {
                rider.sendingRelease = false;
            }
            rebaseAcceptedPosition(player);
        }
        rider.ownerEpoch = 0;
    }

    public static ClientboundBundlePacket releaseBaseline(ServerPlayer player, ClientboundPlayerPositionPacket baseline) {
        // The absolute position clears client velocity. Restore exit momentum in the same owner bundle.
        var bundle = new ClientboundBundlePacket(List.of(baseline, new ClientboundSetEntityMotionPacket(player)));
        OBSERVER_RELEASES.add(player);
        return bundle;
    }

    public static void sendObserverRelease(ServerPlayer player, Consumer<Packet<?>> broadcast) {
        // At the vanilla motion send point, a real hurtMarked update already covers both recipients.
        if (OBSERVER_RELEASES.remove(player) && !player.hurtMarked) {
            broadcast.accept(new ClientboundSetEntityMotionPacket(player));
        }
    }

    private static Update ownerUpdate(ServerPlayer player, Rider rider) {
        return new Update(player.getId(), player.getUUID(), rider.ownerEpoch, rider.entryTeleport,
                rider.ownerStep, player.position(), player.getDeltaMovement(), player.onGround(), KerwanCablePose.of(player));
    }

    public static Update entryUpdate(ServerPlayer player, int teleport) {
        var rider = RIDERS.get(player);
        if (rider == null || !rider.syncingPosition || rider.ownerEpoch == 0 || rider.ownerStep != 0) return null;
        rider.entryTeleport = teleport;
        return ownerUpdate(player, rider);
    }

    private static void sync(ServerPlayer player, Rider rider, Set<RelativeMovement> relatives) {
        // This transmits an already accepted position; it never supplies movement or bypasses a sweep.
        rider.syncingPosition = true;
        try {
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(),
                    player.getXRot(), relatives);
        } finally {
            rider.syncingPosition = false;
        }
    }

    public static boolean sendingRelease(ServerPlayer player) {
        var rider = RIDERS.get(player);
        return rider != null && rider.sendingRelease;
    }

    public static boolean replacesClientTravel(Player player) {
        return player instanceof KerwanCableLocalOwner owner ? owner.racmc$cableOwnsTravel()
                : KerwanCablePose.of(player) != KerwanCablePose.IDLE;
    }

    public static boolean ownsTravel(ServerPlayer player) {
        var rider = RIDERS.get(player);
        return rider != null && course(player) != null
                && (rider.route != null || rider.controlledTick == player.serverLevel().getGameTime());
    }

    public static ServerboundMovePlayerPacket authoritativePacket(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        if (!ownsTravel(player)) return packet;
        var rider = RIDERS.get(player);
        // The native pending teleport rejects older input. Once its ACK arrives, the next real movement wins,
        // including a PosRot received during the release tick while server-side travel is still suppressed.
        if (rider.releasedOwner) return packet;
        float yaw = packet.getYRot(player.getYRot());
        float pitch = packet.getXRot(player.getXRot());
        return rider.ownerEpoch != 0 ? new ServerboundMovePlayerPacket.Rot(yaw, pitch, player.onGround())
                : new ServerboundMovePlayerPacket.PosRot(player.getX(), player.getY(), player.getZ(), yaw, pitch, player.onGround());
    }

    public static void attack(ServerPlayer player) {
        if (course(player) == null || player.swinging || ownsTravel(player)) return;
        RIDERS.computeIfAbsent(player, ignored -> new Rider()).attackTick = player.serverLevel().getGameTime();
    }

    public static void teleport(ServerPlayer player) {
        var rider = RIDERS.get(player);
        if (rider != null && rider.syncingPosition) return;
        OBSERVER_RELEASES.remove(player);
        invalidate(player);
    }

    private static void invalidate(ServerPlayer player) {
        if (RIDERS.remove(player) != null) pose(player, KerwanCablePose.IDLE);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            OBSERVER_RELEASES.remove(player);
            invalidate(player);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && COURSES.remove(level) != null) {
            OBSERVER_RELEASES.removeIf(player -> player.serverLevel() == level);
            level.players().forEach(KerwanCableTravel::invalidate);
        }
    }
}
