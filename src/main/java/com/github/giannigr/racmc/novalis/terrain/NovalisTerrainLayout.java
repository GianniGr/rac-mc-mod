package com.github.giannigr.racmc.novalis.terrain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Independently authored terrain in the Minecraft Novalis coordinate frame. */
final class NovalisTerrainLayout {
    static final int MIN_Y = 16;
    static final int MAX_Y = 144;
    private static final BlockState ROCK = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState PAVING = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState HALF_PAVING = Blocks.SMOOTH_SANDSTONE_SLAB.defaultBlockState();
    private static final BlockState SHALLOWS = HALF_PAVING.setValue(SlabBlock.WATERLOGGED, true);
    private static final BlockState MASONRY = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState HALF_MASONRY = Blocks.STONE_BRICK_SLAB.defaultBlockState();
    private static final BlockState DEPARTURE_FLOOR = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    // Hand-laid Minecraft paths through the surveyed landmarks. The bends, widths, half-steps,
    // and banks are authored to connect the nearest reliable landings with the vanilla player.
    private static final List<Route> DRY = List.of(
            // Waterworks foot and lower tunnel; the straight void beyond the lower shelf is left open.
            route(2.5, p(14, 65, 3.5), p(20, 65.5, 6), p(25, 66.5, 7.5),
                    p(35, 69.5, 10.5), p(45, 70, 8.5)),
            // Switchback in place of the first lifts, then upper galleries and Worker-side overlook.
            route(2.25, p(35, 69.5, 10.5), p(34, 72.5, 19.5), p(44, 76, 20.5),
                    p(46, 77, 12.5), p(62, 81, 9.5), p(70, 82, -4.5),
                    p(77, 84, -12.5), p(86, 85, -9.5), p(89, 87.5, -17.5),
                    p(94, 91, -31.5), p(81, 91.5, -26.5), p(72, 91.5, -32.5), p(67, 91.5, -38.5)),
            // Berth to cave entrance; dry approach and a separate dry chamber after the swim.
            route(2.5, p(4, 66, 9), p(2, 66, 15), p(2, 66, 21)),
            route(2.25, p(-41, 66, 32.5), p(-45, 65, 30.5), p(-44.5, 63.5, 25.5),
                    p(-39, 63, 23.5), p(-35, 63, 26.5)),
            // Landing cliff bypass: longer walkable switchbacks beside the retail lift's fall.
            route(2.5, p(5, 65, -2.5), p(7, 65, -6.5), p(19, 61.5, -7.5),
                    p(20, 58, -19.5), p(18, 54.5, -29.5), p(13, 52.5, -22.5),
                    p(6, 50, -16.5), p(7, 50, -22.5)),
            // Crater bridge is a dry raised deck over the river, with a gentler approach on each bank.
            route(2, p(7, 50, -22.5), p(9, 50.5, -27.5), p(9, 50.5, -31.5),
                    p(6, 50, -36.5), p(2, 50, -45.5), p(-2, 50, -53.5)),
            route(3, p(-2, 50, -53.5), p(4, 50, -66.5), p(18, 50, -82.5),
                    p(32, 52, -115.5), p(32, 55, -123.5), p(39, 57, -130.5),
                    p(34, 60.5, -138.5)),
            // River recovery exit. This is a native bank, with no Hydro-Pack/current gate.
            route(2.5, p(-68.25, 49.5, -75.5), p(-71.5, 51, -81.5), p(-78, 54, -84),
                    p(-87, 54, -84.5)),
            // Western lower ledge remains below the separated upper rock; terminate before the unseen exit.
            route(2, p(-3, 65, 1.5), p(-7, 64, 2.5), p(-11, 62.5, 4.5), p(-15, 62.5, 6.5))
    );
    private static final List<WetRoute> WET = List.of(
            // Deep cave pool and submerged pipe route. Banks remain solid underneath as well as above water.
            new WetRoute(route(2.25, p(2, 60, 22.5), p(2, 60, 31.5), p(-7, 60, 37.5),
                    p(-24, 61, 35.5), p(-39, 62, 32.5)), 66),
            // Local upper reservoir, separated strictly below the dry elevated galleries.
            new WetRoute(route(3.75, p(83, 79, -15.5), p(89, 79, -20.5)), 82),
            new WetRoute(route(3, p(11, 43.5, -24.5), p(7, 44, -30.5), p(-18, 44.5, -39.5),
                    p(-46, 44.5, -66.5), p(-65, 45, -74.5), p(-68, 46, -76.5)), 49)
    );

    private NovalisTerrainLayout() {}

    static boolean containsChunk(ChunkPos pos) {
        if (pos.getMaxBlockX() >= -5 && pos.getMinBlockX() < 17
                && pos.getMaxBlockZ() >= -5 && pos.getMinBlockZ() < 12) {
            return true;
        }
        return DRY.stream().anyMatch(route -> route.nearChunk(pos, 0))
                || WET.stream().anyMatch(wet -> wet.route.nearChunk(pos, 1.5));
    }

    static void fillColumn(int x, int z, int bottom, BlockState[] column) {
        landing(x, z, bottom, column);
        eastRunout(x, z, bottom, column);
        for (WetRoute wet : WET) {
            wet.paint(x, z, bottom, column);
        }
        for (Route dry : DRY) {
            double height = dry.heightAt(x, z, 0);
            if (Double.isFinite(height)) {
                if (inside(x, z, 4, -34, 12, -24)
                        || inside(x, z, -70, -78, -65, -72)
                        || inside(x, z, 82, -24, 94, -13)) {
                    // Thin spans preserve the water column at crossings and the recovery bank.
                    deck(column, bottom, inHalves(height));
                } else {
                    floor(column, bottom, inHalves(height), PAVING, HALF_PAVING);
                }
            }
        }
        structures(x, z, bottom, column);
    }

    private static void landing(int x, int z, int bottom, BlockState[] column) {
        // The pad, ship arrival, and walk toward the east fork share the original flat terrace.
        if (inside(x, z, -4, -4, 7, 5) || inside(x, z, -5, -2, -4, 3)) {
            BlockState surface = inside(x, z, 1, 1, 3, 3) ? DEPARTURE_FLOOR : PAVING;
            floor(column, bottom, 130, surface, HALF_PAVING);
            NovalisExteriorPadBlock.paint(x, z, bottom, column);
        }
        // A separate half-step and raised berth keep the elevation change walkable in both directions.
        if (inside(x, z, 1, 5, 6, 6)) {
            floor(column, bottom, 131, PAVING, HALF_PAVING);
        }
        if (inside(x, z, 1, 6, 7, 11)) {
            floor(column, bottom, 132, PAVING, HALF_PAVING);
        }
    }

    private static void eastRunout(int x, int z, int bottom, BlockState[] column) {
        // Water occupies its own layer. Keep a dry bank and a distinct undercut roof.
        if (!inside(x, z, 7, 0, 17, 7)) {
            return;
        }
        boolean wet = inside(x, z, 8, 2, 13, 5);
        floor(column, bottom, wet ? 129 : 130, PAVING, wet ? SHALLOWS : HALF_PAVING);
        if (inside(x, z, 10, 4, 15, 7)) {
            fill(column, bottom, 70, 73, ROCK);
        }
    }

    private static void structures(int x, int z, int bottom, BlockState[] column) {
        // The same X/Z column can have a lower route and a rock shelf; roofs never select the floor.
        if (inside(x, z, -14, 3, -7, 8)) {
            fill(column, bottom, 67, 69, ROCK);
        }
        if (inside(x, z, 25, 7, 41, 10)) {
            fill(column, bottom, 78, 80, ROCK);
        }
        // Short roofed reaches in the swim tunnel, interrupted by access to air at water level.
        if ((inside(x, z, -14, 34, -9, 40) || inside(x, z, -31, 31, -26, 37))
                && Double.isFinite(WET.getFirst().route.heightAt(x, z, 1.5))) {
            fill(column, bottom, 66, 69, ROCK);
        }
        // Visible rock stops at the last surveyed landings. Distant scenery can extend past these cuts.
        if (inside(x, z, 31, -141, 37, -140)) {
            fill(column, bottom, 59, 63, MASONRY);
        }
        if (inside(x, z, 64, -41, 70, -40)) {
            fill(column, bottom, 90, 94, MASONRY);
        }
    }

    private static boolean inside(int x, int z, int minX, int minZ, int maxX, int maxZ) {
        return x >= minX && z >= minZ && x < maxX && z < maxZ;
    }

    /** A half-block raster gives ramps vanilla walk-up steps. Air above and below remains separate. */
    private static void floor(BlockState[] column, int bottom, int topInHalves, BlockState top, BlockState half) {
        int y = Math.floorDiv(topInHalves, 2);
        fill(column, bottom, y - 4, y - 1, ROCK);
        fill(column, bottom, y - 1, y, top);
        if ((topInHalves & 1) != 0) {
            fill(column, bottom, y, y + 1, half);
        }
    }

    private static void deck(BlockState[] column, int bottom, int topInHalves) {
        int y = Math.floorDiv(topInHalves, 2);
        if ((topInHalves & 1) == 0) {
            fill(column, bottom, y - 1, y, MASONRY);
        } else {
            fill(column, bottom, y, y + 1, HALF_MASONRY);
        }
    }

    private static void fill(BlockState[] column, int bottom, int minY, int maxY, BlockState state) {
        int from = Math.max(0, minY - bottom);
        int to = Math.min(column.length, maxY - bottom);
        for (int i = from; i < to; i++) {
            column[i] = state;
        }
    }

    private static int inHalves(double height) {
        return (int) Math.round(height * 2);
    }

    private static Vec3 p(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    private static Route route(double halfWidth, Vec3... points) {
        var segments = new ArrayList<Segment>(points.length - 1);
        for (int i = 1; i < points.length; i++) {
            segments.add(new Segment(points[i - 1], points[i]));
        }
        return new Route(halfWidth, List.copyOf(segments));
    }

    private record Route(double halfWidth, List<Segment> segments) {
        boolean nearChunk(ChunkPos chunk, double margin) {
            double width = halfWidth + margin;
            return segments.stream().anyMatch(segment ->
                    segment.near(chunk.getMinBlockX(), chunk.getMinBlockZ(),
                            chunk.getMaxBlockX() + 1, chunk.getMaxBlockZ() + 1, width));
        }

        double heightAt(int blockX, int blockZ, double margin) {
            double x = blockX + 0.5;
            double z = blockZ + 0.5;
            double width = halfWidth + margin;
            double closest = width * width;
            double top = Double.NaN;
            for (Segment segment : segments) {
                if (!segment.near(x, z, x, z, width)) {
                    continue;
                }
                Vec3 a = segment.start;
                Vec3 b = segment.end;
                double dx = b.x - a.x;
                double dz = b.z - a.z;
                double t = Math.clamp(((x - a.x) * dx + (z - a.z) * dz) / (dx * dx + dz * dz), 0, 1);
                double ex = x - (a.x + t * dx);
                double ez = z - (a.z + t * dz);
                double distance = ex * ex + ez * ez;
                if (distance <= closest) {
                    closest = distance;
                    top = a.y + t * (b.y - a.y);
                }
            }
            return top;
        }
    }

    private record Segment(Vec3 start, Vec3 end) {
        boolean near(double minX, double minZ, double maxX, double maxZ, double width) {
            return maxX >= Math.min(start.x, end.x) - width && minX <= Math.max(start.x, end.x) + width
                    && maxZ >= Math.min(start.z, end.z) - width && minZ <= Math.max(start.z, end.z) + width;
        }
    }

    private record WetRoute(Route route, int waterTop) {
        void paint(int x, int z, int bottom, BlockState[] column) {
            double bank = route.heightAt(x, z, 1.5);
            if (!Double.isFinite(bank)) {
                return;
            }
            double bed = route.heightAt(x, z, 0);
            if (!Double.isFinite(bed)) {
                fill(column, bottom, (int) Math.floor(bank) - 4, waterTop, ROCK);
                return;
            }
            int y = (int) Math.round(bed);
            fill(column, bottom, y - 4, y, ROCK);
            fill(column, bottom, y, waterTop, WATER);
        }
    }
}
