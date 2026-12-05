package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import com.github.giannigr.racmc.gameplay.trigger.AuthoredGroundedInput;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/** Level-01 grounded flow. Only collision-accepted displacement is sent to the local rider. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WaterworksSlide {
    private static final double MAX_SETTLE = .32;
    private static final int RUNOUT_TICKS = 10;
    private static final Map<Level, WaterworksSlide> SLIDES = Collections.synchronizedMap(new WeakHashMap<>());

    private final Rac1StaticCollision.Result collision;
    private final WaterworksRoute route;
    private final AABB vicinity;
    private final Map<ServerPlayer, Ride> rides = new WeakHashMap<>();
    private final Map<ServerPlayer, Vec3> blockedAt = new WeakHashMap<>();
    private final Map<Player, Integer> localFrames = new WeakHashMap<>();

    private enum Clearance { CLEAR, UNAVAILABLE, BLOCKED }

    private record Step(WaterworksRoute.Sample sample, double speed, Vec3 heading, int runoutTicks, Vec3 displacement) {
        double minimumProgress() {
            return Math.max(.002, displacement.dot(heading) * .15);
        }
    }

    private record Ride(Step step, long tick, WeakReference<PlatformMovement> connection, int teleport) {
        boolean matches(ServerPlayer player) {
            var movement = connection.get();
            if (movement == null) return false;
            return movement == player.connection && teleport == movement.platformTeleportId();
        }
    }

    private WaterworksSlide(Rac1StaticCollision.Result collision, WaterworksRoute route) {
        this.collision = collision;
        this.route = route;
        this.vicinity = route.paths().stream().flatMap(java.util.Collection::stream)
                .map(point -> new AABB(point, point)).reduce(AABB::minmax).orElseThrow().inflate(WaterworksRoute.REACH);
    }

    public static void attach(Level level, Rac1StaticCollision.Result collision, WaterworksRoute route) {
        SLIDES.put(level, new WaterworksSlide(collision, route));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) SLIDES.remove(level);
    }

    public static void updateLocalFrame(Player player, boolean ownsSlide) {
        var slide = SLIDES.get(player.level());
        if (slide != null && player.level().isClientSide()) {
            if (ownsSlide) slide.localFrames.put(player, player.tickCount);
            else slide.localFrames.remove(player);
        }
    }

    public static boolean suppressBasinContact(Player player) {
        var slide = SLIDES.get(player.level());
        if (slide == null || !slide.inSlidePosition(player)) return false;
        if (player instanceof ServerPlayer server) {
            return slide.owns(server);
        }
        Integer frame = slide.localFrames.get(player);
        return frame != null && recent(player.tickCount, frame);
    }

    private static boolean recent(long now, long tick) {
        long age = now - tick;
        return age >= 0 && age <= 1;
    }

    private boolean owns(ServerPlayer player) {
        var ride = liveRide(player);
        if (ride == null || !ready(player) || competing(player)) return false;
        if (ride.tick() == player.level().getGameTime()) return true;
        // Native fluid sampling precedes the post-tick carry. Bridge that interval only
        // for an accepted ride whose next step still passes the shared clearance checks.
        var step = plan(player, ride);
        return step != null && clearance(player, step) == Clearance.CLEAR;
    }

    private @Nullable Ride liveRide(ServerPlayer player) {
        var ride = rides.get(player);
        return ride != null && ride.matches(player) && recent(player.level().getGameTime(), ride.tick()) ? ride : null;
    }

    private boolean inSlidePosition(Player player) {
        return onFoot(player) && vicinity.contains(player.position()) && player.getDeltaMovement().y <= .08;
    }

    private static boolean ready(ServerPlayer player) {
        return player.level().tickRateManager().runsNormally()
                && player.connection instanceof PlatformMovement movement
                && player.connection.isAcceptingMessages() && movement.canCarryOnPlatform();
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var slide = SLIDES.get(player.level());
        if (slide == null) return;
        Vec3 accepted = slide.advance(player);
        if (!accepted.equals(Vec3.ZERO)) {
            PlatformCarryNetwork.sendWaterworksFlow(player, accepted, slide.rides.containsKey(player));
        }
    }

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var old = SLIDES.get(player.server.getLevel(event.getFrom()));
        if (old != null) {
            old.rides.remove(player);
            old.blockedAt.remove(player);
        }
    }

    static @Nullable WaterworksSlide get(Level level) {
        return SLIDES.get(level);
    }

    WaterworksRoute route() {
        return route;
    }

    int activePath(ServerPlayer player) {
        return inSlidePosition(player) && owns(player) ? rides.get(player).step().sample().path() : -1;
    }

    Vec3 advance(ServerPlayer player) {
        if (!ready(player) || !inSlidePosition(player) || competing(player)) {
            rides.remove(player);
            blockedAt.remove(player);
            return Vec3.ZERO;
        }
        var movement = (PlatformMovement) player.connection;
        int teleport = movement.platformTeleportId();
        Level level = player.level();
        Vec3 feet = player.position();
        Vec3 blocked = blockedAt.get(player);
        if (blocked != null && blocked.distanceToSqr(feet) < .25) return Vec3.ZERO;
        blockedAt.remove(player);

        var step = plan(player, liveRide(player));
        var clearance = step == null ? Clearance.UNAVAILABLE : clearance(player, step);
        if (clearance != Clearance.CLEAR) {
            rides.remove(player);
            if (clearance == Clearance.BLOCKED) blockedAt.put(player, feet);
            return Vec3.ZERO;
        }

        player.move(MoverType.SELF, step.displacement());
        var ride = new Ride(step, level.getGameTime(), new WeakReference<>(movement), teleport);
        if (!canPublish(player, level, ride)) {
            rides.remove(player);
            return Vec3.ZERO;
        }
        Vec3 actual = player.position().subtract(feet);
        if (!player.onGround() && actual.dot(step.heading()) >= step.minimumProgress()) {
            // Descend onto nearby supported terrain after the horizontal step. With no floor,
            // leave gravity to vanilla rather than moving through the air toward a guide point.
            var support = collision.mesh().sweep(player.getBoundingBox(), new Vec3(0, -MAX_SETTLE, 0)).contact();
            if (support.filter(hit -> hit.normal().y > .35).isEmpty()) {
                rides.remove(player);
                return actual;
            }
            player.move(MoverType.SELF, new Vec3(0, -MAX_SETTLE, 0));
            if (!canPublish(player, level, ride)) {
                rides.remove(player);
                return Vec3.ZERO;
            }
            actual = player.position().subtract(feet);
        }
        // Sloped, triangulated floor can clip one axis without blocking the route.
        // Only the final accepted displacement can establish ownership.
        if (actual.dot(step.heading()) < step.minimumProgress()) {
            rides.remove(player);
            blockedAt.put(player, player.position());
            return actual;
        }
        if (player.onGround()) player.resetFallDistance();
        if (SLIDES.get(level) == this && inSlidePosition(player) && !competing(player)) rides.put(player, ride);
        else rides.remove(player);
        return actual;
    }

    private static boolean canPublish(ServerPlayer player, Level level, Ride ride) {
        return player.level() == level && ride.matches(player) && ready(player);
    }

    private @Nullable Step plan(ServerPlayer player, @Nullable Ride ride) {
        var last = ride == null ? null : ride.step();
        Vec3 feet = player.position();
        var sample = last == null ? entry(player) : route.nearest(feet, last.sample());
        if (sample == null) return null;
        if (last != null && (last.runoutTicks() > 0 || sample.remaining() < .08)) {
            int tick = last.runoutTicks() + 1;
            if (tick >= RUNOUT_TICKS) return null;
            var displacement = last.heading().scale(last.speed() * (RUNOUT_TICKS - tick) / RUNOUT_TICKS);
            return new Step(sample, last.speed(), last.heading(), tick, displacement);
        }
        double speed = sample.stepSpeed();
        if (last != null) speed = last.speed() + Math.clamp(speed - last.speed(), -.025, .025);
        var heading = sample.direction();
        Vec3 error = sample.point().subtract(feet);
        Vec3 pull = new Vec3(error.x, 0, error.z).subtract(heading.scale(error.dot(heading)));
        double pullScale = Math.min(.13, .11 / Math.max(1e-8, pull.length()));
        return new Step(sample, speed, heading, 0, heading.scale(speed).add(pull.scale(pullScale)));
    }

    private static Clearance clearance(ServerPlayer player, Step step) {
        if (step.displacement().dot(step.heading()) < step.minimumProgress()) return Clearance.UNAVAILABLE;
        // Use the ordinary block, entity, baked and mechanism sweep. Never place the rider at a spline point.
        AABB horizontal = player.getBoundingBox().expandTowards(step.displacement());
        AABB area = horizontal.inflate(0, Math.max(MAX_SETTLE, player.maxUpStep()), 0);
        if (NovalisTerrainSupport.loadedBlocks(player.serverLevel(), area) == null) return Clearance.UNAVAILABLE;
        return player.serverLevel().noBlockCollision(player, horizontal) ? Clearance.CLEAR : Clearance.BLOCKED;
    }

    @Nullable WaterworksRoute.Sample entry(Player player) {
        if (!player.onGround() || !TriangleMovement.supported(collision.mesh(), player.getBoundingBox(), .025)) return null;
        return surface(player.position()) == 4 ? route.nearest(player.position(), null) : null;
    }

    int surface(Vec3 feet) {
        var hit = collision.mesh().clip(feet.add(0, .08, 0), feet.add(0, -.38, 0)).orElse(null);
        return hit == null || hit.normal().y < .35 ? -1 : collision.solidSurfaceTypes().get(hit.triangleId()) & 31;
    }

    static boolean onFoot(Player player) {
        return AuthoredGroundedInput.onFoot(player);
    }

    static boolean competing(ServerPlayer player) {
        return CrankServer.ownsTravel(player) || Rac1GoldBoltStage.blocks(player) || Rac1ClankRuntime.ownsTravel(player)
                || SwingshotServer.replacesTravel(player) || NovalisPlatforms.hasCurrentDeckFooting(player);
    }
}
