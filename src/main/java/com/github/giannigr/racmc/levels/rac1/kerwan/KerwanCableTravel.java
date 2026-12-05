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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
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

    private record Course(TriangleMesh mesh, List<Route> routes) {}

    private static final class Rider {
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
        if (rider.route != null && (rider.expectedFeet == null
                || !TriangleMovement.reaches(feet, rider.expectedFeet))) {
            stop(player, rider, Vec3.ZERO);
            return;
        }
        if (!(player.connection instanceof Rac1ClankConnectionAccess access)
                || access.racmc$clankAwaitingTeleport()) return;
        if (rider.route == null) {
            if (now < rider.regrabAfter || player.onGround() || Math.abs(motion.y) < EPSILON
                    || !grab(player, course, rider, motion, now)) return;
        } else {
            Vec3 velocity = advance(player, course.mesh(), rider);
            if (velocity != null) stop(player, rider, velocity);
            else if (++rider.poseTicks == GRAB_BLEND_TICKS) pose(player, KerwanCablePose.SLIDE);
        }
        rider.controlledTick = now;
        rider.expectedFeet = rider.lastFeet = player.position();
        if (!TriangleMovement.reaches(feet, player.position())) sync(player, rider);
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
            if (!TriangleMovement.reaches(player.position().subtract(feet), align)) return false;
            rider.route = route;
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

    /** Null continues the ride. Any other result surrenders control with that native velocity. */
    private static Vec3 advance(ServerPlayer player, TriangleMesh mesh, Rider rider) {
        var route = rider.route;
        player.setDeltaMovement(Vec3.ZERO);
        for (int step = 0; step < SUBSTEPS; step++) {
            if (rider.progress < route.length()) {
                double to = Math.min(route.length(), rider.progress + rider.speed);
                Vec3 movement = route.railFeet(to).subtract(player.position());
                if (!move(player, mesh, movement, movement)) return Vec3.ZERO;
                rider.progress = to;
                rider.speed = Math.min(CRUISE, rider.speed + ACCELERATION);
            } else {
                if (!KerwanCableSpace.landingReady(player, route.landing())) return Vec3.ZERO;
                if (rider.exitStep == 0) ((KerwanCablePose) player).racmc$cableHeading(Float.NaN);
                var exit = route.exit().get(rider.exitStep++);
                if (!move(player, mesh, exit.request(), exit.accepted())) return Vec3.ZERO;
                if (rider.exitStep == route.exit().size()) return exit.accepted().scale(SUBSTEPS);
            }
        }
        player.resetFallDistance();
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
        rider.regrabAfter = player.serverLevel().getGameTime() + (REGRAB_SOURCE_STEPS + SUBSTEPS - 1) / SUBSTEPS;
        pose(player, KerwanCablePose.IDLE);
        player.resetFallDistance();
        player.setDeltaMovement(velocity);
        player.hurtMarked = true;
    }

    private static void sync(ServerPlayer player, Rider rider) {
        // This transmits an already accepted position; it never supplies movement or bypasses a sweep.
        rider.syncingPosition = true;
        try {
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(),
                    player.getXRot(), Set.of());
        } finally {
            rider.syncingPosition = false;
        }
    }

    public static boolean ownsTravel(ServerPlayer player) {
        var rider = RIDERS.get(player);
        return rider != null && course(player) != null
                && (rider.route != null || rider.controlledTick == player.serverLevel().getGameTime());
    }

    public static ServerboundMovePlayerPacket authoritativePacket(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        return ownsTravel(player) ? new ServerboundMovePlayerPacket.PosRot(player.getX(), player.getY(), player.getZ(),
                packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()), player.onGround()) : packet;
    }

    public static void attack(ServerPlayer player) {
        if (course(player) == null || player.swinging || ownsTravel(player)) return;
        RIDERS.computeIfAbsent(player, ignored -> new Rider()).attackTick = player.serverLevel().getGameTime();
    }

    public static void teleport(ServerPlayer player) {
        var rider = RIDERS.get(player);
        if (rider != null && !rider.syncingPosition) invalidate(player);
    }

    private static void invalidate(ServerPlayer player) {
        if (RIDERS.remove(player) != null) pose(player, KerwanCablePose.IDLE);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && COURSES.remove(level) != null) {
            level.players().forEach(KerwanCableTravel::invalidate);
        }
    }
}
