package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanTowerMedia.Route;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.Rac1MovingLedge;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformSweep;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Server-tracked tower motion in integrated worlds. Baked geometry remains in actor queries. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class KerwanTowerPreview {
    private static final double SOLE = .0025;
    private static final Vec3 DOWN = new Vec3(0, -SOLE, 0);
    private static final ResourceLocation LEDGE_PROVIDER =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "kerwan_tower");
    private static final AtomicLong NEXT_VISIT = new AtomicLong();
    private static final Map<Level, District> DISTRICTS = Collections.synchronizedMap(new WeakHashMap<>());

    private record District(List<Deck> decks, Map<ServerPlayer, Viewer> viewers) {}

    private static final class Viewer {
        final long visit = NEXT_VISIT.incrementAndGet();
        boolean sent;
        boolean ready;
    }

    private static final class Deck {
        final Route route;
        final AABB track;
        final Rac1MovingLedge.Hull hull;
        @Nullable NovalisPlatformEntity view;
        @Nullable Rac1MovingLedge.Snapshot accepted;
        @Nullable MovingTriangleViews.Surface surface;
        @Nullable Vec3 surfacePivot;
        int tick;
        int diagnostics;
        @Nullable String held;

        Deck(Route route) {
            this.route = route;
            hull = new Rac1MovingLedge.Hull(route.hull(), route.surfaceTypes(), route.bounds());
            track = new AABB(route.first(), route.last()).inflate(.01);
            tick = -route.startDelayTicks();
        }

        void completePost(ServerLevel level, NovalisPlatformEntity installed) {
            var previous = accepted;
            var key = new Rac1MovingLedge.Key(LEDGE_PROVIDER, route.row(), installed.getUUID());
            var prior = previous != null && previous.stamp().key().equals(key) ? previous.stamp() : null;
            var pivot = installed.position();
            long revision = prior == null ? 0
                    : pivot.equals(prior.pivot()) ? prior.revision() : Math.incrementExact(prior.revision());
            if (installed.trackedLedgeRevision() != revision) installed.stampLedgePose(revision);
            accepted = new Rac1MovingLedge.Snapshot(level, hull, new Rac1MovingLedge.Stamp(key, revision, pivot),
                    level.getGameTime(), previous != null && previous.postTick() == level.getGameTime() - 1 ? prior : null);
        }

        MovingTriangleViews.Surface surface(Vec3 pivot) {
            if (surface == null || !pivot.equals(surfacePivot)) {
                var world = new TriangleMesh(route.faces().stream().map(face -> new TriangleMesh.Triangle(
                        face.a().add(pivot), face.b().add(pivot), face.c().add(pivot))).toList());
                surface = new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(route.row(), 0, tick),
                        route.bounds().move(pivot), world);
                surfacePivot = pivot;
            }
            return surface;
        }

        void hold(String reason) {
            if (!reason.equals(held) && diagnostics++ < 12) {
                LogUtils.getLogger().info("Kerwan preview platform {} held at phase {} ({})", route.row(), tick, reason);
            }
            held = reason;
        }
    }

    private KerwanTowerPreview() {}

    public static void attach(Level level, List<Route> routes) {
        if (routes.isEmpty() || !level.dimension().equals(KerwanLevel.LEVEL)
                || level instanceof ServerLevel server && !server.getServer().isSingleplayer()) return;
        var district = new District(routes.stream().map(Deck::new).toList(), new IdentityHashMap<>());
        DISTRICTS.put(level, district);
        MovingTriangleViews.attach(level, () -> surfaces(level, district));
    }

    public static boolean attached(Level level) {
        return DISTRICTS.containsKey(level);
    }

    public static boolean hasMoverArt(Level level, Set<Integer> placements) {
        var district = DISTRICTS.get(level);
        return district != null && district.decks().stream().allMatch(deck -> placements.contains(deck.route.row()));
    }

    static void ready(ServerPlayer player, long visit, boolean drawn) {
        var district = DISTRICTS.get(player.level());
        var viewer = district == null ? null : district.viewers().get(player);
        if (viewer != null && viewer.sent && viewer.visit == visit) viewer.ready = drawn;
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var previous = player.getServer().getLevel(event.getFrom());
        var district = DISTRICTS.get(previous);
        if (district != null) district.viewers().remove(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) DISTRICTS.remove(level);
    }

    private static List<MovingTriangleViews.Surface> surfaces(Level level, District district) {
        if (level instanceof ServerLevel server && !server.getServer().isSameThread()) return List.of();
        var result = new ArrayList<MovingTriangleViews.Surface>(district.decks().size());
        for (var deck : district.decks()) {
            if (level instanceof ServerLevel server) {
                var view = deck.view;
                if (view != null && !view.isRemoved() && server.getEntity(view.getUUID()) == view) {
                    var surface = deck.surface(view.position());
                    var pose = deck.accepted;
                    if (pose != null && pose.stamp().pivot().equals(view.position()) && installed(server, deck) == view) {
                        surface = new MovingTriangleViews.Surface(surface.identity(), surface.bounds(), surface.mesh(), pose);
                    }
                    result.add(surface);
                }
                continue;
            }
            var view = uniqueView(level, deck);
            if (view == null) continue;
            var surface = deck.surface(view.position());
            long revision = view.trackedLedgeRevision();
            if (revision >= 0) {
                var key = new Rac1MovingLedge.Key(LEDGE_PROVIDER, deck.route.row(), view.getUUID());
                var stamp = new Rac1MovingLedge.Stamp(key, revision, view.position());
                surface = new MovingTriangleViews.Surface(surface.identity(), surface.bounds(), surface.mesh(),
                        new Rac1MovingLedge.Snapshot(level, deck.hull, stamp, -1, null));
            }
            result.add(surface);
        }
        return result;
    }

    /** Rendering and collision must use the same unique, installed tracked view. */
    public static Map<Integer, Vec3> trackedPoses(Level level) {
        var district = DISTRICTS.get(level);
        if (district == null) return Map.of();
        var result = new HashMap<Integer, Vec3>();
        for (var deck : district.decks()) {
            var pose = trackedPose(level, deck);
            if (pose != null) result.put(deck.route.row(), pose);
        }
        return result;
    }

    private static @Nullable Vec3 trackedPose(Level level, Deck deck) {
        var view = uniqueView(level, deck);
        return view == null ? null : view.position();
    }

    private static @Nullable NovalisPlatformEntity uniqueView(Level level, Deck deck) {
        var views = level.getEntitiesOfClass(NovalisPlatformEntity.class, deck.track, view ->
                view.placement() == deck.route.row() && !view.isRemoved() && view.hasAcceptedTop()
                        && deck.track.contains(view.position()));
        return views.size() == 1 ? views.getFirst() : null;
    }

    private static @Nullable NovalisPlatformEntity installed(ServerLevel level, Deck deck) {
        var view = deck.view;
        return view != null && !view.isRemoved() && level.getEntity(view.getUUID()) == view
                && Rac1MovingLedge.covered(level, deck.route.bounds().move(view.position()).inflate(1))
                && uniqueView(level, deck) == view ? view : null;
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var district = DISTRICTS.get(level);
        var baked = LevelTriangleMeshes.baked(level);
        if (district == null || baked == null) return;
        var viewers = district.viewers();
        viewers.keySet().removeIf(player -> player.isRemoved() || player.level() != level
                || !player.connection.isAcceptingMessages());
        for (var player : level.players()) {
            var viewer = viewers.computeIfAbsent(player, unused -> new Viewer());
            if (!viewer.sent) viewer.sent = KerwanTowerNetwork.ticket(player, viewer.visit);
        }
        if (viewers.values().stream().noneMatch(viewer -> viewer.ready)) return;
        for (var deck : district.decks()) {
            // Hold only a nearby mover while a joining or reloading client catches up.
            var approach = deck.route.bounds().move(deck.route.first())
                    .minmax(deck.route.bounds().move(deck.route.last())).inflate(8);
            if (viewers.entrySet().stream().noneMatch(entry -> !entry.getValue().ready
                    && occupies(entry.getKey()) && approach.intersects(entry.getKey().getBoundingBox()))) {
                advance(level, baked, district, deck);
            }
            var installed = installed(level, deck);
            if (installed != null && installed.position().equals(deck.route.pivot(deck.tick))) {
                deck.completePost(level, installed);
            }
        }
    }

    private static void advance(ServerLevel level, TriangleMesh baked, District district, Deck deck) {
        Route route = deck.route;
        Vec3 pivot = route.pivot(deck.tick);
        if (!level.isPositionEntityTicking(BlockPos.containing(pivot))) return;
        var current = route.at(pivot);
        var view = deck.view;
        if (view == null || view.isRemoved()) {
            if (!safeInitialPose(level, current)) {
                deck.hold("initial native or actor clearance");
                return;
            }
            if (anotherDeckAt(district, deck, current, Vec3.ZERO)) {
                deck.hold("initial neighboring mover hull clearance");
                return;
            }
            view = NovalisPlatformEntity.createTracked(level, route.row(), pivot);
            if (level.addFreshEntity(view)) {
                deck.view = view;
                deck.held = null;
                LogUtils.getLogger().info("Kerwan preview platform {} tracking at {}", route.row(), pivot);
            }
            return;
        }
        if (level.getEntity(view.getUUID()) != view) return;
        int nextTick = (deck.tick + 1) % route.period();
        Vec3 next = route.pivot(nextTick);
        Vec3 step = next.subtract(pivot);
        if (step.equals(Vec3.ZERO)) {
            deck.tick = nextTick;
            return;
        }
        AABB sweep = current.bounds().expandTowards(step).inflate(1e-4);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, sweep.inflate(1));
        if (blocks == null || !loadedActors(level, sweep)) return;
        // The exact authored hull follows its path through baked scenery.
        // Intact native edits and entities still veto the hull, independently of the rider sweep.
        if (nativeBlocks(blocks, view, current, step) || hazard(blocks, sweep)) {
            deck.hold("native hull clearance");
            return;
        }
        if (anotherDeckAt(district, deck, current, step)) {
            deck.hold("neighboring mover hull clearance");
            return;
        }
        var nearby = level.getEntities(view, sweep.inflate(1, .2, 1), KerwanTowerPreview::occupies);
        var riders = nearby.stream().filter(actor -> rider(level, baked, current, actor)).toList();
        var contacts = nearby.stream().filter(actor -> !riders.contains(actor)
                && hullBlocks(current, actor.getBoundingBox(), step)).toList();
        var pushed = PlatformSweep.sidePushes(level, view, step, contacts, riders,
                body -> hullBlocks(current, body, Vec3.ZERO), KerwanTowerPreview::occupies,
                surface -> surface.identity().placement() == route.row());
        if (pushed == null || pushed.stream().anyMatch(player -> !readyToCarry(district, player))) {
            deck.hold("actor clearance");
            return;
        }
        var moved = new ArrayList<>(riders);
        moved.addAll(pushed);
        if (riders.stream().anyMatch(actor -> !clearCarry(level, baked, district, deck, (ServerPlayer) actor, step, moved))) {
            deck.hold("actor clearance");
            return;
        }
        var accepted = deck.accepted;
        if (accepted != null && accepted.stamp().pivot().equals(pivot)
                && moved.stream().anyMatch(actor -> gripWouldMove(actor, accepted))) {
            deck.hold("ledge grip clearance");
            return;
        }
        deck.held = null;
        deck.tick = nextTick;
        view.publishAcceptedPose(next, step, riders, pushed);
    }

    public static boolean permitsLedgeOwner(ServerPlayer player) {
        var district = DISTRICTS.get(player.level());
        var viewer = district == null ? null : district.viewers().get(player);
        return viewer != null && viewer.ready;
    }

    public static boolean isLedgeProvider(Rac1MovingLedge.Stamp stamp) {
        return LEDGE_PROVIDER.equals(stamp.key().provider());
    }

    /** Send the exact already accepted tracking item ahead of the owner's ledge frame. */
    public static boolean syncLedgeOwner(ServerPlayer player, Rac1MovingLedge.Stamp stamp) {
        if (!isLedgeProvider(stamp) || !permitsLedgeOwner(player)) return false;
        var exact = MovingTriangleViews.ledge(player.level(), stamp.key());
        if (exact == null || !stamp.equals(exact.stamp()) || exact.postTick() != player.level().getGameTime()) return false;
        if (!(player.serverLevel().getEntity(stamp.key().incarnation()) instanceof NovalisPlatformEntity view)
                || view.isRemoved() || view.placement() != stamp.key().placement()
                || !view.position().equals(stamp.pivot()) || view.trackedLedgeRevision() != stamp.revision()) return false;
        player.connection.send(view.acceptedTopPacket());
        return true;
    }

    private static boolean gripWouldMove(Entity actor, Rac1MovingLedge.Snapshot pose) {
        return actor instanceof ServerPlayer player && Rac1LedgeTraversal.vetoMoverCarry(player, pose);
    }

    private static boolean anotherDeckAt(District district, Deck deck, TriangleMesh.Placed from, Vec3 step) {
        return district.decks().stream().anyMatch(other -> other != deck && other.view != null && !other.view.isRemoved()
                && blocksDeck(deck.route.row(), from, step, other.route.row(), other.route.at(other.view.position())));
    }

    static boolean blocksDeck(int row, TriangleMesh.Placed from, Vec3 step, int other, TriangleMesh.Placed obstacle) {
        return !KerwanTowerMedia.sharesAuthoredHullSpace(row, other) && hullsMeet(from, step, obstacle);
    }

    static boolean hullsMeet(TriangleMesh.Placed from, Vec3 step, TriangleMesh.Placed obstacle) {
        var target = obstacle.bounds();
        if (!from.bounds().expandTowards(step).intersects(target)) return false;
        var sweep = new TriangleSweep(obstacle.mesh());
        double speed = step.length();
        var offset = from.origin().subtract(obstacle.origin());
        for (var face : from.mesh().triangles(from.bounds().move(from.origin().reverse()).inflate(1e-5))) {
            var result = sweep.face(t -> translated(face, offset.add(step.scale(t))), speed);
            if (result.status() != TriangleSweep.Status.CLEAR) return true;
        }
        // Surface contact alone misses a shell completely enclosed by another closed shell.
        var end = new TriangleMesh.Placed(from.mesh(), from.origin().add(step), from.bounds().move(step));
        return encloses(obstacle, end.bounds()) || encloses(end, obstacle.bounds());
    }

    private static TriangleMesh.Triangle translated(TriangleMesh.Triangle face, Vec3 offset) {
        return new TriangleMesh.Triangle(face.a().add(offset), face.b().add(offset), face.c().add(offset));
    }

    private static boolean nativeBlocks(CollisionGetter blocks, @Nullable Entity view,
                                        TriangleMesh.Placed from, Vec3 step) {
        var area = from.bounds().expandTowards(step).inflate(1e-4);
        for (var shape : blocks.getBlockCollisions(view, area)) {
            if (shape.toAabbs().stream().anyMatch(box -> hullBlocks(from, box, step))) return true;
        }
        return false;
    }

    private static boolean hullBlocks(TriangleMesh.Placed from, AABB box, Vec3 step) {
        if (!from.bounds().expandTowards(step).intersects(box)) return false;
        var local = box.move(step.reverse());
        return blocked(from.sweep(box, step.reverse())) || from.overlaps(local) || encloses(from, local);
    }

    private static boolean encloses(TriangleMesh.Placed hull, AABB box) {
        if (!hull.bounds().minmax(box).equals(hull.bounds())) return false;
        var center = box.getCenter().subtract(hull.origin());
        double height = hull.bounds().getYsize() + 1;
        return hull.mesh().clip(center, center.add(0, height, 0)).isPresent()
                && hull.mesh().clip(center, center.add(0, -height, 0)).isPresent();
    }

    private static boolean safeInitialPose(ServerLevel level, TriangleMesh.Placed pose) {
        var area = pose.bounds().inflate(1e-4);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, area.inflate(1));
        return blocks != null && loadedActors(level, area)
                && !nativeBlocks(blocks, null, pose, Vec3.ZERO)
                && !hazard(blocks, pose.bounds())
                && level.getEntities((Entity) null, area, KerwanTowerPreview::occupies).stream()
                        .noneMatch(actor -> hullBlocks(pose, actor.getBoundingBox(), Vec3.ZERO));
    }

    private static boolean occupies(Entity entity) {
        return entity.isAlive() && !entity.isSpectator() && !entity.noPhysics;
    }

    private static boolean rider(ServerLevel level, TriangleMesh baked, TriangleMesh.Placed deck, Entity actor) {
        if (!(actor instanceof ServerPlayer player) || !player.onGround() || player.isPassenger()
                || player.isVehicle() || player.isSleeping() || player.getAbilities().flying
                || player.getDeltaMovement().y > .025) return false;
        var body = player.getBoundingBox();
        if (!sole(deck, body) || TriangleMovement.supported(baked, body, SOLE)) return false;
        var blocks = NovalisTerrainSupport.loadedBlocks(level, body.expandTowards(DOWN).inflate(1));
        return blocks != null
                && !blocks.getBlockCollisions(player, body.move(DOWN)).iterator().hasNext();
    }

    private static boolean sole(TriangleMesh.Placed deck, AABB body) {
        return deck.sweep(body, DOWN).contact().filter(hit -> hit.normal().y > .7).isPresent();
    }

    private static boolean loadedActors(ServerLevel level, AABB area) {
        return NovalisTerrainSupport.requiredChunks(area.inflate(1)).stream()
                .allMatch(chunk -> level.areEntitiesLoaded(chunk.toLong()));
    }

    private static boolean readyToCarry(District district, ServerPlayer player) {
        var viewer = district.viewers().get(player);
        return viewer != null && viewer.ready && player.connection instanceof PlatformMovement movement
                && player.connection.isAcceptingMessages() && movement.canCarryOnPlatform();
    }

    private static boolean clearCarry(ServerLevel level, TriangleMesh baked, District district, Deck own,
                                      ServerPlayer player, Vec3 step, List<Entity> moved) {
        if (!readyToCarry(district, player)) return false;
        var body = player.getBoundingBox().minmax(player.getDimensions(Pose.STANDING).makeBoundingBox(player.position()));
        var area = body.expandTowards(step);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, area.inflate(1));
        if (blocks == null || !loadedActors(level, area) || blocked(baked.sweep(body, step)) || hazard(blocks, area)) {
            return false;
        }
        for (var shape : blocks.getBlockCollisions(player, area)) {
            if (shape.toAabbs().stream().anyMatch(box -> PlatformSweep.hits(body, step, box))) return false;
        }
        if (level.getEntities(player, area, KerwanTowerPreview::occupies).stream()
                .anyMatch(other -> !moved.contains(other) && PlatformSweep.hits(body, step, other.getBoundingBox()))) return false;
        return district.decks().stream().noneMatch(other -> other != own && other.view != null
                && !other.view.isRemoved() && blocked(other.route.at(other.view.position()).sweep(body, step)));
    }

    private static boolean blocked(TriangleMesh.Sweep sweep) {
        return sweep.embedded() || sweep.contact().filter(contact -> contact.fraction() < 1).isPresent();
    }

    private static boolean hazard(CollisionGetter blocks, AABB area) {
        return BlockPos.betweenClosedStream(area.deflate(1e-5)).anyMatch(pos ->
                EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos)) || !blocks.getFluidState(pos).isEmpty());
    }

    public static boolean supports(ServerPlayer player) {
        var district = DISTRICTS.get(player.level());
        if (district == null || !occupies(player) || player.isPassenger()
                || player.getAbilities().flying) return false;
        var body = player.getBoundingBox();
        var baked = LevelTriangleMeshes.baked(player.level());
        if (baked == null || baked.overlaps(body)) return false;
        return district.decks().stream().anyMatch(deck -> deck.view != null && !deck.view.isRemoved()
                && sole(deck.route.at(deck.view.position()), body));
    }
}
