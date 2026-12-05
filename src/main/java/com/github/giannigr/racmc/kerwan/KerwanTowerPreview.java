package com.github.giannigr.racmc.kerwan;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.asset.level.KerwanTowerMedia.Route;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.MovingTriangleViews;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.collision.TriangleSweep;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.novalis.platform.PlatformMovement;
import com.github.giannigr.racmc.novalis.platform.PlatformSweep;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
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
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Integrated-only tower motion. The otherwise unmodified baked mesh remains in all actor queries. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class KerwanTowerPreview {
    private static final double SOLE = .0025;
    private static final Vec3 DOWN = new Vec3(0, -SOLE, 0);
    private static final Map<Level, District> DISTRICTS = Collections.synchronizedMap(new WeakHashMap<>());

    private record District(List<Deck> decks) {}
    private record Art(Object scene, Set<Integer> placements) {}

    private static final class Deck {
        final Route route;
        final AABB track;
        @Nullable NovalisPlatformEntity view;
        @Nullable MovingTriangleViews.Surface surface;
        @Nullable Vec3 surfacePivot;
        int tick;
        int diagnostics;
        @Nullable String held;

        Deck(Route route) {
            this.route = route;
            track = new AABB(route.first(), route.last()).inflate(.01);
            tick = -route.startDelayTicks();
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

    private static final Map<ServerLevel, Art> READY_ART = Collections.synchronizedMap(new WeakHashMap<>());

    private KerwanTowerPreview() {}

    public static void attach(Level level, List<Route> routes) {
        if (routes.isEmpty() || !level.dimension().equals(KerwanLevel.LEVEL)
                || level instanceof ServerLevel server && !server.getServer().isSingleplayer()) return;
        var district = new District(routes.stream().map(Deck::new).toList());
        DISTRICTS.put(level, district);
        MovingTriangleViews.attach(level, () -> surfaces(level, district));
    }

    public static boolean attached(Level level) {
        return DISTRICTS.containsKey(level);
    }

    /** A local exterior scene must contain both original draw parts before its integrated server publishes movers. */
    public static void artReady(ServerLevel level, Object scene, Set<Integer> placements) {
        if (attached(level)) READY_ART.put(level, new Art(scene, placements));
    }

    public static void retireArt(ServerLevel level, Object scene) {
        READY_ART.computeIfPresent(level, (key, pending) -> pending.scene() == scene ? null : pending);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) DISTRICTS.remove(level);
        if (event.getLevel() instanceof ServerLevel server) READY_ART.remove(server);
    }

    private static List<MovingTriangleViews.Surface> surfaces(Level level, District district) {
        if (level instanceof ServerLevel server && !server.getServer().isSameThread()) return List.of();
        var result = new ArrayList<MovingTriangleViews.Surface>(district.decks().size());
        for (var deck : district.decks()) {
            if (level instanceof ServerLevel server) {
                var view = deck.view;
                if (view != null && !view.isRemoved() && server.getEntity(view.getUUID()) == view) {
                    result.add(deck.surface(view.position()));
                }
                continue;
            }
            var views = level.getEntitiesOfClass(NovalisPlatformEntity.class, deck.track,
                    view -> view.placement() == deck.route.row() && !view.isRemoved() && deck.track.contains(view.position()));
            if (views.size() == 1) result.add(deck.surface(views.getFirst().position()));
        }
        return result;
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()
                || level.getServer().isPublished() || level.players().size() != 1
                || !level.getServer().isSingleplayerOwner(level.players().getFirst().getGameProfile())) return;
        var art = READY_ART.get(level);
        var district = DISTRICTS.get(level);
        var baked = LevelTriangleMeshes.baked(level);
        if (art == null || district == null || baked == null) return;
        for (var deck : district.decks()) {
            if (art.placements().contains(deck.route.row())) advance(level, baked, district, deck);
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
        if (nearby.stream().anyMatch(actor -> !riders.contains(actor)
                && hullBlocks(current, actor.getBoundingBox(), step))
                || riders.stream().anyMatch(actor -> !clearCarry(level, baked, district, deck, actor, step))) {
            deck.hold("actor clearance");
            return;
        }
        deck.held = null;
        deck.tick = nextTick;
        view.publishAcceptedPose(next, step, riders);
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

    private static boolean clearCarry(ServerLevel level, TriangleMesh baked, District district, Deck own,
                                      Entity actor, Vec3 step) {
        var player = (ServerPlayer) actor;
        if (!(player.connection instanceof PlatformMovement movement) || !player.connection.isAcceptingMessages()
                || !movement.canCarryOnPlatform()) return false;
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
                .anyMatch(other -> PlatformSweep.hits(body, step, other.getBoundingBox()))) return false;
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
