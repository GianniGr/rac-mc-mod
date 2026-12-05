package com.github.giannigr.racmc.levels.rac1.rilgar.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia.Definition;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/** Reconstructs accepted poses from the matching local definition; never predicts a lift task. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RilgarLiftClient {
    private static Binding current;

    private RilgarLiftClient() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent
        private static void setup(FMLClientSetupEvent event) {
            RilgarLiftNetwork.receiver(RilgarLiftClient::receive, RilgarLiftClient::baseline, RilgarLiftClient::cancel);
        }
    }

    public static void attach(ClientLevel level, List<Definition> definitions) {
        clear();
        if (definitions.isEmpty()) return;
        if (definitions.size() != Lift.values().length) throw new IllegalArgumentException("Incomplete local lift definitions");
        for (var lift : Lift.values()) {
            var definition = definitions.get(lift.ordinal());
            if (definition.route().lift() != lift || LevelTriangleMeshes.get(level).orElse(null) != definition.baked()) {
                throw new IllegalArgumentException("Lift definition does not belong to this client level");
            }
        }
        current = new Binding(level, List.copyOf(definitions));
        MovingTriangleViews.attach(level, current.view);
    }

    public static @Nullable RilgarLift.Frame frame(ClientLevel level, int placement) {
        var binding = current;
        if (binding == null || !binding.ready(level)) return null;
        for (var id : Lift.values()) {
            if (id.row == placement) {
                var frame = binding.frames.get(id.ordinal());
                return loaded(level, frame.bounds()) ? frame : null;
            }
        }
        return null;
    }

    public static @Nullable Matrix4dc artPose(ClientLevel level, int placement, Matrix4dc rest) {
        var accepted = frame(level, placement);
        if (accepted == null) return null;
        var pivot = accepted.pose().pivot();
        var source = rest.getTranslation(new Vector3d());
        for (var definition : current.definitions) {
            if (definition.route().lift().row == placement) {
                return new Matrix4d().translation(pivot.x, pivot.y, pivot.z)
                        .rotateY(accepted.pose().yaw() - definition.route().homeYaw())
                        .translate(-source.x, -source.y, -source.z).mul(rest);
            }
        }
        return null;
    }

    @SubscribeEvent
    private static void tick(ClientTickEvent.Post event) {
        var binding = current;
        var client = Minecraft.getInstance();
        if (binding == null || client.level != binding.level || client.player == null || client.getConnection() == null) return;
        if (binding.frames.isEmpty() && client.getConnection().hasChannel(RilgarLiftNetwork.Request.TYPE)
                && binding.level.getGameTime() >= binding.requestAfter) {
            var rejected = binding.rejected;
            if (rejected != null && rejected.retiredThrough != 0) return; // Server already started the rebase.
            PacketDistributor.sendToServer(rejected == null ? new RilgarLiftNetwork.Request(0, 0, 0)
                    : new RilgarLiftNetwork.Request(rejected.generation, rejected.watch, rejected.sequence));
            binding.requestAfter = binding.level.getGameTime() + 40;
        }
    }

    private static void cancel(Player recipient, RilgarLiftNetwork.Cancellation cancellation) {
        var binding = current;
        if (!(recipient instanceof LocalPlayer player) || binding == null || player.level() != binding.level
                || !binding.admitted() || cancellation.generation() != binding.generation
                || cancellation.watch() != binding.watch || cancellation.update() < binding.update
                || cancellation.retiredThrough() <= binding.retiredThrough
                || cancellation.retiredThrough() < binding.carrySequence) return;
        var rejected = binding.rejected;
        if (rejected != null && (rejected.retiredThrough != 0 || cancellation.update() < rejected.update
                || cancellation.retiredThrough() < rejected.sequence)) return;
        binding.hold(new Rejected(cancellation.generation(), cancellation.watch(), cancellation.update(),
                cancellation.cause(), cancellation.retiredThrough()));
    }

    @SubscribeEvent
    private static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    private static void respawn(ClientPlayerNetworkEvent.Clone event) {
        var binding = current;
        if (binding != null && event.getOldPlayer().level() == binding.level
                && event.getNewPlayer().level() == binding.level) {
            // The new server player gets a different watch even when the admitted level survives death.
            binding.frames = List.of();
            binding.generation = 0;
            binding.rejected = null;
            binding.requestAfter = Long.MIN_VALUE;
        }
    }

    private static void clear() {
        var old = current;
        current = null;
        if (old != null) MovingTriangleViews.detach(old.level, old.view);
    }

    private static void receive(Player recipient, RilgarLiftNetwork.Snapshot snapshot) {
        receive(recipient, snapshot, PacketDistributor::sendToServer);
    }

    static void receive(Player recipient, RilgarLiftNetwork.Snapshot snapshot,
                        java.util.function.Consumer<RilgarLiftNetwork.Ack> acknowledge) {
        var binding = current;
        if (!(recipient instanceof LocalPlayer player) || binding == null || player.level() != binding.level
                || !binding.admitted() || binding.rejected != null) return;
        boolean same = snapshot.generation() == binding.generation && snapshot.watch() == binding.watch;
        if (binding.generation == 0) {
            if (snapshot.watch() <= binding.watch || snapshot.carrySequence() != 0) return;
        } else if (!same || snapshot.update() <= binding.update) {
            return;
        }
        if (snapshot.carrySequence() != 0 && snapshot.carrySequence() <= binding.retiredThrough) return;
        if (snapshot.carrySequence() != 0 && (!same || binding.frames.isEmpty()
                || snapshot.update() != binding.update + 1 || snapshot.carrySequence() <= binding.carrySequence
                || !loaded(binding.level, player.getBoundingBox().expandTowards(snapshot.carry())))) {
            binding.reject(snapshot);
            return;
        }
        for (var id : Lift.values()) {
            int index = id.ordinal();
            if (same && snapshot.rows().get(index).revision() < binding.frames.get(index).revision()) {
                if (snapshot.carrySequence() != 0) binding.reject(snapshot);
                return;
            }
        }
        binding.install(snapshot);
        if (snapshot.carrySequence() != 0) {
            binding.carrySequence = snapshot.carrySequence();
            player.setPos(player.position().add(snapshot.carry()));
            player.resetFallDistance();
            acknowledge.accept(new RilgarLiftNetwork.Ack(binding.generation, binding.watch, binding.carrySequence));
        }
    }

    private static void baseline(Player recipient, RilgarLiftNetwork.Baseline baseline) {
        var binding = current;
        if (!(recipient instanceof LocalPlayer player) || binding == null || player.level() != binding.level
                || !binding.admitted() || binding.rejected == null) return;
        var rejected = binding.rejected;
        var snapshot = baseline.snapshot();
        if (snapshot.generation() != rejected.generation || snapshot.watch() != rejected.watch
                || snapshot.update() < rejected.update || baseline.rejectedCarry() != rejected.sequence
                || baseline.retiredThrough() < binding.carrySequence
                || rejected.retiredThrough != 0 && baseline.retiredThrough() != rejected.retiredThrough) return;
        binding.install(snapshot);
        binding.carrySequence = binding.retiredThrough = baseline.retiredThrough();
        binding.rejected = null;
    }

    private record Rejected(long generation, long watch, long update, long sequence, long retiredThrough) {}

    private static List<RilgarLift.Frame> reconstruct(List<Definition> definitions, RilgarLiftNetwork.Snapshot snapshot) {
        var frames = new ArrayList<RilgarLift.Frame>(Lift.values().length);
        for (var id : Lift.values()) {
            int index = id.ordinal();
            var row = snapshot.rows().get(index);
            frames.add(RilgarLift.receivedFrame(definitions.get(index), row.revision(), row.task()));
        }
        return List.copyOf(frames);
    }

    private static boolean loaded(ClientLevel level, AABB area) {
        var halo = area.inflate(1);
        for (int x = SectionPos.blockToSectionCoord(halo.minX); x <= SectionPos.blockToSectionCoord(halo.maxX); x++) {
            for (int z = SectionPos.blockToSectionCoord(halo.minZ); z <= SectionPos.blockToSectionCoord(halo.maxZ); z++) {
                if (level.getChunkForCollisions(x, z) == null) return false;
            }
        }
        return true;
    }

    private static final class Binding {
        final ClientLevel level;
        final List<Definition> definitions;
        final List<AABB> pending;
        final Supplier<List<MovingTriangleViews.Surface>> view = this::surfaces;
        List<RilgarLift.Frame> frames = List.of();
        long generation, watch, update, carrySequence, retiredThrough, requestAfter = Long.MIN_VALUE;
        Rejected rejected;

        Binding(ClientLevel level, List<Definition> definitions) {
            this.level = level;
            this.definitions = definitions;
            pending = definitions.stream().map(definition -> {
                double radius = definition.triangles().stream().flatMap(face ->
                        java.util.stream.Stream.of(face.a(), face.b(), face.c())).mapToDouble(Vec3::length)
                        .max().orElseThrow();
                return new AABB(definition.route().pose(-.04f).pivot(),
                        definition.route().pose(1.04f).pivot()).inflate(radius);
            }).toList();
        }

        boolean admitted() {
            return LevelTriangleMeshes.get(level).orElse(null) == definitions.getFirst().baked();
        }

        boolean ready(ClientLevel candidate) {
            return candidate == level && admitted() && !frames.isEmpty();
        }

        void reject(RilgarLiftNetwork.Snapshot snapshot) {
            hold(new Rejected(snapshot.generation(), snapshot.watch(), snapshot.update(), snapshot.carrySequence(), 0));
        }

        void hold(Rejected rejection) {
            rejected = rejection;
            frames = List.of();
            requestAfter = Long.MIN_VALUE;
        }

        void install(RilgarLiftNetwork.Snapshot snapshot) {
            frames = reconstruct(definitions, snapshot);
            generation = snapshot.generation();
            watch = snapshot.watch();
            update = snapshot.update();
        }

        List<MovingTriangleViews.Surface> surfaces() {
            var surfaces = new ArrayList<MovingTriangleViews.Surface>();
            for (var id : Lift.values()) {
                int i = id.ordinal();
                var frame = ready(level) ? frames.get(i) : null;
                var key = new MovingTriangleViews.Identity(id.row, generation, frame == null ? 0 : frame.revision());
                surfaces.add(new MovingTriangleViews.Surface(key, frame == null ? pending.get(i) : frame.bounds(),
                        frame == null ? null : frame.deck()));
            }
            return List.copyOf(surfaces);
        }
    }
}
