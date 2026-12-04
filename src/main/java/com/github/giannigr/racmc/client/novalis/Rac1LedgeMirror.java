package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Phase;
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
    private static Frame current;
    private static Frame applied;
    private static long rejectedEpoch;
    private static long serial = -1;
    private static long received;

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
        PacketDistributor.sendToServer(new Rac1LedgeNetwork.Input(current.epoch(), ++serial,
                keys.keyJump.isDown(), keys.keyShift.isDown(), keys.keyDown.isDown()));
        if (applied != null && applied.phase() == Phase.HOLD && current.phase() == Phase.HOLD
                && age() <= Rac1LedgeNetwork.TIMEOUT && compatible()) {
            event.getInput().shiftKeyDown = false; // Crouch is the drop command; retain the standing collision box.
        }
    }

    private static void accept(Frame frame) {
        sync();
        if (local == null || connection == null || !frame.valid() || frame.actorId() != local.getId()
                || !frame.actor().equals(local.getUUID()) || !frame.dimension().equals(local.level().dimension().location())
                || !NovalisCollisionClient.matchesAttached(local.clientLevel, connection.getConnection(), frame.geometry())
                || frame.epoch() <= rejectedEpoch || current != null && !frame.follows(current)) return;
        if (current == null || frame.epoch() != current.epoch()) {
            if (frame.phase() != Phase.IDLE || frame.acknowledged() != -1) return;
            serial = -1;
            applied = null;
        }
        if (frame.acknowledged() > serial) return;
        current = frame;
        received = local.level().getGameTime();
        if (frame.phase() == Phase.IDLE) applied = null;
    }

    private static boolean travel(Player player, boolean replaced) {
        sync();
        if (player != local) return false;
        if (replaced) {
            applied = null;
            return false;
        }
        if (!ready() || current.phase() == Phase.IDLE
                || age() < 0 || age() > Rac1LedgeNetwork.TIMEOUT || !compatible()) return false;
        if (current.phase() == Phase.RELEASE && (applied == null || applied.phase() != Phase.HOLD)) return false;
        var delta = current.feet().subtract(local.position());
        // Never replay an old correction to undo independent movement.
        if ((current == applied && !delta.equals(Vec3.ZERO)) || delta.lengthSqr() > 2.25) return false;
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
                || current.onGround() && !TriangleMovement.supported(mesh, target)) return false;
        var shapes = new ArrayList<>(level.getEntityCollisions(local, sweep));
        level.getBlockCollisions(local, sweep).forEach(shapes::add);
        var pieces = NovalisMechanismCollision.pieces(level, sweep);
        if (pieces.stream().anyMatch(piece -> piece.overlaps(target))
                || !TriangleMovement.reaches(TriangleMovement.resolve(mesh, pieces, body, delta, shapes, false, 0)
                        .displacement(), delta)) return false;
        local.setPos(current.feet());
        local.setOnGround(current.onGround());
        local.setDeltaMovement(Vec3.ZERO);
        applied = current;
        return true;
    }

    private static boolean compatible() {
        return !local.noPhysics && local.hurtTime == 0 && local.getPose() == Pose.STANDING
                && Rac1ClankNativeCollision.compatible(local)
                && !SwingshotNetwork.ownsClientTravel(local) && !CrankNetwork.ownsClientTravel(local)
                && KerwanCablePose.of(local) == KerwanCablePose.IDLE && !WallJumpClient.hasContactPriority(local)
                && !Rac1GoldBoltClient.movementLocked(local) && !WaterworksSlide.suppressBasinContact(local);
    }

    private static long age() {
        return local.level().getGameTime() - received;
    }

    private static boolean ready() {
        return local != null && connection != null && current != null && current.epoch() > rejectedEpoch
                && connection.hasChannel(Rac1LedgeNetwork.Input.TYPE) && connection.hasChannel(Rac1LedgeNetwork.Frame.TYPE)
                && NovalisCollisionClient.matchesAttached(local.clientLevel, connection.getConnection(), current.geometry());
    }

    public static void serverCorrection(ClientPacketListener listener) {
        sync();
        if (listener == connection && current != null) {
            rejectedEpoch = current.epoch();
            current = applied = null;
        }
    }

    private static void sync() {
        var game = Minecraft.getInstance();
        if (game.player == local && game.getConnection() == connection) return;
        boolean sameConnection = game.getConnection() == connection;
        if (current != null) rejectedEpoch = current.epoch();
        if (!sameConnection) rejectedEpoch = 0;
        current = applied = null;
        serial = -1;
        local = game.player;
        connection = game.getConnection();
    }
}
