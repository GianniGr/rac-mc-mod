package com.github.giannigr.racmc.presentation.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Channel;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpClient;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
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
    private static Channel channel = Channel.BASE;

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent
        private static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                Rac1LedgeTraversal.installMirror(Rac1LedgeMirror::travel);
                Rac1LedgeNetwork.receiveOnClient(Rac1LedgeMirror::accept);
            });
        }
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
        PacketDistributor.sendToServer(channel.encode(controls, held ? playback.appliedHoldTick() : -1,
                keys.keyUp.isDown(), keys.keyLeft.isDown(), keys.keyRight.isDown()));
        if (held) {
            event.getInput().shiftKeyDown = false; // Crouch is the drop command; retain the standing collision box.
        }
    }

    private static void accept(Connection source, Frame frame, Channel offered) {
        sync();
        if (connection == null || connection.getConnection() != source || !supports(offered)
                || !frame.valid() || !matchesLocal(frame) || frame.epoch() <= rejectedEpoch) return;
        var current = playback.current();
        boolean opensEpoch = current == null || frame.epoch() != current.epoch();
        if (!opensEpoch && offered != channel) return;
        playback.arbitrate(!compatible() || wallBlocks(frame));
        if (!playback.receive(frame, serial)) return;
        if (opensEpoch) {
            serial = -1;
            channel = offered;
        }
        received = local.level().getGameTime();
    }

    private static boolean travel(Player player, boolean replaced) {
        sync();
        if (player != local) return false;
        boolean ready = ready();
        boolean blocked = replaced || ready && (!compatible() || wallBlocks(playback.current()));
        playback.arbitrate(blocked);
        if (blocked) return false;
        if (!ready || age() < 0 || age() > Rac1LedgeNetwork.TIMEOUT) {
            playback.retire();
            return false;
        }
        var endpoint = playback.endpoint(local.position());
        if (endpoint == null) return false;
        if (WallJumpClient.movedThisTick(local)) return true;
        if (!apply(endpoint)) {
            playback.retire();
            return false;
        }
        playback.applied(endpoint);
        WallJumpClient.yieldToLedge(local, endpoint.tick());
        return true;
    }

    public static boolean hasGlidePriority(LocalPlayer player) {
        sync();
        return player == local && ready() && compatible() && age() >= 0 && age() <= Rac1LedgeNetwork.TIMEOUT
                && playback.current().phase() == Rac1LedgeNetwork.Phase.HOLD && !wallBlocks(playback.current())
                && playback.usable();
    }

    private static boolean wallBlocks(Frame frame) {
        return Rac1LedgePlayback.wallBlocks(frame, WallJumpClient.activeFrameTick(local));
    }

    private static boolean apply(Frame endpoint) {
        var delta = endpoint.feet().subtract(local.position());
        if (delta.lengthSqr() > 2.25) return false;
        var body = local.getBoundingBox();
        var baked = LevelTriangleMeshes.baked(local.clientLevel);
        if (baked == null || endpoint.onGround() && !TriangleMovement.supported(baked, body.move(delta))
                || !Rac1LedgeProbe.clearTravel(local, body, delta)) return false;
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
                && !Rac1GoldBoltClient.movementLocked(local) && !WaterworksSlide.suppressBasinContact(local);
    }

    private static long age() {
        return local.level().getGameTime() - received;
    }

    private static boolean ready() {
        var current = playback.current();
        return current != null && current.epoch() > rejectedEpoch && matchesLocal(current)
                && supports(channel);
    }

    private static boolean supports(Channel offered) {
        return Channel.negotiate(offered == Channel.SHIMMY, connection::hasChannel) == offered;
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
        channel = Channel.BASE;
        serial = -1;
        local = game.player;
        connection = game.getConnection();
    }
}
