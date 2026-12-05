package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformSweep;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Explicit admission for an exact, translating rigid hull. Legacy moving surfaces are obstacles. */
public final class Rac1MovingLedge {
    private static final double EPSILON = 1e-6;

    public record Key(ResourceLocation provider, int placement, UUID incarnation) {}

    public record Stamp(Key key, long revision, Vec3 pivot) {
        public boolean valid() {
            return key.placement() >= 0 && revision >= 0 && Double.isFinite(pivot.lengthSqr());
        }
    }

    /** Face IDs are stable local mesh indices, shared by collision and material lookup. */
    public record Hull(TriangleMesh mesh, List<Integer> types, AABB bounds) {
        public Hull {
            types = List.copyOf(types);
            if (mesh.size() == 0 || mesh.size() != types.size()) throw new IllegalArgumentException("Invalid ledge hull");
        }
    }

    /** The publisher completes this only after its accepted server Post stage, including dwell. */
    public record Snapshot(Level level, Hull hull, Stamp stamp, long postTick, @Nullable Stamp predecessor) {
        public TriangleMesh.Placed placed() {
            return new TriangleMesh.Placed(hull.mesh(), stamp.pivot(), hull.bounds().move(stamp.pivot()));
        }

        boolean follows(Snapshot prior, long tick) {
            if (level != prior.level || hull != prior.hull || postTick != tick || prior.postTick != tick - 1
                    || !stamp.valid() || !prior.stamp.valid() || !stamp.key().equals(prior.stamp.key())
                    || !prior.stamp.equals(predecessor)) return false;
            if (stamp.pivot().equals(prior.stamp.pivot())) return stamp.equals(prior.stamp);
            return stamp.revision() > prior.stamp.revision() && stamp.revision() - prior.stamp.revision() == 1;
        }

        boolean samePose(Snapshot other) {
            return level == other.level && hull == other.hull && stamp.equals(other.stamp);
        }
    }

    private Rac1MovingLedge() {}

    public enum Replay { READY, PENDING, BLOCKED }

    public static boolean matches(Level level, Stamp stamp) {
        var exact = MovingTriangleViews.ledge(level, stamp.key());
        return exact != null && exact.stamp().equals(stamp) && covered(level, exact.placed().bounds().inflate(1));
    }

    /** Read-only owner playback proof. No replay may install a new platform pose. */
    public static Replay replay(Player player, Rac1LedgeNetwork.MovingFrame frame, boolean alreadyApplied) {
        var level = player.level();
        var exact = MovingTriangleViews.ledge(level, frame.pose().key());
        if (exact == null || !exact.stamp().equals(frame.pose())) return Replay.PENDING;
        var current = player.getBoundingBox();
        if (!covered(level, exact.placed().bounds().inflate(1)) || !covered(level, current.inflate(1))) return Replay.PENDING;
        if (alreadyApplied) return clearTravel(player, current, Vec3.ZERO) ? Replay.READY : Replay.BLOCKED;
        var pivot = frame.priorPivot();
        var previousHull = new TriangleMesh.Placed(exact.hull().mesh(), pivot, exact.hull().bounds().move(pivot));
        var delta = frame.start().subtract(player.position());
        // A predicted approach or a skipped delivery may differ from the accepted origin. Validate that
        // real correction separately against both hull positions before replaying any accepted leg.
        if (delta.lengthSqr() > .75 * .75 || !clearTravel(player, current, delta)
                || !clearHull(previousHull, upright(player, current), delta)) return Replay.BLOCKED;
        var body = current.move(delta);
        var follow = frame.ends().getFirst().subtract(frame.start());
        if (!covered(level, previousHull.bounds().minmax(exact.placed().bounds()).inflate(1))
                || !clearHull(previousHull, upright(player, body), follow.subtract(exact.stamp().pivot().subtract(pivot)))) {
            return Replay.BLOCKED;
        }
        var feet = frame.start();
        for (var end : frame.ends()) {
            var step = end.subtract(feet);
            if (!clearTravel(player, body, step)) return Replay.BLOCKED;
            body = body.move(step);
            feet = end;
        }
        return Replay.READY;
    }

    public static boolean covered(Level level, AABB area) {
        if (!Rac1LedgeProbe.loaded(level, area)) return false;
        if (!(level instanceof ServerLevel server)) return true;
        return NovalisTerrainSupport.requiredChunks(area).stream()
                .allMatch(chunk -> server.areEntitiesLoaded(chunk.toLong()));
    }

    /** Sweep both the body in the accepted world and its motion relative to the transitioning hull. */
    static boolean clearFollow(Player player, AABB body, Vec3 bodyDelta, Snapshot before, Snapshot after) {
        Vec3 hullDelta = after.stamp.pivot().subtract(before.stamp.pivot());
        return covered(player.level(), before.placed().bounds().minmax(after.placed().bounds()).inflate(1))
                && clearHull(before.placed(), upright(player, body), bodyDelta.subtract(hullDelta))
                && clearTravel(player, body, bodyDelta);
    }

    /** Each committed held leg uses a full upright box and an exact straight segment. */
    static boolean clearTravel(Player player, AABB current, Vec3 step) {
        if (!Double.isFinite(step.lengthSqr())) return false;
        var level = player.level();
        var body = upright(player, current);
        var swept = body.expandTowards(step);
        var area = swept.inflate(EPSILON);
        if (!covered(level, area.inflate(1)) || !level.getWorldBorder().isWithinBounds(swept)
                || swept.minY < level.getMinBuildHeight() || swept.maxY > level.getMaxBuildHeight()
                || level.containsAnyLiquid(swept.deflate(EPSILON))) return false;
        var world = MovingTriangleViews.movement(level, area);
        if (!world.ready() || world.mesh() == null || !clearMesh(world.mesh(), body, step)) return false;
        for (var shape : level.getBlockCollisions(player, area)) {
            if (shape.toAabbs().stream().anyMatch(box -> PlatformSweep.hits(body, step, box))) return false;
        }
        for (var entity : level.getEntities(player, area, Rac1MovingLedge::occupies)) {
            if (PlatformSweep.hits(body, step, entity.getBoundingBox())) return false;
        }
        return NovalisMechanismCollision.pieces(level, area).stream().noneMatch(piece ->
                    piece.overlaps(body) || piece.overlaps(body.move(step)) || piece.sweep(body, step) < 1)
                && WaterworksStones.nativeTops(level, area).stream().allMatch(top -> clearHull(top, body, step));
    }

    static boolean occupies(Entity actor) {
        return actor.isAlive() && !actor.isSpectator() && !actor.noPhysics;
    }

    private static AABB upright(Player player, AABB current) {
        var feet = new Vec3((current.minX + current.maxX) * .5, current.minY, (current.minZ + current.maxZ) * .5);
        return current.minmax(player.getDimensions(Pose.STANDING).makeBoundingBox(feet));
    }

    private static boolean clearMesh(TriangleMesh mesh, AABB body, Vec3 step) {
        var sweep = mesh.sweep(body, step);
        return !sweep.embedded() && !mesh.overlaps(body.move(step))
                && sweep.contact().filter(hit -> !TriangleMovement.reaches(step.scale(hit.fraction()), step)).isEmpty();
    }

    private static boolean clearHull(TriangleMesh.Placed hull, AABB body, Vec3 step) {
        return clearMesh(hull.mesh(), body.move(hull.origin().reverse()), step);
    }

    static boolean supported(Snapshot snapshot, AABB body) {
        return snapshot.placed().sweep(body, new Vec3(0, -1e-4, 0)).contact()
                .filter(hit -> hit.normal().y > .7).isPresent();
    }
}
