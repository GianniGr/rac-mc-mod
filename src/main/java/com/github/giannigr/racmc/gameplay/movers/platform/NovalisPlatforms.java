package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredGroundedInput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Level-local authority. Entity chunks never own progress or spawn an independent copy. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisPlatforms extends SavedData {
    private static final String RIDE_TAG = "racmc:novalis_platform_ride";
    private static final double CONTACT = .025;
    private static final double CALL_RADIUS = 5;
    private static final Map<ResourceKey<Level>, LevelRoutes> LEVEL_ROUTES = Map.of(
            NovalisLevel.LEVEL, new LevelRoutes("racmc_novalis_platforms", false, PlatformRoute.ALL),
            AridiaLevel.KEY, new LevelRoutes("racmc_aridia_lifts", true, AridiaLiftRoutes.ALL));
    private static final Map<Level, ControlledLiftInstall.Staged> CONTROLLED = new IdentityHashMap<>();
    private static final String CONTROLLED_SAVE = "racmc_controlled_lifts";

    private record LevelRoutes(String saveName, boolean needsMesh, List<PlatformRoute> routes,
                               Factory<NovalisPlatforms> factory) {
        private LevelRoutes(String saveName, boolean needsMesh, List<PlatformRoute> routes) {
            this(saveName, needsMesh, routes, new Factory<>(NovalisPlatforms::new,
                    (tag, registries) -> load(tag, routes)));
        }

        boolean ready(Level level) {
            return !needsMesh || LevelTriangleMeshes.get(level).isPresent();
        }
    }

    private final Map<Integer, PlatformMotion> motion = new HashMap<>();
    private final Map<Integer, NovalisPlatformEntity> views = new HashMap<>();
    private final Map<Integer, ControlledLiftInstall.Fit> controlled;

    private NovalisPlatforms() { this(Map.of()); }

    NovalisPlatforms(Map<Integer, ControlledLiftInstall.Fit> controlled) {
        this.controlled = Map.copyOf(controlled);
    }

    static synchronized void install(Level level, ControlledLiftInstall.Staged staged) {
        var existing = CONTROLLED.putIfAbsent(level, staged);
        if (existing != null && existing != staged) {
            throw new IllegalStateException("Controlled lifts already have an owner for " + level.dimension().location());
        }
    }

    @SubscribeEvent
    static synchronized void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) CONTROLLED.remove(level);
    }

    private static synchronized @Nullable ControlledLiftInstall.Staged controlled(Level level) {
        var staged = CONTROLLED.get(level);
        return staged != null && staged.active(level) ? staged : null;
    }

    private static NovalisPlatforms get(ServerLevel level, ControlledLiftInstall.Staged staged) {
        var fits = staged.fits();
        return level.getDataStorage().computeIfAbsent(new Factory<>(() -> new NovalisPlatforms(fits),
                (tag, registries) -> loadControlled(tag, fits)), CONTROLLED_SAVE);
    }

    private static NovalisPlatforms get(ServerLevel level, LevelRoutes registration) {
        return level.getDataStorage().computeIfAbsent(registration.factory(), registration.saveName());
    }

    public static @Nullable PlatformRoute registeredRoute(ResourceKey<Level> dimension, int placement) {
        var registration = LEVEL_ROUTES.get(dimension);
        if (registration == null) return null;
        for (var route : registration.routes()) {
            if (route.placement() == placement) return route;
        }
        return null;
    }

    static @Nullable PlatformRoute route(Level level, int placement) {
        var route = registeredRoute(level.dimension(), placement);
        if (route != null) return route.forLevel(level);
        var staged = controlled(level);
        var fit = staged == null ? null : staged.fits().get(placement);
        return fit == null ? null : fit.route();
    }

    static boolean overlapsRegisteredRoute(ResourceKey<Level> dimension, AABB area) {
        var registration = LEVEL_ROUTES.get(dimension);
        if (registration == null) return false;
        for (var registered : registration.routes()) {
            var route = registered.forTerrain(true);
            for (int i = 1; i < route.stops().size(); i++) {
                var from = route.stops().get(i - 1);
                var to = route.stops().get(i);
                var envelope = route.deck(from).minmax(ControlledLiftInstall.riderEnvelope(route, from));
                if (envelope.expandTowards(to.subtract(from)).intersects(area)) return true;
            }
        }
        return false;
    }

    private static NovalisPlatforms load(CompoundTag tag, List<PlatformRoute> routes) {
        var saved = new NovalisPlatforms();
        if (tag.getInt("Version") == 1) {
            for (var route : routes) {
                String key = Integer.toString(route.placement());
                if (tag.contains(key, Tag.TAG_COMPOUND)) {
                    saved.motion.put(route.placement(), PlatformMotion.load(tag.getCompound(key), route));
                }
            }
        }
        return saved;
    }

    static NovalisPlatforms loadControlled(CompoundTag tag, Map<Integer, ControlledLiftInstall.Fit> fits) {
        var saved = new NovalisPlatforms(fits);
        if (tag.getInt("Version") != 1) return saved;
        fits.forEach((placement, fit) -> {
            var entry = tag.getCompound(Integer.toString(placement));
            if (fit.layoutDigest().equals(entry.getString("Layout")) && entry.contains("Progress", Tag.TAG_DOUBLE)
                    && entry.contains("Direction", Tag.TAG_INT) && entry.contains("Wait", Tag.TAG_INT)
                    && entry.contains("Armed", Tag.TAG_BYTE)) {
                saved.motion.put(placement, PlatformMotion.load(entry, fit.route()));
            }
        });
        return saved;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 1);
        motion.forEach((placement, state) -> {
            var entry = state.save();
            var fit = controlled.get(placement);
            if (fit != null) entry.putString("Layout", fit.layoutDigest());
            tag.put(Integer.toString(placement), entry);
        });
        return tag;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.tickRateManager().runsNormally()) {
            var registration = LEVEL_ROUTES.get(level.dimension());
            if (registration != null && registration.ready(level)) {
                get(level, registration).tick(level, registration.routes());
            }
            var staged = controlled(level);
            if (staged != null) get(level, staged).tickControlled(level);
        }
    }

    public static boolean supportsLevel(Level level) {
        var registration = LEVEL_ROUTES.get(level.dimension());
        return registration != null && registration.ready(level) || KerwanTowerPreview.attached(level)
                || controlled(level) != null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var level = player.serverLevel();
            var registration = LEVEL_ROUTES.get(level.dimension());
            if (registration != null && registration.ready(level)) {
                get(level, registration).rememberRide(player);
            }
        }
    }

    @SubscribeEvent
    public static void onExit(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (LEVEL_ROUTES.containsKey(event.getFrom())) {
            event.getEntity().getPersistentData().remove(RIDE_TAG);
        }
    }

    private void tick(ServerLevel level, List<PlatformRoute> routes) {
        for (var placement : routes) {
            var route = placement.forLevel(level);
            PlatformMotion state = state(route);
            Vec3 top = route.at(state.progress());
            var view = loadedView(level, route, top);
            if (view == null || level.players().isEmpty() || level.getEntity(view.getUUID()) != view
                    || !level.isPositionEntityTicking(view.blockPosition())) {
                continue;
            }
            var next = tickPlatform(level, route, state, view, null);
            if (!next.equals(state)) {
                motion.put(route.placement(), next);
                setDirty();
            }
        }
        for (var player : level.players()) rememberRide(player);
    }

    private void tickControlled(ServerLevel level) {
        if (level.players().isEmpty()) return;
        for (var fit : controlled.values()) {
            var route = fit.route();
            var state = controlledState(route);
            var top = route.at(state.progress());
            var view = loadedView(level, route, top, fit);
            if (view == null || level.getEntity(view.getUUID()) != view || !view.position().equals(top)
                    || !level.isPositionEntityTicking(view.blockPosition())) continue;
            recordControlled(fit, state, tickPlatform(level, route, state, view, fit));
        }
    }

    PlatformMotion controlledState(PlatformRoute route) {
        var saved = motion.get(route.placement());
        return saved == null ? PlatformMotion.atHome(route) : saved;
    }

    void recordControlled(ControlledLiftInstall.Fit fit, PlatformMotion from, PlatformMotion accepted) {
        if (!accepted.equals(from)) {
            motion.put(fit.route().placement(), accepted);
            setDirty();
        }
    }

    private PlatformMotion state(PlatformRoute route) {
        return motion.computeIfAbsent(route.placement(), unused -> PlatformMotion.atHome(route));
    }

    private @Nullable NovalisPlatformEntity loadedView(ServerLevel level, PlatformRoute route, Vec3 top) {
        return loadedView(level, route, top, null);
    }

    private @Nullable NovalisPlatformEntity loadedView(ServerLevel level, PlatformRoute route, Vec3 top,
                                                        @Nullable ControlledLiftInstall.Fit fit) {
        int id = route.placement();
        var chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(top.x), SectionPos.blockToSectionCoord(top.z));
        var view = views.get(id);
        if (view != null && !view.isRemoved() && chunk != null
                && (fit == null || level.getEntity(view.getUUID()) == view)) return view;
        if (view != null) {
            views.remove(id);
            view.discard();
        }
        if (chunk == null || fit != null && (!level.isPositionEntityTicking(BlockPos.containing(top))
                || !initialClear(level, fit))) return null;
        var deck = route.deck(top);
        if ((fit == null && !PlatformSweep.loaded(level, deck)) || !level.noBlockCollision(null, deck)
                || !NovalisMeshContacts.clear(level, deck)
                || !level.getEntities((Entity) null, deck, NovalisPlatforms::body).isEmpty()) {
            return null;
        }
        view = NovalisPlatformEntity.create(level, route, top);
        if (!level.addFreshEntity(view)) return null;
        views.put(id, view);
        return view;
    }

    private static boolean initialClear(ServerLevel level, ControlledLiftInstall.Fit fit) {
        var volumes = List.of(fit.sweep(), fit.lowerDock(), fit.upperDock());
        return volumes.stream().allMatch(area -> controlledVolumeLoaded(level, area))
                && volumes.stream().allMatch(area -> clearLoadedVolume(level, null, area, Vec3.ZERO, area,
                        obstacles(level, null, area, Vec3.ZERO, List.of())));
    }

    private static boolean controlledVolumeLoaded(ServerLevel level, AABB area) {
        if (area.minY < level.getMinBuildHeight() || area.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(area)) return false;
        // A shaft spans chunk sections vertically, but chunk and entity-data availability are
        // column-wide. Reuse the bounded X/Z check and native shape halo for each actual volume.
        return PlatformSweep.loaded(level, new AABB(area.minX, 0, area.minZ, area.maxX, 1, area.maxZ));
    }

    private static boolean clearLoadedVolume(ServerLevel level, @Nullable Entity mover, AABB start, Vec3 step,
                                             AABB swept, List<AABB> occupied) {
        for (var shape : level.getBlockCollisions(mover, swept)) {
            for (AABB obstacle : shape.toAabbs()) {
                if (PlatformSweep.hits(start, step, obstacle)) return false;
            }
        }
        return NovalisMeshContacts.clearSweep(level, start, step)
                && occupied.stream().noneMatch(body -> PlatformSweep.hits(start, step, body));
    }

    private static PlatformMotion tickPlatform(ServerLevel level, PlatformRoute route, PlatformMotion state,
                                                NovalisPlatformEntity view, @Nullable ControlledLiftInstall.Fit fit) {
        var top = view.position();
        var deck = view.getBoundingBox();
        if (!(fit == null ? PlatformSweep.loaded(level, deck) : controlledVolumeLoaded(level, deck))) return state;
        var riders = level.getEntities(view, deck.inflate(0, CONTACT, 0),
                entity -> rider(entity, deck) && !staticFooting(level, entity));
        boolean boarding = riders.stream().anyMatch(ServerPlayer.class::isInstance);
        Vec3 opposite = route.stop(!state.atFarStop());
        if (fit != null) {
            boolean called = state.direction() == 0 && level.players().stream().anyMatch(player ->
                    eligible(player) && fit.atOppositeDock(player.position(), opposite));
            return stepControlled(fit, state, boarding, called,
                    (nextTop, step) -> clearArrival(level, view, fit, nextTop)
                            && movePlatform(level, route, view, riders, deck, nextTop, step, true));
        }
        boolean vacant = riders.isEmpty() && level.players().stream().noneMatch(player ->
                eligible(player) && Math.abs(player.getY() - top.y) < 2 && horizontalDistance(player, top) < 1.5);
        boolean called = !route.cyclic() && riders.isEmpty() && calledFrom(level, opposite, top);
        PlatformMotion requested = state.demand(route, vacant, boarding, called);
        if (requested.direction() == 0 || requested.ticksLeft() > 0) return requested;

        PlatformMotion next = requested.advance(route);
        Vec3 nextTop = route.at(next.progress());
        Vec3 step = nextTop.subtract(top);
        return movePlatform(level, route, view, riders, deck, nextTop, step, false) ? next : requested.blocked(route);
    }

    @FunctionalInterface
    interface AcceptedStep {
        boolean move(Vec3 nextTop, Vec3 step);
    }

    static PlatformMotion stepControlled(ControlledLiftInstall.Fit fit, PlatformMotion state, boolean boarding,
                                         boolean called, AcceptedStep move) {
        var route = fit.route();
        // The authored stop waits on the rider or opposite-dock condition, with no legacy vacancy/rearm delay.
        if (state.direction() == 0 && !boarding && !called) return state;
        var requested = state.direction() == 0
                ? new PlatformMotion(state.progress(), state.atFarStop() ? -1 : 1, 0, false, 0) : state;
        var next = requested.advance(route);
        var nextTop = route.at(next.progress());
        return move.move(nextTop, nextTop.subtract(route.at(state.progress()))) ? next : state;
    }

    private static boolean movePlatform(ServerLevel level, PlatformRoute route, NovalisPlatformEntity view,
                                        List<Entity> riders, AABB deck, Vec3 nextTop, Vec3 step, boolean controlled) {
        if (!level.isPositionEntityTicking(BlockPos.containing(nextTop))) return false;
        if (!controlled && !route.cyclic() && step.y < 0 && level.players().stream().anyMatch(player ->
                eligible(player) && view.getY() - player.getY() > .675 && view.getY() - player.getY() < 3
                        && horizontalDistance(player, view.position()) < 2.1225)) {
            return false;
        }
        if (riders.stream().anyMatch(rider -> rider instanceof ServerPlayer player
                && (!(player.connection instanceof PlatformMovement movement) || !movement.canCarryOnPlatform()))) {
            return false;
        }
        var contacts = level.getEntities(view, deck.expandTowards(step), actor -> body(actor) && !riders.contains(actor)
                && PlatformSweep.hits(deck, step, actor.getBoundingBox()));
        var pushed = PlatformSweep.sidePushes(level, view, step, contacts, riders, deck::intersects,
                NovalisPlatforms::body, surface -> false);
        if (pushed == null) return false;
        var moved = new ArrayList<>(riders);
        moved.addAll(pushed);
        if (!clearBodies(deck, riders, Entity::getBoundingBox, (entity, box) -> {
            var mover = entity == null ? view : entity;
            var occupied = obstacles(level, view, box, step, moved);
            if (!controlled) return PlatformSweep.clear(level, mover, box, step, occupied);
            var swept = box.expandTowards(step);
            return controlledVolumeLoaded(level, swept) && clearLoadedVolume(level, mover, box, step, swept, occupied);
        })) return false;
        view.publishAcceptedPose(nextTop, step, riders, pushed);
        return true;
    }

    private static boolean clearArrival(ServerLevel level, NovalisPlatformEntity view,
                                        ControlledLiftInstall.Fit fit, Vec3 nextTop) {
        AABB dock;
        if (nextTop.equals(fit.route().stop(false))) dock = fit.lowerDock();
        else if (nextTop.equals(fit.route().stop(true))) dock = fit.upperDock();
        else return true;
        return PlatformSweep.clear(level, view, dock, Vec3.ZERO, List.of());
    }

    static <T> boolean clearBodies(AABB deck, List<T> riders, Function<T, AABB> box, BiPredicate<T, AABB> clear) {
        return clear.test(null, deck) && riders.stream().allMatch(rider -> clear.test(rider, box.apply(rider)));
    }

    private static boolean calledFrom(ServerLevel level, Vec3 opposite, Vec3 top) {
        var call = new AuthoredGroundedInput(player -> player.distanceToSqr(opposite) <= CALL_RADIUS * CALL_RADIUS,
                player -> player.distanceToSqr(opposite) < player.distanceToSqr(top));
        return level.players().stream().anyMatch(player -> call.matches(level, player));
    }

    private static List<AABB> obstacles(ServerLevel level, @Nullable NovalisPlatformEntity platform, AABB area,
                                        Vec3 step, List<Entity> moved) {
        return level.getEntities(platform, area.expandTowards(step), entity -> body(entity) && !moved.contains(entity))
                .stream().map(Entity::getBoundingBox).toList();
    }

    private static boolean body(Entity entity) {
        return !entity.isSpectator() && !entity.isRemoved()
                && (entity instanceof LivingEntity living && living.isAlive()
                    || entity instanceof ItemEntity || entity.canBeCollidedWith());
    }

    private static boolean eligible(Entity entity) {
        return !entity.isSpectator() && !entity.isPassenger() && !entity.isVehicle() && !entity.noPhysics
                && (!(entity instanceof LivingEntity living) || living.isAlive() && !living.isSleeping())
                && (!(entity instanceof Player player) || !player.getAbilities().flying);
    }

    private static boolean rider(Entity entity, AABB deck) {
        return body(entity) && eligible(entity) && !(entity instanceof NovalisPlatformEntity)
                && entity.getDeltaMovement().y <= CONTACT && supported(deck, entity.getBoundingBox());
    }

    private static boolean supported(AABB deck, AABB body) {
        return Math.abs(body.minY - deck.maxY) < CONTACT && body.maxX > deck.minX && body.minX < deck.maxX
                && body.maxZ > deck.minZ && body.minZ < deck.maxZ;
    }

    private static boolean staticFooting(ServerLevel level, Entity entity) {
        Vec3 feet = entity.position();
        var sole = new AABB(feet.x - .0625, feet.y - CONTACT, feet.z - .0625,
                feet.x + .0625, feet.y, feet.z + .0625);
        return level.getBlockCollisions(entity, sole).iterator().hasNext()
                || NovalisMeshContacts.supports(level, sole.move(0, CONTACT, 0), CONTACT);
    }

    private static double horizontalDistance(Entity entity, Vec3 top) {
        return Math.hypot(entity.getX() - top.x, entity.getZ() - top.z);
    }

    private void rememberRide(ServerPlayer player) {
        var persisted = player.getPersistentData();
        for (var view : views.values()) {
            if (!view.isRemoved() && rider(player, view.getBoundingBox()) && !staticFooting(player.serverLevel(), player)) {
                var tag = new CompoundTag();
                tag.putInt("Placement", view.route().placement());
                tag.putDouble("Progress", state(view.route()).progress());
                tag.putUUID("Entity", view.getUUID());
                persisted.put(RIDE_TAG, tag);
                return;
            }
        }
        persisted.remove(RIDE_TAG);
    }

    /** Vanilla's floating check only looks for blocks. Recognize actual cap contact, not a rider tag. */
    public static boolean hasCurrentDeckFooting(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (KerwanTowerPreview.supports(player)) return true;
        var registration = LEVEL_ROUTES.get(level.dimension());
        if (registration != null && !registration.ready(level)) registration = null;
        var staged = controlled(level);
        if ((registration == null && staged == null) || !eligible(player)) return false;
        return registration != null && get(level, registration).hasDeckFooting(level, player)
                || staged != null && get(level, staged).hasDeckFooting(level, player);
    }

    private boolean hasDeckFooting(ServerLevel level, ServerPlayer player) {
        var body = player.getBoundingBox();
        for (var view : views.values()) {
            var deck = view.getBoundingBox();
            if (Math.abs(body.minY - deck.maxY) < .001 && supported(deck, body)
                    && !view.isRemoved() && level.getEntity(view.getUUID()) == view
                    && PlatformSweep.loaded(level, body.minmax(deck)) && level.noBlockCollision(view, deck)
                    && NovalisMeshContacts.clear(level, deck) && NovalisMeshContacts.clear(level, body)) {
                return true;
            }
        }
        return false;
    }

    /** Resume only the same loaded, live deck and exact supported pose; otherwise use normal visit recovery. */
    public static boolean hasSavedSupport(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!level.getServer().isSameThread() || !level.dimension().equals(NovalisLevel.LEVEL)
                || !eligible(player)) return false;
        var tag = player.getPersistentData().getCompound(RIDE_TAG);
        var route = route(level, tag.getInt("Placement"));
        if (route == null || !tag.hasUUID("Entity") || !tag.contains("Progress", Tag.TAG_DOUBLE)) return false;
        var platforms = get(level, LEVEL_ROUTES.get(level.dimension()));
        var view = platforms.views.get(route.placement());
        double progress = platforms.state(route).progress();
        if (view == null || view.isRemoved() || level.getEntity(view.getUUID()) != view
                || !view.getUUID().equals(tag.getUUID("Entity")) || progress != tag.getDouble("Progress")
                || !route.at(progress).equals(view.position())) return false;

        var body = player.getDimensions(Pose.STANDING).makeBoundingBox(player.position());
        var deck = view.getBoundingBox();
        var area = body.minmax(deck);
        var standing = Shapes.create(body);
        return supported(deck, body) && Math.abs(body.minY - deck.maxY) < 1E-6
                && Math.abs(player.getX() - view.getX()) < route.halfWidth() - .0625
                && Math.abs(player.getZ() - view.getZ()) < route.halfWidth() - .0625
                && PlatformSweep.loaded(level, area) && level.getWorldBorder().isWithinBounds(area)
                && area.minY >= level.getMinBuildHeight() && area.maxY <= level.getMaxBuildHeight()
                && NovalisExteriorWater.contact(level, body) == null
                // Vanilla's entity-collision query expands the box and reports a flush floor as an
                // obstacle. Test exact overlap separately while retaining native block clearance.
                && !body.intersects(deck) && level.noBlockCollision(view, deck) && level.noBlockCollision(player, body)
                && NovalisMeshContacts.clear(level, deck) && NovalisMeshContacts.clear(level, body)
                && level.getEntityCollisions(player, body).stream()
                    .noneMatch(shape -> Shapes.joinIsNotEmpty(shape, standing, BooleanOp.AND))
                && level.getEntities(player, body, NovalisPlatforms::body).isEmpty()
                && BlockPos.betweenClosedStream(body.expandTowards(0, -1.0 / 1024, 0).deflate(1E-7)).noneMatch(pos ->
                     EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos)) || !level.getFluidState(pos).isEmpty());
    }

    /** Reject a profile that would embed a cap or grounded center rider anywhere on a supported stroke. */
    public static void validateOriginal(TriangleMesh mesh) throws IOException {
        validateOriginal(mesh, NovalisLevel.LEVEL);
    }

    public static void validateOriginal(TriangleMesh mesh, ResourceKey<Level> dimension) throws IOException {
        var registration = LEVEL_ROUTES.get(dimension);
        if (registration == null) throw new IllegalArgumentException("Unregistered platform level " + dimension.location());
        validateOriginal(mesh, registration.routes());
    }

    public static void validateOriginal(TriangleMesh mesh, List<PlatformRoute> routes) throws IOException {
        var standing = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        for (var placement : routes) {
            PlatformRoute route = placement.forTerrain(true);
            Vec3 from = route.stops().getFirst();
            for (int tick = 1; tick <= route.travelTicks(); tick++) {
                Vec3 to = route.at(tick / (double) route.travelTicks());
                if (!NovalisMeshContacts.clearSweep(mesh, route.deck(from), to.subtract(from))
                        || !NovalisMeshContacts.clearSweep(mesh, route.deck(to), from.subtract(to))
                        || !NovalisMeshContacts.clearSweep(mesh, standing.move(from), to.subtract(from))
                        || !NovalisMeshContacts.clearSweep(mesh, standing.move(to), from.subtract(to))) {
                    throw new IOException("Original lift stroke intersects terrain at placement " + route.placement());
                }
                from = to;
            }
        }
    }
}
