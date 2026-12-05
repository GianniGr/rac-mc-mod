package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Loaded-only actor enrollment for both native and original Novalis. No actor blocks or chunk tickets. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisNpcWorld {
    private static final Map<ServerLevel, EnumMap<NovalisNpcSite, NovalisNpc>> VIEWS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final double MAX_FIT = .875;
    private static final double CLEARANCE = .00001;

    private NovalisNpcWorld() {}

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(NovalisLevel.LEVEL)
                && level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator
                && level.tickRateManager().runsNormally() && level.getGameTime() % 10 == 0) {
            refresh(level);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) VIEWS.remove(level);
    }

    static boolean isCurrent(ServerLevel level, NovalisNpc actor) {
        var views = VIEWS.get(level);
        var anchor = actor.site().anchor();
        return views != null && views.get(actor.site()) == actor && level.getEntity(actor.getUUID()) == actor
                && actor.getX() == anchor.x && actor.getZ() == anchor.z && Math.abs(actor.getY() - anchor.y) <= MAX_FIT;
    }

    static void refresh(ServerLevel level) {
        var views = VIEWS.computeIfAbsent(level, key -> new EnumMap<>(NovalisNpcSite.class));
        for (var site : NovalisNpcSite.values()) {
            var old = views.get(site);
            if (old != null && isCurrent(level, old) && old.isAlive()) continue;
            views.remove(site);
            if (old != null && !old.isRemoved()) old.discard();
            var anchor = site.anchor();
            if (!level.isPositionEntityTicking(BlockPos.containing(anchor))
                    || level.players().stream().noneMatch(player -> !player.isSpectator()
                            && player.distanceToSqr(anchor) <= 24 * 24)) continue;
            var actor = NovalisNpc.create(level, site);
            if (fit(level, actor, anchor) && level.addFreshEntity(actor)) views.put(site, actor);
        }
    }

    private static boolean fit(ServerLevel level, NovalisNpc actor, Vec3 anchor) {
        actor.standAt(anchor);
        var probe = actor.getBoundingBox().inflate(0, MAX_FIT, 0);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, probe);
        if (blocks == null) return false;
        AABB above = actor.getBoundingBox().move(0, MAX_FIT, 0);
        var drop = new Vec3(0, -2 * MAX_FIT, 0);
        // A ray down the center can put the corners of a stationary actor inside a slope.
        double support = LevelTriangleMeshes.get(level).flatMap(mesh -> mesh.sweep(above, drop).contact())
                .filter(hit -> hit.normal().y > 0)
                .map(hit -> above.minY + drop.y * hit.fraction()).orElse(Double.NEGATIVE_INFINITY);
        var column = new AABB(above.minX, anchor.y - MAX_FIT, above.minZ, above.maxX, above.minY, above.maxZ);
        for (var shape : blocks.getBlockCollisions(actor, column)) {
            for (AABB box : shape.toAabbs()) {
                if (box.maxY <= above.minY && box.intersects(column)) support = Math.max(support, box.maxY);
            }
        }
        if (!Double.isFinite(support)) return false;
        if (support + CLEARANCE > above.minY) return false;
        actor.standAt(new Vec3(anchor.x, support + CLEARANCE, anchor.z));
        return NovalisTerrainSupport.hasSafeSupport(level, actor, actor.getBoundingBox())
                && Rac1AuthoredObjects.unoccupied(level, actor.getBoundingBox(), actor);
    }
}
