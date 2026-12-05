package com.github.giannigr.racmc.levels.rac1.rilgar.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** Preserves L05 placement #1337 (UID 662) and snaps only to the local upper-plaza floor. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
final class RilgarHostSite {
    static final Vec3 ANCHOR = RilgarCourseTransform.sourceToWorld(294.543213, 225.427826, 100.083786);
    static final float YAW = RilgarCourseTransform.sourceToWorldYaw(-1.588101);
    private static final Vec3 RETURN = RilgarCourseTransform.sourceToWorld(294.51, 223.43, 100.08);
    private static final float RETURN_YAW = RilgarCourseTransform.sourceToWorldYaw(1.55);
    private static final double SNAP_DEPTH = .25;
    private static final double POSITION_EPSILON_SQUARED = 1e-8;
    private static final AABB SITE = new AABB(ANCHOR, ANCHOR).inflate(.01, SNAP_DEPTH + .01, .01);

    private RilgarHostSite() {}

    @SubscribeEvent
    public static void onTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && RilgarRaceCourse.LEVEL.equals(level.dimension())
                && level.getGameTime() % 20 == 0) ensurePlaced(level);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof RilgarRaceHost actor
                && (!atSite(actor) || !RilgarRaceCourse.LEVEL.equals(level.dimension())
                    || findInSite(level) != null)) {
            event.setCanceled(true);
        }
    }

    static @Nullable RilgarRaceHost current(ServerLevel level) {
        if (!RilgarRaceCourse.LEVEL.equals(level.dimension()) || !loaded(level, ANCHOR)) return null;
        return findInSite(level);
    }

    private static @Nullable RilgarRaceHost findInSite(ServerLevel level) {
        return level.getEntities(RilgarRaceHost.TYPE.get(), SITE, RilgarHostSite::atSite)
                .stream().findFirst().orElse(null);
    }

    static void ensurePlaced(ServerLevel level) {
        if (!RilgarRaceCourse.LEVEL.equals(level.dimension()) || !loaded(level, ANCHOR)
                || current(level) != null) return;
        var actor = RilgarRaceHost.TYPE.get().create(level);
        if (actor == null) return;
        Vec3 feet = floor(level, ANCHOR);
        if (feet == null) return;
        actor.moveTo(feet.x, feet.y, feet.z, YAW, 0);
        var bounds = actor.getBoundingBox();
        if (NovalisTerrainSupport.hasSafeSupport(level, actor, bounds)
                && ArrivalOccupancy.clear(level, null, bounds) && level.noCollision(actor, bounds)) {
            level.addFreshEntity(actor);
        }
    }

    static Optional<RilgarRaceLobby.ReturnSpot> returnSpot(ServerPlayer player) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread() || !RilgarRaceCourse.LEVEL.equals(level.dimension())
                || !loaded(level, RETURN)) return Optional.empty();
        Vec3 feet = floor(level, RETURN);
        if (feet == null) return Optional.empty();
        var bounds = player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
        return NovalisTerrainSupport.hasSafeSupport(level, player, bounds)
                && ArrivalOccupancy.clear(level, player, bounds) && level.noCollision(player, bounds)
                ? Optional.of(new RilgarRaceLobby.ReturnSpot(feet, RETURN_YAW)) : Optional.empty();
    }

    private static boolean atSite(RilgarRaceHost actor) {
        Vec3 delta = actor.position().subtract(ANCHOR);
        return !actor.isRemoved() && delta.horizontalDistanceSqr() <= POSITION_EPSILON_SQUARED
                && Math.abs(delta.y) <= SNAP_DEPTH;
    }

    private static boolean loaded(ServerLevel level, Vec3 point) {
        var pos = new ChunkPos(BlockPos.containing(point));
        var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        // FULL block data can arrive before the persistent entity section has loaded.
        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                && level.areEntitiesLoaded(pos.toLong());
    }

    private static @Nullable Vec3 floor(ServerLevel level, Vec3 point) {
        var hit = TriangleRays.clip(level, new ClipContext(point.add(0, SNAP_DEPTH, 0), point.add(0, -SNAP_DEPTH, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return !TriangleRays.misses(hit) && TriangleRays.normal(hit).y >= Math.sqrt(.5)
                ? new Vec3(point.x, hit.getLocation().y, point.z) : null;
    }
}
