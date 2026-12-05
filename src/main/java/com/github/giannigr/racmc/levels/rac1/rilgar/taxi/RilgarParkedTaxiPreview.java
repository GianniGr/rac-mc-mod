package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews.Identity;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews.Surface;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.TaxiRoute.Stop;
import com.github.giannigr.racmc.gameplay.taxi.StandingTaxi.Status;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRiders;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** Local playtest: exact class collision on an empty, parked seated taxi. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarParkedTaxiPreview {
    private static final boolean ENABLED = Boolean.getBoolean("racmc.rilgarParkedTaxiPreview");
    private static final Map<Level, RilgarParkedTaxiPreview> LEVELS = new IdentityHashMap<>();

    private record Dock(Stop stop, Pose pose, RilgarTaxiHull.Posed geometry, int placement) {
        boolean matches(RilgarTaxiEntity taxi) {
            return taxi.position().equals(pose.pivot()) && Mth.wrapDegrees(taxi.getYRot()) == pose.yaw();
        }

        boolean touches(Entity entity) {
            var body = entity.getBoundingBox();
            return geometry.solid().overlaps(body) || geometry.supports(body);
        }
    }

    private final Level level;
    private final TriangleMesh baked;
    private final long generation;
    private final Map<Stop, Dock> docks = new EnumMap<>(Stop.class);
    private final Supplier<List<Surface>> provider = this::surfaces;

    private RilgarParkedTaxiPreview(Level level, RilgarTaxiHull hull, TriangleMesh baked, long generation) {
        this.level = level;
        this.baked = baked;
        this.generation = generation;
        for (var stop : Stop.values()) {
            var seated = stop.departure().pose(0);
            var pose = new Pose(seated.pivot(), seated.yaw());
            if (hull.sweep(new TriangleSweep(baked), new Segment(pose, pose, 0)) == null) {
                int id = stop == Stop.LANDING ? RilgarTaxiCollision.WATERFRONT_CAB : RilgarTaxiCollision.PLAZA_CAB;
                docks.put(stop, new Dock(stop, pose, hull.pose(pose), id));
            }
        }
    }

    static synchronized void attach(Level level, RilgarTaxiHull hull, TriangleMesh baked, long generation) {
        if (!ENABLED || level instanceof ServerLevel server && !server.getServer().isSingleplayer()
                || LevelTriangleMeshes.baked(level) != baked || LEVELS.containsKey(level)) return;
        var view = new RilgarParkedTaxiPreview(level, hull, baked, generation);
        LEVELS.put(level, view);
        MovingTriangleViews.attach(level, view.provider);
    }

    static synchronized @Nullable RilgarParkedTaxiPreview get(Level level) {
        return LEVELS.get(level);
    }

    @SubscribeEvent
    private static synchronized void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            var view = LEVELS.remove(level);
            if (view != null) MovingTriangleViews.detach(level, view.provider);
        }
    }

    void enable(ServerLevel server, Stop stop, RilgarTaxiEntity taxi) {
        var dock = docks.get(stop);
        if (dock == null || taxi.parkedDeck() != null || taxi.isVehicle() || !dock.matches(taxi)
                || LevelTriangleMeshes.baked(level) != baked || taxi.isInvisible()
                || TaxiRiders.readiness(server, dock.geometry.bounds()) != Status.READY
                || hasOccupant(dock, taxi, entity -> dock.geometry.solid().overlaps(entity.getBoundingBox()))) return;
        for (var shape : server.getBlockCollisions(taxi, dock.geometry.bounds())) {
            if (shape.toAabbs().stream().anyMatch(dock.geometry.solid()::overlaps)) return;
        }
        taxi.parkedDeck(stop);
    }

    boolean occupied(@Nullable RilgarTaxiEntity taxi) {
        if (taxi == null || taxi.parkedDeck() == null) return false;
        var dock = docks.get(taxi.parkedDeck());
        return dock != null && hasOccupant(dock, taxi, dock::touches);
    }

    private boolean hasOccupant(Dock dock, RilgarTaxiEntity taxi, Predicate<Entity> touches) {
        var area = dock.geometry.bounds().inflate(.01);
        return level.players().stream().anyMatch(player -> area.intersects(player.getBoundingBox())
                        && TaxiRiders.occupant(player) && touches.test(player))
                || !level.getEntities(taxi, area, entity -> TaxiRiders.occupant(entity) && touches.test(entity)).isEmpty();
    }

    private List<Surface> surfaces() {
        if (LevelTriangleMeshes.baked(level) != baked) return List.of();
        var result = new ArrayList<Surface>(docks.size());
        for (var dock : docks.values()) {
            for (var taxi : level.getEntitiesOfClass(RilgarTaxiEntity.class, dock.geometry.bounds(),
                    entity -> entity.parkedDeck() == dock.stop && !entity.isRemoved() && !entity.isInvisible()
                            && dock.matches(entity))) {
                var identity = new Identity(dock.placement, generation, taxi.getId());
                result.add(new Surface(identity, dock.geometry.bounds(), dock.geometry.solid()));
            }
        }
        return result;
    }
}
