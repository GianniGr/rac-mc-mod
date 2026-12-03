package com.github.giannigr.racmc.novalis.waterworks;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.crank.CrankServer;
import com.github.giannigr.racmc.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import com.github.giannigr.racmc.novalis.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.novalis.platform.PlatformMovement;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.swingshot.SwingshotServer;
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
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/** Level-01 grounded flow. Only collision-accepted displacement is sent to the local rider. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WaterworksSlide {
    private static final double MAX_SETTLE = .32;
    private static final int RUNOUT_TICKS = 10;
    private static final Map<Level, WaterworksSlide> SLIDES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Player, Long> LOCAL_FRAMES = new WeakHashMap<>();

    private final Rac1StaticCollision.Result collision;
    private final WaterworksRoute route;
    private final AABB vicinity;
    private final Map<ServerPlayer, Ride> rides = new WeakHashMap<>();
    private final Map<ServerPlayer, Vec3> blockedAt = new WeakHashMap<>();

    private record Ride(WaterworksRoute.Sample sample, double speed, Vec3 heading, int runoutTicks) {}

    private WaterworksSlide(Rac1StaticCollision.Result collision, WaterworksRoute route) {
        this.collision = collision;
        this.route = route;
        this.vicinity = route.paths().stream().flatMap(java.util.Collection::stream)
                .map(point -> new AABB(point, point)).reduce(AABB::minmax).orElseThrow().inflate(WaterworksRoute.REACH);
    }

    public static void attach(Level level, Rac1StaticCollision.Result collision, WaterworksRoute route) {
        SLIDES.put(level, new WaterworksSlide(collision, route));
    }

    public static void acceptLocalFrame(Player player) {
        if (SLIDES.containsKey(player.level())) LOCAL_FRAMES.put(player, player.level().getGameTime());
    }

    public static boolean suppressBasinContact(Player player) {
        var slide = SLIDES.get(player.level());
        if (slide == null || !onFoot(player) || !slide.vicinity.contains(player.position())) return false;
        if (player instanceof ServerPlayer server) {
            if (slide.blockedAt.containsKey(server) || competing(server)) return false;
            if (slide.rides.containsKey(server)) return true;
        } else {
            Long frame = LOCAL_FRAMES.get(player);
            if (frame != null && player.level().getGameTime() - frame < 3) return true;
        }
        return slide.entry(player) != null;
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var slide = SLIDES.get(player.level());
        if (slide == null || !player.level().tickRateManager().runsNormally()) return;
        if (!(player.connection instanceof PlatformMovement movement) || !movement.canCarryOnPlatform()) {
            slide.rides.remove(player);
            return;
        }
        Vec3 accepted = slide.advance(player);
        if (!accepted.equals(Vec3.ZERO)) PlatformCarryNetwork.sendGroundFlow(player, accepted);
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
        var ride = rides.get(player);
        return ride == null ? -1 : ride.sample.path();
    }

    Vec3 advance(ServerPlayer player) {
        if (!onFoot(player) || !vicinity.contains(player.position()) || competing(player)
                || player.getDeltaMovement().y > .08) {
            rides.remove(player);
            blockedAt.remove(player);
            return Vec3.ZERO;
        }
        Vec3 feet = player.position();
        Vec3 blocked = blockedAt.get(player);
        if (blocked != null && blocked.distanceToSqr(feet) < .25) return Vec3.ZERO;
        blockedAt.remove(player);

        Ride last = rides.get(player);
        var sample = last == null ? entry(player) : route.nearest(feet, last.sample);
        if (sample == null) {
            rides.remove(player);
            return Vec3.ZERO;
        }
        Vec3 step;
        Ride next;
        if (last != null && (last.runoutTicks > 0 || sample.remaining() < .08)) {
            int tick = last.runoutTicks + 1;
            if (tick >= RUNOUT_TICKS) {
                rides.remove(player);
                return Vec3.ZERO;
            }
            step = last.heading.scale(last.speed * (RUNOUT_TICKS - tick) / RUNOUT_TICKS);
            next = new Ride(sample, last.speed, last.heading, tick);
        } else {
            double speed = sample.stepSpeed();
            if (last != null) speed = last.speed + Math.clamp(speed - last.speed, -.025, .025);
            Vec3 error = sample.point().subtract(feet);
            Vec3 pull = new Vec3(error.x, 0, error.z).subtract(sample.direction().scale(error.dot(sample.direction())));
            double pullScale = Math.min(.13, .11 / Math.max(1e-8, pull.length()));
            step = sample.direction().scale(speed).add(pull.scale(pullScale));
            next = new Ride(sample, speed, sample.direction(), 0);
        }

        // Use the ordinary block, entity, baked and mechanism sweep. Never place the rider at a spline point.
        AABB horizontal = player.getBoundingBox().expandTowards(step);
        AABB area = horizontal.inflate(0, Math.max(MAX_SETTLE, player.maxUpStep()), 0);
        if (NovalisTerrainSupport.loadedBlocks(player.serverLevel(), area) == null) {
            rides.remove(player);
            return Vec3.ZERO;
        }
        if (!player.serverLevel().noBlockCollision(player, horizontal)) {
            rides.remove(player);
            blockedAt.put(player, feet);
            return Vec3.ZERO;
        }
        player.move(MoverType.SELF, step);
        Vec3 actual = player.position().subtract(feet);
        // Sloped, triangulated floor can clip one axis without blocking the route.
        // Stop when the swept step cannot make meaningful forward progress.
        if (actual.dot(next.heading) < Math.max(.002, step.dot(next.heading) * .15)) {
            rides.remove(player);
            blockedAt.put(player, player.position());
            return actual;
        }
        if (!player.onGround()) {
            // Descend onto nearby supported terrain after the horizontal step. With no floor,
            // leave gravity to vanilla rather than moving through the air toward a guide point.
            var support = collision.mesh().sweep(player.getBoundingBox(), new Vec3(0, -MAX_SETTLE, 0)).contact();
            if (support.filter(hit -> hit.normal().y > .35).isEmpty()) {
                rides.remove(player);
                return actual;
            }
            player.move(MoverType.SELF, new Vec3(0, -MAX_SETTLE, 0));
        }
        if (player.onGround()) player.resetFallDistance();
        rides.put(player, next);
        return player.position().subtract(feet);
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
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().flying && !player.noPhysics
                && !player.isPassenger() && !player.isVehicle() && !player.isSleeping();
    }

    static boolean competing(ServerPlayer player) {
        return CrankServer.ownsTravel(player) || Rac1GoldBoltStage.blocks(player) || Rac1ClankRuntime.ownsTravel(player)
                || SwingshotServer.replacesTravel(player) || NovalisPlatforms.hasCurrentDeckFooting(player);
    }
}
