package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** Mirrors only server-confirmed arcs. Local input/contact cannot start an authoritative kick. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class WallJumpClient {
    private static LocalPlayer local;
    private static WallJumpRoutes.Route route;
    private static NovalisWallJump mirror = new NovalisWallJump();
    private static long epoch = -1;
    private static long serial = -1;
    private static long lastFrame = -1;
    private static long ledgeAppliedTick = -1;
    private static int receivedTick;
    private static int reconciledTick = -1;
    private static int mirroredTick = -1;
    private static boolean moved;
    private static boolean serverArc;
    private static boolean competingTravel;
    private static Vec3 expectedFeet;
    private static final WallJumpPoseState POSE = new WallJumpPoseState();
    private static ClientPacketListener poseConnection;

    /** One slot (0x23) for either wall; side is frozen in body space at the first accepted arc frame. */
    public record Pose(int side, int age, boolean pushingOff) {}

    static {
        WallJumpTraversal.installPrediction(WallJumpClient::travel);
        WallJumpNetwork.receiver = WallJumpClient::frame;
    }

    private WallJumpClient() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        sync();
    }

    @SubscribeEvent
    public static void input(MovementInputUpdateEvent event) {
        sync();
        if (epoch < 0 || event.getEntity() != local || !channelReady()) return;
        var game = Minecraft.getInstance();
        boolean enabled = game.screen == null && game.isWindowActive();
        PacketDistributor.sendToServer(new WallJumpNetwork.Input(epoch, ++serial,
                enabled && game.options.keyJump.isDown(), enabled));
    }

    private static boolean channelReady() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(WallJumpNetwork.Input.TYPE)
                && connection.hasChannel(WallJumpNetwork.Frame.TYPE);
    }

    /** A terminal wall frame reconciles feet but has no continuing authority over a later HOLD. */
    public static long activeFrameTick(LocalPlayer player) {
        return current(player) && serverArc ? lastFrame : -1;
    }

    public static boolean movedThisTick(LocalPlayer player) {
        return player == local && mirroredTick == player.tickCount && moved;
    }

    public static @Nullable Pose visiblePose(LocalPlayer player) {
        var client = Minecraft.getInstance();
        return player == local && client.player == player && poseConnection != null
                && client.getConnection() == poseConnection && current(player) && serverArc && mirror.active()
                && !player.onGround() && expectedFeet != null && TriangleMovement.reaches(player.position(), expectedFeet)
                && player.tickCount >= receivedTick && player.tickCount - receivedTick <= 1
                && NovalisWallJumpActor.loaded(player, player.getBoundingBox().inflate(1)) ? POSE.pose() : null;
    }

    public static void clearPoseOnCorrection(ClientPacketListener listener) {
        if (poseConnection == listener) POSE.suppress();
    }

    public static void yieldToLedge(LocalPlayer player, long serverTick) {
        sync();
        if (player != local) return;
        ledgeAppliedTick = Math.max(ledgeAppliedTick, serverTick);
        clearMirror();
    }

    public static boolean hasGlidePriority(LocalPlayer player) {
        sync();
        return player == local && route != null && epoch >= 0 && !competing(player)
                && (current(player) && (serverArc || reconciledTick == player.tickCount)
                    || NovalisWallJumpActor.hasEligibleContact(player, route, mirror.chained()));
    }

    private static boolean current(LocalPlayer player) {
        return player == local && route != null && route == WallJumpRoutes.get(player.level())
                && player.tickCount - receivedTick <= WallJumpTraversal.INPUT_TIMEOUT && !competing(player);
    }

    private static boolean travel(Player player, boolean blocked) {
        if (player != local || route == null) return false;
        competingTravel = blocked || competing(local);
        if (competingTravel
                || local.tickCount - receivedTick > WallJumpTraversal.INPUT_TIMEOUT) {
            clearMirror();
            return false;
        }
        if (!serverArc) return reconciledTick == player.tickCount;
        if (mirroredTick == player.tickCount) return moved;
        if (expectedFeet == null || !TriangleMovement.reaches(player.position(), expectedFeet)) {
            clearMirror();
            return false;
        }
        mirroredTick = player.tickCount;
        // The shared controller may end an arc locally, but false cannot initiate a new takeoff.
        moved = NovalisWallJumpActor.step(player, mirror, route, false, false);
        expectedFeet = player.position();
        return moved;
    }

    private static boolean competing(LocalPlayer player) {
        var client = Minecraft.getInstance();
        return !channelReady() || client.screen != null || !client.isWindowActive()
                || !player.level().tickRateManager().runsNormally()
                || !Rac1ClankNativeCollision.compatible(player) || player.noPhysics || player.hurtTime > 0
                || Rac1GoldBoltClient.movementLocked(player) || WaterworksSlide.suppressBasinContact(player)
                || SwingshotNetwork.ownsClientTravel(player) || CrankNetwork.ownsClientTravel(player)
                || route.competing().test(player);
    }

    private static void frame(Connection source, WallJumpNetwork.Frame update) {
        sync();
        if (local == null || update.actorId() != local.getId() || !update.actor().equals(local.getUUID())) return;
        if (route == null || !update.dimension().equals(local.level().dimension().location())
                || !update.valid(route) || update.epoch() < epoch) {
            KerwanWallJumpTrace.client(local, update, "route, dimension, frame or epoch rejected");
            return;
        }
        if (update.epoch() > epoch) {
            epoch = update.epoch();
            serial = -1;
            lastFrame = -1;
            clearMirror();
            POSE.end();
        }
        if (update.tick() <= lastFrame || update.acknowledged() > serial) {
            KerwanWallJumpTrace.client(local, update, "tick or ack rejected");
            return;
        }
        lastFrame = update.tick();
        receivedTick = local.tickCount;
        var listener = Minecraft.getInstance().getConnection();
        boolean poseSource = listener != null && listener.getConnection() == source;
        if (poseSource && listener != poseConnection) {
            POSE.end();
            poseConnection = listener;
        }
        if (poseSource && !update.active()) POSE.end();
        if (update.tick() <= ledgeAppliedTick) {
            clearMirror();
            return;
        }
        boolean controlled = serverArc || update.active();
        String denied = !controlled ? "idle handshake"
                : competingTravel || competing(local) ? "client inhibited or another owner"
                : !reconcile(update) ? "local endpoint sweep refused" : null;
        if (denied != null) {
            KerwanWallJumpTrace.client(local, update, denied);
            clearMirror();
            return;
        }
        mirror.restore(update.state(), route);
        expectedFeet = local.position();
        serverArc = update.active();
        reconciledTick = local.tickCount;
        if (poseSource && serverArc && !update.grounded()) {
            var face = route.face(update.state().takeoffFace());
            POSE.accept(update.tick(), face.id(), update.state().age(), face.inward(), update.velocity(),
                    update.state().verticalStep(), local.yBodyRot);
        } else {
            POSE.suppress();
        }
        KerwanWallJumpTrace.client(local, update, "mirrored");
    }

    private static boolean reconcile(WallJumpNetwork.Frame update) {
        var level = local.level();
        var body = local.getBoundingBox();
        var delta = update.feet().subtract(local.position());
        var destination = body.move(delta);
        var bounds = body.expandTowards(delta).inflate(.01);
        if (delta.lengthSqr() > 9 || !NovalisWallJumpActor.loaded(local, bounds.inflate(1))
                || !level.noCollision(local, destination)
                || level.containsAnyLiquid(destination.deflate(1e-4))) return false;
        var motion = MovingTriangleViews.movement(level, bounds, body);
        if (!motion.ready() || motion.mesh() == null || motion.mesh().overlaps(destination)) return false;
        var receivers = NovalisMechanismCollision.pieces(level, bounds);
        if (receivers.stream().anyMatch(piece -> piece.overlaps(destination))) return false;
        var shapes = new ArrayList<>(level.getEntityCollisions(local, bounds));
        level.getBlockCollisions(local, bounds).forEach(shapes::add);
        var swept = TriangleMovement.resolve(motion.mesh(), receivers, body, delta, shapes, false, 0).displacement();
        if (!TriangleMovement.reaches(swept, delta)) return false;
        local.setPos(update.feet());
        local.setDeltaMovement(update.velocity());
        local.setOnGround(update.grounded());
        return true;
    }

    private static void clearMirror() {
        mirror.input(null, true, false, false);
        serverArc = false;
        reconciledTick = -1;
        moved = false;
        expectedFeet = null;
        POSE.suppress();
    }

    private static void sync() {
        var player = Minecraft.getInstance().player;
        var current = player == null ? null : WallJumpRoutes.get(player.level());
        if (local == player && route == current) return;
        local = player;
        route = current;
        if (route != null) mirror = new NovalisWallJump(route.collision().blocksPerSourceUnit());
        epoch = -1;
        serial = -1;
        lastFrame = -1;
        ledgeAppliedTick = -1;
        mirroredTick = -1;
        competingTravel = false;
        clearMirror();
        POSE.end();
        poseConnection = null;
    }
}
