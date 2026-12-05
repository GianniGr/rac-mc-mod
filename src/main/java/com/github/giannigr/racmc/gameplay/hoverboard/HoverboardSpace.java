package com.github.giannigr.racmc.gameplay.hoverboard;

import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarLiquid;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTerrain;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Clips the board and standing rider together, including the admitted Rilgar terrain. */
final class HoverboardSpace {
    static final float WIDTH = 0.78F;
    static final float HEIGHT = 0.24F;
    static final double DECK = 0.18;
    static final double RAMP_STEP = 0.35;
    private static final double BLOCK_STEP = 1.0;
    private static final double CONTACT = 0.08;
    private static final double EPSILON = 1.0E-6;

    record Path(List<Vec3> offsets, Vec3 end, boolean blocked) {}

    static AABB bounds(Rac1Hoverboard board, ServerPlayer rider, Vec3 feet) {
        return board.getType().getDimensions().makeBoundingBox(feet)
                .minmax(rider.getDimensions(Pose.STANDING).makeBoundingBox(feet.add(0, DECK, 0)));
    }

    static boolean loaded(ServerLevel level, AABB area) {
        // Native shape queries can inspect neighboring blocks (e.g. fences).
        AABB margin = area.inflate(1);
        BlockPos first = BlockPos.containing(margin.minX, margin.minY, margin.minZ);
        BlockPos last = BlockPos.containing(margin.maxX, margin.maxY, margin.maxZ);
        var border = level.getWorldBorder();
        if (area.minX < border.getMinX() || area.maxX > border.getMaxX()
                || area.minZ < border.getMinZ() || area.maxZ > border.getMaxZ()
                || area.minY < level.getMinBuildHeight()
                || area.maxY > level.getMaxBuildHeight()) return false;
        for (int x = first.getX() >> 4; x <= last.getX() >> 4; x++) {
            for (int z = first.getZ() >> 4; z <= last.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    static boolean safeBoard(ServerLevel level, Rac1Hoverboard board, ServerPlayer rider, Vec3 feet) {
        return safeStand(level, rider, bounds(board, rider, feet));
    }

    private static boolean safeStand(ServerLevel level, ServerPlayer rider, AABB bounds) {
        var mesh = RilgarTerrain.mesh(level);
        if (!loaded(level, bounds.expandTowards(0, -CONTACT, 0)) || !level.noCollision(rider, bounds)
                || (mesh != null && mesh.overlaps(bounds))
                || !supported(level, rider, bounds, 0.001)) return false;
        var area = bounds.deflate(EPSILON).expandTowards(0, -0.02, 0);
        if (RilgarLiquid.depth(level, area) > 0) return false;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            var state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                    || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.POWDER_SNOW)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) return false;
        }
        return true;
    }

    static boolean supported(ServerLevel level, Entity context, AABB bounds, double depth) {
        var down = new Vec3(0, -depth, 0);
        return loaded(level, bounds.expandTowards(down)) && clip(level, context, bounds, down).y > -depth + EPSILON;
    }

    static @Nullable Vec3 exit(ServerLevel level, Rac1Hoverboard board, ServerPlayer rider) {
        Vec3 anchor = board.position().add(0, DECK, 0);
        var standing = rider.getDimensions(Pose.STANDING);
        double distance = (standing.width() + WIDTH) * 0.5 + 0.20;
        for (float rotation : new float[]{90, -90, 180, 0}) {
            Vec3 offset = Vec3.directionFromRotation(0, board.getYRot() + rotation).scale(distance);
            AABB from = standing.makeBoundingBox(anchor);
            var down = new Vec3(0, -DECK - 0.50, 0);
            if (!loaded(level, from.expandTowards(offset).expandTowards(down))
                    || clip(level, rider, from, offset).distanceToSqr(offset) > EPSILON) continue;
            double drop = clip(level, rider, from.move(offset), down).y;
            var feet = anchor.add(offset).add(0, drop, 0);
            if (safeStand(level, rider, standing.makeBoundingBox(feet))) return feet;
        }
        // Narrow tracks may safely take the player straight off the deck.
        return safeBoard(level, board, rider, board.position()) ? board.position() : null;
    }

    static Path move(ServerLevel level, ServerPlayer rider, AABB bounds, Vec3 delta, boolean walking, double probeRise) {
        var regular = move(bounds, delta, walking, area -> loaded(level, area),
                (body, displacement) -> clip(level, rider, body, displacement));
        if (probeRise <= 0 || !regular.blocked() || delta.horizontalDistanceSqr() == 0) return regular;
        var raised = move(bounds, delta, walking, area -> loaded(level, area),
                (body, displacement) -> clip(level, rider, body, displacement, probeRise));
        return raised.end().horizontalDistanceSqr() > regular.end().horizontalDistanceSqr() + EPSILON ? raised : regular;
    }

    static Path move(AABB bounds, Vec3 delta, boolean walking, Predicate<AABB> loaded,
                     BiFunction<AABB, Vec3, Vec3> clip) {
        AABB sweep = bounds.expandTowards(delta).expandTowards(0, -CONTACT, 0);
        if (walking) sweep = sweep.expandTowards(0, RAMP_STEP, 0);
        if (!loaded.test(sweep)) return new Path(List.of(), Vec3.ZERO, true);

        Vec3 flat = clip.apply(bounds, delta);
        boolean clipped = flat.horizontalDistanceSqr() + EPSILON < delta.horizontalDistanceSqr();
        if (clipped) {
            // Keep the low route for short steps under an overhang. Only try the full rise
            // when the short step cannot carry the whole movement.
            var ramp = walking ? stepUp(bounds, delta, RAMP_STEP, flat.horizontalDistanceSqr(), 0, loaded, clip) : null;
            if (ramp != null && !ramp.blocked()) return ramp;

            // The flat sweep resolves Y first. A shallow descent stopped by the approach
            // floor can step from that contact before this same movement hits the curb.
            boolean landed = !walking && delta.y < 0 && delta.y >= -CONTACT
                    && flat.y <= 0 && flat.y > delta.y + EPSILON;
            if (walking || landed) {
                double approachY = landed ? flat.y : 0;
                var footing = bounds.move(0, approachY, 0);
                var stepSweep = footing.expandTowards(delta.x, 0, delta.z)
                        .expandTowards(0, BLOCK_STEP, 0).expandTowards(0, -CONTACT, 0);
                if (loaded.test(stepSweep)) {
                    var previous = ramp == null ? flat : ramp.end();
                    var step = stepUp(footing, delta, BLOCK_STEP, previous.horizontalDistanceSqr(), approachY, loaded, clip);
                    // Retain the existing small-ramp and jump-landing behavior.
                    if (step != null && (!landed || step.end().y > RAMP_STEP + EPSILON)) return step;
                }
            }
            if (ramp != null) return ramp;
        }
        List<Vec3> offsets = new ArrayList<>(4);
        appendAxes(offsets, flat, delta);
        if (walking && flat.y <= 0) {
            double down = clip.apply(bounds.move(flat), new Vec3(0, -CONTACT, 0)).y;
            if (down > -CONTACT + EPSILON) {
                appendAxis(offsets, 0, down, 0);
                flat = flat.add(0, down, 0);
            }
        }
        return new Path(offsets, flat, clipped);
    }

    private static @Nullable Path stepUp(AABB bounds, Vec3 delta, double maxRise, double previousDistanceSqr,
                                         double approachY, Predicate<AABB> loaded, BiFunction<AABB, Vec3, Vec3> clip) {
        double rise = clip.apply(bounds, new Vec3(0, maxRise, 0)).y;
        Vec3 across = clip.apply(bounds.move(0, rise, 0), new Vec3(delta.x, 0, delta.z));
        double distanceSqr = across.horizontalDistanceSqr();
        if (distanceSqr <= previousDistanceSqr + EPSILON) return null;

        AABB above = bounds.move(across).move(0, rise, 0);
        double down = clip.apply(above, new Vec3(0, -rise - CONTACT, 0)).y;
        double elevation = rise + down;
        var landing = above.move(0, down, 0);
        var supportProbe = new Vec3(0, -0.001, 0);
        if (elevation <= EPSILON || !loaded.test(landing.expandTowards(supportProbe))
                || clip.apply(landing, supportProbe).y <= supportProbe.y + EPSILON) return null;

        List<Vec3> offsets = new ArrayList<>(5);
        appendAxis(offsets, 0, approachY, 0);
        appendAxes(offsets, across.add(0, rise, 0), delta);
        appendAxis(offsets, 0, down, 0);
        return new Path(offsets, across.add(0, approachY + elevation, 0),
                distanceSqr + EPSILON < delta.horizontalDistanceSqr());
    }

    private static Vec3 clip(ServerLevel level, Entity context, AABB bounds, Vec3 delta) {
        return clip(level, context, bounds, delta, 0);
    }

    private static Vec3 clip(ServerLevel level, Entity context, AABB bounds, Vec3 delta, double probeRise) {
        var area = bounds.expandTowards(delta);
        var entities = level.getEntityCollisions(context, area);
        var mesh = RilgarTerrain.mesh(level);
        if (mesh != null && TriangleMovement.near(mesh, area)) {
            var shapes = new ArrayList<>(entities);
            level.getBlockCollisions(context, area).forEach(shapes::add);
            // The board emits the individual Y/major/minor segments to race timing.
            // Only stepUp may add rise and descent; the kernel must not slide along a face.
            var regular = TriangleMovement.resolve(mesh, bounds, delta, shapes, false, 0).displacement();
            if (probeRise <= 0 || regular.horizontalDistanceSqr() + EPSILON >= delta.horizontalDistanceSqr()) return regular;
            var raised = TriangleMovement.resolveWithRaisedBakedSole(mesh, bounds, delta, shapes, probeRise);
            return raised.horizontalDistanceSqr() > regular.horizontalDistanceSqr() + EPSILON ? raised : regular;
        }
        return Entity.collideBoundingBox(context, delta, bounds, level,
                entities);
    }

    private static void appendAxes(List<Vec3> offsets, Vec3 actual, Vec3 requested) {
        appendAxis(offsets, 0, actual.y, 0);
        // Same order as vanilla's collideWithShapes.
        if (Math.abs(requested.x) < Math.abs(requested.z)) {
            appendAxis(offsets, 0, 0, actual.z);
            appendAxis(offsets, actual.x, 0, 0);
        } else {
            appendAxis(offsets, actual.x, 0, 0);
            appendAxis(offsets, 0, 0, actual.z);
        }
    }

    private static void appendAxis(List<Vec3> offsets, double x, double y, double z) {
        var step = new Vec3(x, y, z);
        if (step.lengthSqr() > EPSILON * EPSILON) offsets.add(step);
    }

    private HoverboardSpace() {}
}
