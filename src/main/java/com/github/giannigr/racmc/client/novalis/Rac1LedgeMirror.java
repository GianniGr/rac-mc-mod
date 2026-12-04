package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.crank.CrankNetwork;
import com.github.giannigr.racmc.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.novalis.traversal.WallJumpClient;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.swingshot.SwingshotNetwork;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Mirrors only accepted local endpoints; no client ledge detection, movement prediction or pose authority. */
@SuppressWarnings({"deprecation", "removal"})
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1LedgeMirror {
    private static LocalPlayer local;
    private static ClientPacketListener connection;
    private static Rac1LedgePlayback playback = new Rac1LedgePlayback();
    private static long rejectedEpoch;
    private static long serial = -1;
    private static long received;
    private static boolean shimmyChannel;

    static {
        Rac1LedgeTraversal.installMirror(Rac1LedgeMirror::travel);
        Rac1LedgeNetwork.receiveOnClient(Rac1LedgeMirror::accept);
    }

    private Rac1LedgeMirror() {}

    @SubscribeEvent
    public static void input(MovementInputUpdateEvent event) {
        sync();
        if (event.getEntity() != local || !ready() || age() > 40 || age() < 0) return;
        var game = Minecraft.getInstance();
        if (game.screen != null || !game.isWindowActive()) return;
        // Use the physical controls before any movement owner filters the vanilla input.
        var keys = game.options;
        var frame = playback.current();
        var controls = new Rac1LedgeNetwork.Input(frame.epoch(), ++serial,
                keys.keyJump.isDown(), keys.keyShift.isDown(), keys.keyDown.isDown());
        boolean held = playback.holding() && age() <= Rac1LedgeNetwork.TIMEOUT && compatible();
        if (shimmyChannel && held
                && connection.hasChannel(Rac1LedgeNetwork.ShimmyInput.TYPE)) {
            PacketDistributor.sendToServer(new Rac1LedgeNetwork.ShimmyInput(controls, playback.appliedHoldTick(),
                    keys.keyUp.isDown(), keys.keyLeft.isDown(), keys.keyRight.isDown()));
        } else {
            PacketDistributor.sendToServer(controls);
        }
        if (held) {
            event.getInput().shiftKeyDown = false; // Crouch is the drop command; retain the standing collision box.
        }
    }

    private static void accept(Frame frame, boolean shimmy) {
        sync();
        if (!frame.valid() || !matchesLocal(frame) || frame.epoch() <= rejectedEpoch) return;
        var current = playback.current();
        boolean opensEpoch = current == null || frame.epoch() != current.epoch();
        if (!opensEpoch && shimmy != shimmyChannel) return;
        if (!compatible()) playback.arbitrate(true);
        if (!playback.receive(frame, serial)) return;
        if (opensEpoch) {
            serial = -1;
            shimmyChannel = shimmy;
        }
        received = local.level().getGameTime();
    }

    private static boolean travel(Player player, boolean replaced) {
        sync();
        if (player != local) return false;
        boolean ready = ready();
        boolean blocked = replaced || ready && !compatible();
        playback.arbitrate(blocked);
        if (blocked) return false;
        if (!ready || age() < 0 || age() > Rac1LedgeNetwork.TIMEOUT) {
            playback.retire();
            return false;
        }
        var endpoint = playback.endpoint(local.position());
        if (endpoint == null) return false;
        if (!apply(endpoint)) {
            playback.retire();
            return false;
        }
        playback.applied(endpoint);
        return true;
    }

    private static boolean apply(Frame endpoint) {
        var delta = endpoint.feet().subtract(local.position());
        if (delta.lengthSqr() > 2.25) return false;
        var level = local.clientLevel;
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        var body = local.getBoundingBox();
        var target = body.move(delta);
        var sweep = body.expandTowards(delta);
        var chunks = sweep.inflate(1);
        if (!level.hasChunksAt(BlockPos.containing(chunks.minX, chunks.minY, chunks.minZ),
                BlockPos.containing(chunks.maxX, chunks.maxY, chunks.maxZ))
                || !level.getWorldBorder().isWithinBounds(sweep) || level.containsAnyLiquid(sweep.deflate(1e-6))
                || mesh.overlaps(target) || !level.noCollision(local, target)
                || endpoint.onGround() && !TriangleMovement.supported(mesh, target)) return false;
        var shapes = new ArrayList<>(level.getEntityCollisions(local, sweep));
        level.getBlockCollisions(local, sweep).forEach(shapes::add);
        var pieces = NovalisMechanismCollision.pieces(level, sweep);
        if (pieces.stream().anyMatch(piece -> piece.overlaps(target))
                || !TriangleMovement.reaches(TriangleMovement.resolve(mesh, pieces, body, delta, shapes, false, 0)
                        .displacement(), delta)) return false;
        local.setPos(endpoint.feet());
        local.setOnGround(endpoint.onGround());
        local.setDeltaMovement(Vec3.ZERO);
        return true;
    }

    private static boolean compatible() {
        return !local.noPhysics && local.hurtTime == 0 && local.getPose() == Pose.STANDING
                && Rac1ClankNativeCollision.compatible(local)
                && !SwingshotNetwork.ownsClientTravel(local) && !CrankNetwork.ownsClientTravel(local)
                && KerwanCablePose.of(local) == KerwanCablePose.IDLE
                && !WallJumpClient.hasCurrentMirror(local) && !WallJumpClient.hasContactPriority(local)
                && !Rac1GoldBoltClient.movementLocked(local) && !WaterworksSlide.suppressBasinContact(local);
    }

    private static long age() {
        return local.level().getGameTime() - received;
    }

    private static boolean ready() {
        var current = playback.current();
        return current != null && current.epoch() > rejectedEpoch && matchesLocal(current)
                && connection.hasChannel(Rac1LedgeNetwork.Input.TYPE) && connection.hasChannel(Rac1LedgeNetwork.Frame.TYPE);
    }

    private static boolean matchesLocal(Frame frame) {
        return local != null && connection != null && frame.actorId() == local.getId()
                && frame.actor().equals(local.getUUID()) && frame.dimension().equals(local.level().dimension().location())
                && NovalisCollisionClient.matchesAttached(local.clientLevel, connection.getConnection(), frame.geometry());
    }

    public static void serverCorrection(ClientPacketListener listener) {
        sync();
        var current = playback.current();
        if (listener == connection && current != null) {
            rejectedEpoch = current.epoch();
            playback.clear();
        }
    }

    private static void sync() {
        var game = Minecraft.getInstance();
        if (game.player == local && game.getConnection() == connection) return;
        boolean sameConnection = game.getConnection() == connection;
        var current = playback.current();
        if (current != null) rejectedEpoch = current.epoch();
        if (!sameConnection) rejectedEpoch = 0;
        playback = new Rac1LedgePlayback();
        shimmyChannel = false;
        serial = -1;
        local = game.player;
        connection = game.getConnection();
    }
}
