package com.github.giannigr.racmc.client.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.novalis.Rac1LevelDisplay;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.MovingTriangleViews;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.rilgar.buttons.RilgarButtonNetwork;
import com.github.giannigr.racmc.rilgar.buttons.RilgarButtonView;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons.FrameStamp;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;

/** Rebuilds the shared collision and draw frame from one phase and a verified local lease. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RilgarButtonClient {
    private static final AtomicLong WATCH = new AtomicLong();
    private static Binding current;

    private RilgarButtonClient() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent
        private static void setup(FMLClientSetupEvent event) {
            RilgarButtonNetwork.receiveWith(RilgarButtonClient::receive);
        }
    }

    public static void attach(ClientLevel level, Optional<RilgarButtonGeometry.Prepared> prepared) {
        clear();
        if (prepared.isEmpty()) return;
        var data = prepared.orElseThrow();
        if (!RilgarRaceCourse.LEVEL.equals(level.dimension())
                || LevelTriangleMeshes.get(level).orElse(null) != data.baked() || data.pairs().size() != 2) {
            return;
        }
        current = new Binding(level, data);
        MovingTriangleViews.attach(level, current.provider);
    }

    public static @Nullable Matrix4dc artPose(ClientLevel level, int placement) {
        var replica = current;
        if (replica == null || replica.level != level || !replica.admitted()) return null;
        for (var view : replica.views.values()) {
            if (!view.binding().installed() || !replica.loaded(view)) continue;
            for (var part : view.binding().parts()) {
                if (part.row() == placement) return part.surface().worldDrawMatrix();
            }
        }
        return null;
    }

    private static void receive(Player recipient, RilgarButtonNetwork.Snapshot packet) {
        if (!Minecraft.getInstance().isSameThread()) return;
        var replica = current;
        if (!(recipient instanceof LocalPlayer) || replica == null || recipient.level() != replica.level
                || !replica.admitted() || packet.watch() != replica.watch
                || replica.generation != 0 && replica.generation != packet.generation()) return;
        var stamp = packet.stamp();
        var previous = replica.views.get(stamp.plateRow());
        if (previous == null || packet.revision() <= previous.revision()
                || previous.revision() != 0 && stamp.acceptedStep() < previous.binding().acceptedStep()) return;
        RilgarFloorButtons.reconstruct(replica.data, stamp).ifPresent(frame -> {
            replica.generation = packet.generation();
            replica.views.put(stamp.plateRow(), RilgarButtonView.of(frame, packet.generation(), packet.revision(),
                    replica.reservations.get(stamp.plateRow())));
        });
    }

    @SubscribeEvent
    private static void tick(ClientTickEvent.Post event) {
        var replica = current;
        var client = Minecraft.getInstance();
        var connection = client.getConnection();
        if (replica == null || client.level != replica.level || client.player == null || connection == null) return;
        boolean admitted = replica.admitted();
        if (admitted && replica.views.values().stream().anyMatch(frame -> frame.revision() == 0)
                && connection.hasChannel(RilgarButtonNetwork.Request.TYPE)
                && replica.level.getGameTime() >= replica.retryAt) {
            PacketDistributor.sendToServer(new RilgarButtonNetwork.Request(replica.watch));
            replica.retryAt = replica.level.getGameTime() + 40;
        }
        if (!connection.hasChannel(RilgarButtonNetwork.Ack.TYPE)) return;
        for (var entry : replica.views.entrySet()) {
            int row = entry.getKey();
            var frame = entry.getValue();
            long prior = replica.acknowledged.getOrDefault(row, 0L);
            if (frame.revision() == 0) continue;
            boolean ready = admitted && replica.loaded(frame) && frame.binding().parts().stream().allMatch(part ->
                    Rac1LevelDisplay.readyRigidPart(replica.level, replica.data.leaseGeneration(), part.row()));
            if (ready && prior != frame.revision()) {
                PacketDistributor.sendToServer(new RilgarButtonNetwork.Ack(replica.watch, replica.generation,
                        row, frame.revision(), true));
                replica.acknowledged.put(row, frame.revision());
            } else if (!ready && prior != 0) {
                PacketDistributor.sendToServer(new RilgarButtonNetwork.Ack(replica.watch, replica.generation,
                        row, prior, false));
                replica.acknowledged.remove(row);
            }
        }
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (current != null && event.getLevel() == current.level) clear();
    }

    @SubscribeEvent
    private static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    private static void clear() {
        var old = current;
        current = null;
        if (old != null) MovingTriangleViews.detach(old.level, old.provider);
    }

    private static final class Binding {
        final ClientLevel level;
        final RilgarButtonGeometry.Prepared data;
        final long watch = WATCH.incrementAndGet();
        final Map<Integer, List<AABB>> reservations = new HashMap<>();
        final Map<Integer, RilgarButtonView> views = new LinkedHashMap<>();
        final Map<Integer, Long> acknowledged = new HashMap<>();
        final Supplier<List<MovingTriangleViews.Surface>> provider = this::surfaces;
        long generation;
        long retryAt = Long.MIN_VALUE;

        Binding(ClientLevel level, RilgarButtonGeometry.Prepared data) {
            this.level = level;
            this.data = data;
            for (var pair : data.pairs()) {
                int row = pair.plate().row();
                var held = RilgarFloorButtons.reconstruct(data, new FrameStamp(row, 0, false, false)).orElseThrow();
                var reserved = RilgarButtonView.reservations(held);
                reservations.put(row, reserved);
                views.put(row, RilgarButtonView.of(held, 0, 0, reserved));
            }
        }

        boolean admitted() {
            return LevelTriangleMeshes.get(level).orElse(null) == data.baked()
                    && RacMcClient.media().generation() == data.leaseGeneration();
        }

        boolean loaded(RilgarButtonView frame) {
            for (var area : reservations.get(frame.binding().stamp().plateRow())) {
                var chunks = NovalisTerrainSupport.requiredChunks(area);
                if (chunks.isEmpty() || chunks.stream().anyMatch(pos -> !level.hasChunk(pos.x, pos.z))) return false;
            }
            return true;
        }

        List<MovingTriangleViews.Surface> surfaces() {
            var installed = views.values().stream().filter(view -> view.binding().installed())
                    .flatMap(view -> view.surfaces().stream());
            if (admitted()) return installed.toList();
            return installed
                    .map(surface -> new MovingTriangleViews.Surface(surface.identity(), surface.bounds(), null)).toList();
        }
    }
}
