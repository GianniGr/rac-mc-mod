package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.crank.CrankMechanism;
import com.github.giannigr.racmc.gameplay.crank.CrankPlacement;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Loaded, full-footprint path and support tests for scripted player motion. */
final class MechanismOperatorPath {
    record Standing(Vec3 feet, AABB sweptBody) {}

    private static final double MAX_RISE = .45;
    private static final double MAX_DROP = .55;
    private static final double EPSILON = 2e-6;
    private static final double SUPPORT_DEPTH = .003;
    private static final double CROSSING_STEP = 1.0 / 64;

    private MechanismOperatorPath() {}

    static Optional<Standing> resolve(ServerLevel level, CrankPlacement placement, ServerPlayer player,
                                       CrankMechanism.Motion motion) {
        Vec3 from = motion.fromFeet();
        Vec3 to = motion.desiredFeet();
        if (!Double.isFinite(from.lengthSqr()) || !Double.isFinite(to.lengthSqr())
                || from.distanceToSqr(player.position()) > EPSILON * EPSILON || player.level() != level
                || Math.abs(to.y - from.y) > EPSILON
                || to.distanceToSqr(from) > 4
                || NovalisMechanismCollision.blocksRay(level, player.getEyePosition(), placement.anchor().add(0, .45, 0))) {
            return Optional.empty();
        }
        AABB start = player.getBoundingBox();
        AABB destination = start.move(to.subtract(from));
        AABB bounds = start.minmax(destination).expandTowards(0, MAX_RISE, 0).expandTowards(0, -MAX_DROP, 0);
        CollisionGetter blocks = NovalisTerrainSupport.loadedBlocks(level, bounds);
        if (blocks == null) {
            return Optional.empty();
        }
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        var fixed = new ArrayList<AABB>();
        for (VoxelShape shape : blocks.getBlockCollisions(player, bounds)) {
            fixed.addAll(shape.toAabbs());
        }
        for (Entity entity : level.getEntities(player, bounds, e -> !e.isSpectator() && !e.noPhysics && e.isAlive())) {
            fixed.add(entity.getBoundingBox());
        }
        var mechanisms = NovalisMechanismCollision.pieces(level, bounds);
        if (!clear(start, Vec3.ZERO, fixed, mesh, mechanisms)) {
            return Optional.empty();
        }

        AABB probe = destination.move(0, MAX_RISE, 0);
        double height = supportY(blocks, player, mesh, probe);
        if (!Double.isFinite(height) || from.equals(to) && Math.abs(height - from.y) > SUPPORT_DEPTH) {
            return Optional.empty();
        }
        if (from.equals(to)) {
            height = from.y;
        }
        height += from.equals(to) ? 0 : EPSILON;
        Vec3 horizontal = to.subtract(from);
        AABB end = destination.move(0, height - to.y, 0);
        if (!clear(end, Vec3.ZERO, fixed, mesh, mechanisms)) {
            return Optional.empty();
        }
        AABB path = crossing(level, blocks, start, horizontal, end, fixed, mesh, mechanisms);
        return path == null ? Optional.empty() : Optional.of(new Standing(new Vec3(to.x, height, to.z), path));
    }

    private static AABB crossing(ServerLevel level, CollisionGetter blocks, AABB start, Vec3 horizontal, AABB end, List<AABB> fixed,
                                   TriangleMesh mesh, List<MechanismBox> mechanisms) {
        // The middle of a short chord can have higher support than either endpoint.
        // Test a bounded step-up path, then land at the exact resolved support height.
        double rise = Math.max(0, end.minY - start.minY);
        while (rise <= MAX_RISE) {
            if (!clear(start, new Vec3(0, rise, 0), fixed, mesh, mechanisms)) {
                return null;
            }
            AABB raised = start.move(0, rise, 0);
            AABB crossed = raised.move(horizontal);
            AABB path = raised.minmax(start).minmax(end).minmax(crossed);
            if (clear(raised, horizontal, fixed, mesh, mechanisms)
                    && clear(crossed, new Vec3(0, end.minY - crossed.minY, 0), fixed, mesh, mechanisms)
                    && dryAndSafe(blocks, path) && NovalisExteriorWater.contact(level, path) == null) {
                return path;
            }
            if (horizontal.lengthSqr() == 0) {
                break;
            }
            rise += CROSSING_STEP;
        }
        return null;
    }

    private static double supportY(CollisionGetter blocks, ServerPlayer player, TriangleMesh mesh, AABB probe) {
        double depth = MAX_RISE + MAX_DROP;
        var blockShapes = new ArrayList<VoxelShape>();
        blocks.getBlockCollisions(player, probe.expandTowards(0, -depth, 0)).forEach(blockShapes::add);
        double hit = Shapes.collide(Axis.Y, probe, blockShapes, -depth);
        if (mesh != null) {
            var sweep = mesh.sweep(probe, new Vec3(0, -depth, 0));
            if (sweep.embedded()) {
                return Double.NaN;
            }
            var contact = sweep.contact().orElse(null);
            if (contact != null) {
                if (-depth * contact.fraction() >= hit && contact.normal().y < Math.sqrt(.5)) {
                    return Double.NaN;
                }
                hit = Math.max(hit, -depth * contact.fraction());
            }
        }
        return hit > -depth ? probe.minY + hit : Double.NaN;
    }

    private static boolean clear(AABB body, Vec3 delta, List<AABB> fixed, TriangleMesh mesh,
                                 List<MechanismBox> mechanisms) {
        AABB bounds = body.expandTowards(delta).deflate(EPSILON);
        if (fixed.stream().anyMatch(bounds::intersects)
                || mechanisms.stream().anyMatch(piece -> piece.sweep(body.deflate(EPSILON), delta) < 1)) {
            return false;
        }
        if (mesh == null) {
            return true;
        }
        var sweep = mesh.sweep(body.deflate(EPSILON), delta);
        return !sweep.embedded() && sweep.contact().filter(contact -> contact.fraction() < 1).isEmpty();
    }

    private static boolean dryAndSafe(CollisionGetter blocks, AABB path) {
        return BlockPos.betweenClosedStream(path.deflate(EPSILON))
                .noneMatch(pos -> EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos))
                        || !blocks.getFluidState(pos).isEmpty());
    }
}
