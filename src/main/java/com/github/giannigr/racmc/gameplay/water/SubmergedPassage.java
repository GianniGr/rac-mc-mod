package com.github.giannigr.racmc.gameplay.water;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Continues an admitted pool through a connected, roofed passage below its waterline. */
public final class SubmergedPassage {
    private static final double STEP = .375;
    private static final double SWIM_RADIUS = .30;
    private static final double ENTRY_RADIUS = 2.5;
    private static final double MAX_REACH = 18;
    private static final double BED_REACH = 5;
    private static final int MAX_CELLS = 25_000;
    private static final List<Cell> ADJACENT = List.of(new Cell(-1, 0, 0), new Cell(1, 0, 0),
            new Cell(0, -1, 0), new Cell(0, 1, 0), new Cell(0, 0, -1), new Cell(0, 0, 1));

    private record Column(int x, int z) {}

    private record Cell(int x, int y, int z) {
        Vec3 center() { return new Vec3(x * STEP, y * STEP, z * STEP); }
        Column column() { return new Column(x, z); }
        Cell plus(Cell side) { return new Cell(x + side.x, y + side.y, z + side.z); }
    }

    private final TriangleMesh solids;
    private final double waterline;
    private final Map<Column, List<Double>> samples;

    private SubmergedPassage(TriangleMesh solids, double waterline, Map<Column, List<Double>> samples) {
        this.solids = solids;
        this.waterline = waterline;
        this.samples = samples;
    }

    public static SubmergedPassage trace(TriangleMesh solids, AuthoredWater.Volume basin,
                                          TriangleMesh.Triangle entry, List<TriangleMesh.Triangle> exit) {
        var surface = entry.a().add(entry.b()).add(entry.c()).scale(1.0 / 3);
        double waterline = surface.y;
        var dry = new HashMap<Column, List<Double>>();
        var passage = new SubmergedPassage(solids, waterline, dry);
        var bed = solids.clip(surface.add(0, .001, 0), surface.add(0, -8, 0)).orElse(null);
        if (bed == null || bed.normal().y < .5) return passage;
        double approachDepth = Math.max(.40, (waterline - bed.point().y) / 3);
        var start = new Cell(cell(surface.x), (int) Math.ceil((bed.point().y + approachDepth) / STEP), cell(surface.z));
        var origin = start.center();
        if (!basin.contains(origin) || solids.overlaps(body(origin))) return passage;

        var exitSurface = new TriangleMesh(exit);
        var queue = new ArrayDeque<Cell>();
        var reached = new HashSet<Cell>();
        queue.add(start);
        reached.add(start);
        boolean foundExit = false;
        while (!queue.isEmpty() && reached.size() < MAX_CELLS) {
            var current = queue.removeFirst();
            var point = current.center();
            if (basin.contains(point)) {
                if (point.distanceToSqr(origin) > ENTRY_RADIUS * ENTRY_RADIUS) {
                    var above = new Vec3(point.x, waterline + .10, point.z);
                    foundExit |= exitSurface.clip(above, point).isPresent();
                    continue;
                }
            } else {
                dry.computeIfAbsent(current.column(), ignored -> new ArrayList<>()).add(point.y);
            }
            var body = body(point);
            for (var side : ADJACENT) {
                var next = current.plus(side);
                var center = next.center();
                if (reached.contains(next) || center.y + SWIM_RADIUS >= waterline
                        || center.distanceToSqr(origin) > MAX_REACH * MAX_REACH
                        || !basin.contains(center) && passage.depth(center, center.y, center.y) == 0) continue;
                var sweep = solids.sweep(body, center.subtract(point));
                if (!sweep.embedded() && sweep.contact().isEmpty() && reached.add(next)) queue.addLast(next);
            }
        }
        if (!foundExit || !queue.isEmpty()) dry.clear();
        return passage;
    }

    /** Depth at a verified column, clipped to the original bed and underside at the query position. */
    public double depth(double x, double z, double bottom, double top) {
        var column = new Column(cell(x), cell(z));
        var heights = samples.get(column);
        if (heights == null || bottom >= waterline) return 0;
        double deepest = 0;
        for (double y : heights) {
            var candidate = new Vec3(x, y, z);
            var center = new Vec3(column.x() * STEP, y, column.z() * STEP);
            if (center.distanceToSqr(candidate) > 1e-10 && solids.clip(center, candidate).isPresent()) continue;
            deepest = Math.max(deepest, depth(candidate, bottom, top));
        }
        return deepest;
    }

    private double depth(Vec3 point, double bottom, double top) {
        var roof = solids.clip(point, new Vec3(point.x, waterline + .2, point.z)).orElse(null);
        if (roof == null || roof.normal().y > -.35) return 0;
        var bed = solids.clip(point, point.add(0, -BED_REACH, 0)).orElse(null);
        double ceiling = Math.min(roof.point().y, waterline);
        if (bed == null || bed.normal().y < .35 || top <= bed.point().y || bottom >= ceiling) return 0;
        return ceiling - Math.max(bottom, bed.point().y);
    }

    private static AABB body(Vec3 point) {
        return new AABB(point, point).inflate(SWIM_RADIUS);
    }

    private static int cell(double value) {
        return (int) Math.round(value / STEP);
    }
}
