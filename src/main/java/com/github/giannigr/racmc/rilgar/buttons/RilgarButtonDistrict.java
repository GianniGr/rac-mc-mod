package com.github.giannigr.racmc.rilgar.buttons;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.asset.level.RilgarButtonGeometry.Pair;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.MovingTriangleViews;
import com.github.giannigr.racmc.collision.YawClearance.Hull;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionWorld;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.rilgar.RilgarLiquid;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons.Binding;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons.Command;
import com.github.giannigr.racmc.trigger.AuthoredPlateContact;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Owns only the two plate groups on the exact held district admission. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarButtonDistrict implements RilgarFloorButtons.Host {
    private static final ResourceLocation PROFILE =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_district_ntsc_floor_buttons_v1");
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final Map<ServerLevel, RilgarButtonDistrict> LEVELS = new IdentityHashMap<>();

    private record Watch(long token, long requestedAt, Map<Integer, Long> acknowledged) {}

    private final ServerLevel level;
    private final RilgarButtonGeometry.Prepared data;
    private final long generation = GENERATION.incrementAndGet();
    private final Map<Integer, RilgarButtonView> views = new LinkedHashMap<>();
    private final Map<Integer, List<AABB>> reservations = new HashMap<>();
    private final Map<ServerPlayer, Watch> watchers = new IdentityHashMap<>();
    private final Supplier<List<MovingTriangleViews.Surface>> provider = this::surfaces;
    private final RilgarFloorButtons buttons;

    private RilgarButtonDistrict(ServerLevel level, RilgarButtonGeometry.Prepared data) {
        this.level = level;
        this.data = data;
        buttons = new RilgarFloorButtons(level, PROFILE, data, this);
        for (var binding : buttons.bindings()) {
            int row = binding.stamp().plateRow();
            var reserved = RilgarButtonView.reservations(binding);
            reservations.put(row, reserved);
            views.put(row, RilgarButtonView.of(binding, generation, 1, reserved));
        }
        MovingTriangleViews.attach(level, provider);
    }

    @SubscribeEvent
    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !RilgarRaceCourse.LEVEL.equals(level.dimension())
                || !level.getServer().isSameThread()) return;
        var prepared = NovalisCollisionWorld.rilgarButtonGeometry(level).orElse(null);
        var district = LEVELS.get(level);
        if (district != null && district.data != prepared) {
            remove(level);
            district = null;
        }
        if (prepared == null) return;
        if (district == null) {
            district = new RilgarButtonDistrict(level, prepared);
            LEVELS.put(level, district);
        }
        district.watchers.keySet().removeIf(player -> !eligiblePeer(level, player));
        district.buttons.tick();
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) remove(level);
    }

    private static void remove(ServerLevel level) {
        var district = LEVELS.remove(level);
        if (district == null) return;
        MovingTriangleViews.detach(level, district.provider);
        district.buttons.close();
        district.watchers.clear();
    }

    static void request(ServerPlayer player, RilgarButtonNetwork.Request request) {
        var level = player.serverLevel();
        if (request.watch() <= 0 || !eligiblePeer(level, player)) return;
        var district = LEVELS.get(level);
        if (district == null) return;
        long time = district.level.getGameTime();
        var old = district.watchers.get(player);
        if (old != null && (request.watch() < old.token || time - old.requestedAt < 20)) return;
        var watch = new Watch(request.watch(), time, old != null && old.token == request.watch()
                ? old.acknowledged : new HashMap<>());
        district.watchers.put(player, watch);
        district.views.values().forEach(view -> district.send(player, watch, view));
    }

    static void acknowledge(ServerPlayer player, RilgarButtonNetwork.Ack ack) {
        var level = player.serverLevel();
        if (!eligiblePeer(level, player)) return;
        var district = LEVELS.get(level);
        if (district == null || ack.generation() != district.generation) return;
        var watch = district.watchers.get(player);
        var view = district.views.get(ack.row());
        if (watch != null && view != null && watch.token == ack.watch() && view.revision() == ack.revision()) {
            if (ack.ready()) watch.acknowledged.put(ack.row(), ack.revision());
            else watch.acknowledged.remove(ack.row());
        }
    }

    private static boolean eligiblePeer(ServerLevel level, ServerPlayer player) {
        return level.getServer().isSameThread() && player.serverLevel() == level && !player.isRemoved()
                && level.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(RilgarButtonNetwork.Snapshot.TYPE);
    }

    private boolean acknowledged(ServerPlayer player, int row, long revision) {
        var watch = watchers.get(player);
        return watch != null && watch.acknowledged.getOrDefault(row, 0L) == revision;
    }

    private void send(ServerPlayer player, Watch watch, RilgarButtonView view) {
        if (eligiblePeer(level, player)) PacketDistributor.sendToPlayer(player,
                new RilgarButtonNetwork.Snapshot(watch.token, generation, view.revision(), view.binding().stamp()));
    }

    private List<MovingTriangleViews.Surface> surfaces() {
        if (!level.getServer().isSameThread() || LevelTriangleMeshes.get(level).orElse(null) != data.baked()) {
            return List.of();
        }
        return views.values().stream().filter(view -> view.binding().installed())
                .flatMap(view -> view.surfaces().stream()).toList();
    }

    @Override public boolean canPublish(Pair pair) {
        return readyWatchers(pair, false);
    }

    @Override public boolean canAdvance(Pair pair) {
        return readyWatchers(pair, true);
    }

    private boolean readyWatchers(Pair pair, boolean requireAck) {
        int row = pair.plate().row();
        var view = views.get(row);
        if (view == null) return false;
        boolean installed = view.binding().installed();
        boolean hasTracker = false;
        for (var area : reservations.get(row)) {
            var chunks = NovalisTerrainSupport.requiredChunks(area);
            if (chunks.isEmpty()) return false;
            for (var chunk : chunks) {
                for (var player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
                    hasTracker = true;
                    if (!watchers.containsKey(player)
                            || (requireAck || !installed) && !acknowledged(player, row, view.revision())) {
                        return false;
                    }
                }
            }
        }
        return installed || hasTracker;
    }

    @Override public boolean ownsPlate(int row, RilgarButtonGeometry.Surface plate, ServerPlayer actor) {
        var view = views.get(row);
        var body = actor.getBoundingBox();
        if (view == null || !view.binding().installed() || view.binding().plate() != plate
                || !acknowledged(actor, row, view.revision()) || RilgarLiquid.depth(level, body) > 0) return false;
        var area = body.expandTowards(AuthoredPlateContact.CONTACT).inflate(AuthoredPlateContact.TIE);
        var installed = view.surfaces().getFirst();
        var candidates = MovingTriangleViews.candidates(level, area);
        return candidates.contains(installed) && candidates.stream().filter(surface -> surface != installed).noneMatch(surface -> {
            if (surface.mesh() == null) return true;
            var sweep = surface.mesh().sweep(body, AuthoredPlateContact.CONTACT);
            return sweep.embedded() || sweep.contact().isPresent();
        });
    }

    @Override public Optional<List<Hull>> otherObstacles(Pair pair, AABB area) {
        var virtual = RilgarLiquid.liftHazards(level, area);
        if (virtual.isEmpty()) return Optional.empty();
        var own = views.get(pair.plate().row());
        if (own == null) return Optional.empty();
        var result = new ArrayList<Hull>();
        virtual.get().forEach(box -> result.add(Hull.ofBox(box)));
        result.add(own.binding().plate().hull());
        for (var candidate : MovingTriangleViews.candidates(level, area)) {
            // The paired sweep checks both leaves; the local plate stays a physical obstacle.
            if (own.surfaces().contains(candidate)) continue;
            if (candidate.mesh() == null) return Optional.empty();
            var faces = candidate.mesh().triangles(candidate.bounds());
            if (faces.isEmpty() || faces.size() > 256) return Optional.empty();
            result.add(Hull.ofTriangles(faces));
            if (result.size() > 64) return Optional.empty();
        }
        return Optional.of(List.copyOf(result));
    }

    @Override public void accepted(Binding binding, Optional<Command> command) {
        int row = binding.stamp().plateRow();
        var previous = views.get(row);
        var view = RilgarButtonView.of(binding, generation, previous.revision() + 1, reservations.get(row));
        views.put(row, view);
        watchers.forEach((player, watch) -> send(player, watch, view));
    }
}
