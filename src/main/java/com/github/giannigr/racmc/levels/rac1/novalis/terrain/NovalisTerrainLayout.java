package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Terraces, cut passages and banks authored in exterior Minecraft coordinates. */
final class NovalisTerrainLayout {
    static final int MIN_Y = 16;
    static final int MAX_Y = 144;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState DEPARTURE_FLOOR = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();

    // Bounds only reject empty chunks. They do not imply a walkable surface.
    private static final Bounds HUB = new Bounds(-24, -12, 19, 21);
    private static final Bounds WATERWORKS = new Bounds(12, -45, 114, 35);
    private static final Bounds MUSHROOM = new Bounds(-61, 9, 22, 65);
    private static final Bounds CRATER = new Bounds(-9, -145, 46, 1);
    private static final Bounds RIVER = new Bounds(-106, -113, 25, 30);
    private static final List<Bounds> REGIONS = List.of(HUB, WATERWORKS, MUSHROOM, CRATER, RIVER);

    private static final Footprint LANDING = outline(-5, -5, 6, -5, 11, -3, 13, 1, 13, 5,
            7, 6, 6, 10, 0, 10, -3, 6, -6, 3, -6, -2);
    private static final Footprint BERTH_STEP = outline(0, 5, 7, 5, 8, 8, 7, 11, -1, 12, -2, 8);
    private static final Footprint BERTH = outline(1, 6, 6, 6, 8, 9, 6, 12, 0, 13, -1, 10);
    private static final Footprint RUNOUT = outline(7, -1, 14, -1, 18, 3, 19, 7, 13, 10, 8, 7);
    private static final Footprint RUNOUT_WATER = outline(8, 2, 13, 2, 16, 5, 14, 8, 10, 7, 8, 5);
    private static final Track WEST_LEDGE = track(mark(-4, 2, 65, 1.5), mark(-8, 3, 64.25, 2),
            mark(-13, 5, 62.75, 2.5), mark(-16, 7, 62.75, 2.25), mark(-20, 7, 62, 1.5));
    private static final Track WEST_OVERHANG = track(mark(-6, 2, 68.5, 1.5), mark(-12, 5, 67.5, 3.5),
            mark(-19, 7, 67.25, 3));

    private static final Track LOWER_WORKS = track(mark(15, 3, 65, 2), mark(21, 6, 65.5, 3),
            mark(26, 7.5, 66.75, 3.5), mark(33, 7.5, 68.5, 3.5), mark(39, 7.5, 69.25, 3.5),
            mark(45, 7.5, 70, 2.5));
    private static final Track LOWER_ARCH = track(mark(17, 7, 71, 2.5), mark(27, 8, 77.25, 4.5),
            mark(36, 7, 79.75, 4), mark(44, 7.5, 81.75, 4));
    private static final Track UPPER_WORKS = track(mark(45, 12, 76.5, 1.5), mark(49, 12, 77.5, 2.5),
            mark(54, 12, 79, 3), mark(57, 10, 80, 3), mark(62, 9, 81.25, 3), mark(68.5, 6.5, 81.25, 3),
            mark(68, 0, 81.25, 3),
            mark(68, -5, 81.25, 1.5));
    private static final Track WEST_PUMP_DOCK = track(mark(73, -5.5, 83.5, 1.25), mark(74.5, -8.5, 84.125, 1.25));
    private static final Footprint WEST_PUMP_FLOOR = outline(73, -12, 76, -12, 76, -8, 73, -8);
    private static final Footprint WEST_PUMP_BEND = outline(75, -12, 76, -13, 82, -13, 86, -10,
            86, -8, 84, -8, 82, -11, 79, -11, 77, -12, 76, -11, 75, -11);
    private static final Footprint RESERVOIR_SHELF = outline(88, -22, 89, -23, 91, -23,
            91, -21, 90, -20, 89, -20, 88, -21);
    private static final Track UPPER_GALLERY = track(mark(88.5, -8.5, 86.25, 1.25), mark(94, -12, 86, 2.5),
            mark(97.5, -12, 85.5, 2.25),
            mark(100, -16, 84.25, 3.5), mark(102, -25, 84.25, 3.5), mark(96, -34, 84.25, 3),
            mark(92, -34, 84.25, 1.5));
    private static final Track WORKER_HALL = track(mark(94.5, -28.5, 90.75, 1.5), mark(88, -26, 91.25, 3),
            mark(81, -26.5, 91.5, 3.25), mark(73, -32.5, 91.5, 3), mark(67, -38, 91.75, 4.25));
    private static final Track UPPER_POOL = track(mark(81, -13, 79, 2.5), mark(86, -17, 79, 4.5),
            mark(90, -23, 79, 5.5), mark(88, -30, 79, 3.5));
    private static final Footprint BOLT_LEDGE = outline(59, 24, 61, 24, 62, 25, 62, 27, 59, 27);

    private static final Track CAVE_ENTRY = track(mark(3, 10, 66, 3), mark(2, 15, 65.75, 3.5),
            mark(2, 17.5, 65.75, 2));
    private static final Footprint CAVE_ENTRY_APRON = outline(4, 14, 6, 14, 6, 16, 5, 17, 4, 17);
    private static final Track CAVE_POOL = track(mark(1.5, 19.5, 60.25, 2.5), mark(0, 29, 60.25, 5.5),
            mark(4, 34, 60.5, 5.5), mark(8, 37, 61.5, 2.5));
    private static final Footprint CAVE_DEEP_BEND = outline(-4, 27, 6, 26, 10, 28, 10, 31,
            9, 32, 5, 34, 4, 36, -7, 36, -7, 32, -6, 30);
    private static final Track CAVE_SILL = track(mark(8, 34, 65.5, 1.75), mark(10, 37, 66.5, 2.75),
            mark(7, 41, 66.25, 1.75), mark(3, 39, 65.75, 1.5));
    private static final Track CAVE_PIPE = track(mark(4, 37, 61.25, 2.5), mark(-7, 40, 60.75, 2.5),
            mark(-16, 39, 60, 3), mark(-27, 37, 59.75, 2.5), mark(-39, 33, 60, 3.5));
    private static final Track CAVE_GROTTO = track(mark(-39, 33, 61.75, 3.75), mark(-44, 31, 62.75, 4),
            mark(-44, 25, 62.75, 3.25), mark(-49, 25, 62.75, 4), mark(-54, 28, 63, 2));
    private static final Track CAVE_SECOND_SILL = track(mark(-44, 25, 62.75, 2), mark(-37, 26.5, 62.75, 2.25),
            mark(-34, 29, 62.75, 2));

    private static final Footprint CRATER_LIFT_BASIN = outline(-6, -9, 4, -10, 9, -13, 14, -14,
            17, -19, 14, -23, 5, -24, -4, -21, -8, -15);
    private static final Footprint CRATER_LIFT_LIP = outline(7, -15, 13, -15, 13, -13, 10, -12, 7, -13);
    private static final Footprint SOUTH_BANK = outline(-7, -37, 4, -35, 10, -36, 16, -42, 30, -47,
            34, -56, 21, -62, 7, -58, -7, -56);
    private static final Track CRATER_RIDGE = track(mark(1, -52, 50, 4), mark(5, -65, 50, 6),
            mark(18, -82, 50, 5), mark(23, -96, 50, 4.5), mark(32, -115, 52, 5),
            mark(32, -123.5, 55, 4.5), mark(40, -130, 57, 4),
            mark(40, -135, 58.5, 4), mark(34, -138.5, 60.5, 4));
    private static final Track CRATER_NORTH_SHORE = track(mark(7, -19, 49.75, 2.5), mark(8, -22, 49.25, 2),
            mark(8, -25.5, 48, 2));
    private static final Track CRATER_SOUTH_SHORE = track(mark(5, -32, 48, 2), mark(5, -35, 49, 2),
            mark(5, -39, 50, 3));

    private static final Track LOWER_RIVER = track(mark(16, -23, 43.25, 3), mark(8, -28, 44.25, 4.75),
            mark(0, -26, 44.75, 4.25), mark(-23, -17, 45.25, 3.75), mark(-46, -7, 45.75, 3.5),
            mark(-72, 0, 46.25, 3), mark(-81, -3, 46, 3));
    private static final Track RIVER_FORK = track(mark(6, -29, 44.25, 3), mark(-17, -40, 44.5, 5),
            mark(-40, -54, 44.75, 4.5), mark(-54, -56, 44.75, 4), mark(-60, -58.5, 45, 4),
            mark(-62, -66, 45, 3.75), mark(-60, -74, 45.25, 4), mark(-68, -79, 45.25, 3),
            mark(-83, -95, 44.75, 4), mark(-94, -110, 44.25, 3));
    private static final Track RIVER_TUNNEL_ROOF = track(mark(-21, -18, 50.25, 5.5),
            mark(-34, -12.5, 50.5, 5.25), mark(-47, -6, 51.25, 5));
    private static final Track RIVER_WEST_SHELF = track(mark(-56, -55.5, 54, 3.5), mark(-61, -58.5, 54, 4),
            mark(-61, -62.5, 54.25, 2.75));
    private static final Track RIVER_FAR_BANK = track(mark(-65, -77, 48.5, 1.75), mark(-70, -81, 50.25, 3),
            mark(-73, -81, 51, 3), mark(-78, -84, 53, 4), mark(-87, -85, 54.25, 4));
    private static final Track HYDRO_BANK = track(mark(-77, -2, 48.5, 1.75), mark(-83, -4, 51, 2.75),
            mark(-88, -7, 53.25, 3.5), mark(-88, 2, 54, 3), mark(-92, 9, 54.75, 3.25),
            mark(-94, 15, 55, 3.25));

    private NovalisTerrainLayout() {}

    static boolean containsChunk(ChunkPos pos) {
        return REGIONS.stream().anyMatch(bounds -> bounds.intersects(pos));
    }

    static void fillColumn(int x, int z, Column column) {
        fillColumn(x, z, column, false);
    }

    static void fillColumn(int x, int z, Column column, boolean crankSills) {
        column.reset();
        if (HUB.contains(x, z)) {
            hub(x, z, column);
        }
        if (WATERWORKS.contains(x, z)) {
            waterworks(x, z, column);
        }
        if (MUSHROOM.contains(x, z)) {
            mushroom(x, z, column);
            if (crankSills) {
                crankSills(x, z, column);
            }
        }
        if (CRATER.contains(x, z)) {
            crater(x, z, column);
        }
        if (RIVER.contains(x, z)) {
            river(x, z, column);
        }
        column.finish();
        paintTravel(x, z, column.bottom, column.states);
    }

    static void paintTravel(int x, int z, int bottom, BlockState[] states) {
        int departureY = 64 - bottom;
        if (departureY >= 0 && departureY < states.length && inside(x, z, 1, 1, 3, 3)) {
            states[departureY] = DEPARTURE_FLOOR;
        }
        NovalisExteriorPadBlock.paint(x, z, bottom, states);
    }

    private static void hub(int x, int z, Column c) {
        c.terrace(BERTH_STEP, x, z, 65.5, 2.5);
        c.terrace(BERTH, x, z, 66, 2.75);
        if (RUNOUT_WATER.contains(x, z)) {
            c.retainedSolid(61, 64.5, false);
            c.water(64, 65);
        } else {
            c.terrace(LANDING, x, z, 65, 3);
            c.terrace(RUNOUT, x, z, 65, 3);
        }
        if (inside(x, z, 10, 4, 15, 8)) {
            c.solid(70, 73);
        }
        c.floor(WEST_LEDGE, x, z, 2.75);
        c.roof(WEST_OVERHANG, x, z, 2.5);
        if (inside(x, z, -12, 2, -9, 3)) {
            c.solid(63.25, 67.5);
        }
        if (inside(x, z, -21, 6, -17, 9)) {
            c.water(61, 62);
        }
    }

    private static void waterworks(int x, int z, Column c) {
        c.floor(LOWER_WORKS, x, z, 3);
        c.roof(LOWER_ARCH, x, z, 2);
        if (x >= 20 && (x < 32 || z < 7)) {
            c.wall(LOWER_WORKS, x, z, 1.75, 7.5);
        }
        // The bordering shelves are independently supported. The lift columns remain open.
        if (inside(x, z, 32, 8, 39, 10)) {
            c.retainedSolid(66.5, Math.min(70.25, 68.5 + (x - 32) * 0.5), false);
        }
        if (inside(x, z, 38, 10, 40, 14)) {
            c.retainedSolid(72.5, 73.25, false);
        }
        if (inside(x, z, 44, 11, 47, 15)) {
            c.retainedSolid(75, 76.5, false);
        }
        if (inside(x, z, 41, 14, 46, 16)) {
            c.retainedSolid(76, 76.5, true);
        }
        c.floor(UPPER_WORKS, x, z, 1.25);
        if (!inside(x, z, 43, 13, 54, 19)) {
            c.wall(UPPER_WORKS, x, z, 1.5, 4);
        }
        if (inside(x, z, 66, 3, 73, 10)) {
            c.solid(89.25, 91);
        }
        boolean westFloor = WEST_PUMP_FLOOR.contains(x, z) || WEST_PUMP_BEND.contains(x, z);
        if (!westFloor) {
            c.adaptedFloor(WEST_PUMP_DOCK, x, z, 0.5);
        }
        if (inside(x, z, 72, -12, 73, -9)) {
            // Side of the west pump room. Keep both travel ends open.
            c.solid(84, 87.25);
        }
        c.floor(UPPER_GALLERY, x, z, 1.25);
        if (inside(x, z, 72, -7, 75, -4)) {
            c.retainedSolid(82.25, 83.5, false);
        }
        if (inside(x, z, 94, -20, 100, -18)) {
            c.retainedSolid(83, 84.5, false);
        }
        if (inside(x, z, 93, -16, 97, -14)) {
            c.retainedSolid(85.25, 86.25, false);
        }
        c.floor(WORKER_HALL, x, z, 1.5);
        c.wall(WORKER_HALL, x, z, 1.5, 3.5);
        c.cover(WORKER_HALL, x, z, 3.5, 1.75);
        c.basin(UPPER_POOL, x, z, 82, 1.75);
        c.cover(UPPER_POOL, x, z, 17, 2.25);
        if (inside(x, z, 93, -32, 95, -31)) {
            c.retainedSolid(87.25, 87.75, false);
        }
        if (inside(x, z, 93, -29, 96, -27)) {
            c.retainedSolid(89.25, 90.75, false);
        }
        // Block-rounded static clearances measured around the lift columns, including rider headroom.
        c.open(x, z, 35, 10, 38, 14, 70, 75.25);        // 703 #715
        c.open(x, z, 40, 10, 44, 14, 73, 78.5);         // 703 #714
        c.open(x, z, 69, -6, 72, -4, 81.5, 85.25);      // 715 #727
        c.open(x, z, 86, -10, 88, -7, 84.5, 88.25);     // 715 #728
        c.open(x, z, 90, -33, 93, -30, 84.5, 89.75);    // 715 #729
        c.open(x, z, 93, -31, 95, -29, 87.5, 92.75);    // 715 #730
        c.open(x, z, 93, -18, 96, -16, 84.5, 88.25);    // 715 #731
        if (x == 85 && z == -9) {
            // Retain the checked #728 boarding height at the end of the shallower bend.
            c.retainedSolid(83.75, 84.25, false);
        } else if (westFloor || RESERVOIR_SHELF.contains(x, z)) {
            // The reservoir lip is a separate, local deck: retain the swimming layer below it.
            c.fittedFloor(83.75, 84, 1);
        }
        if (BOLT_LEDGE.contains(x, z)) {
            // Keep the original bonus landing. No static substitute for the retail wall jump.
            c.fittedFloor(85.25, 85, 5);
        }
    }

    private static void mushroom(int x, int z, Column c) {
        c.floor(CAVE_ENTRY, x, z, 2);
        c.terrace(CAVE_ENTRY_APRON, x, z, 65.75, 1);
        if (CAVE_DEEP_BEND.contains(x, z)) {
            // This measured bend stays deep on both sides; a vertical native rim here cuts
            // through the basin floor and blocks movement well before the rock face.
            double bed = x >= 6 ? 61.25 : x < -5 && z >= 33 ? 60.5 : 60.75;
            c.pool(bed, 66);
        } else {
            if (z >= 19) {
                c.basin(CAVE_POOL, CAVE_PIPE, x, z, 66, 1.75);
            }
            c.basin(CAVE_PIPE, CAVE_POOL, x, z, x < -31 ? 63 : x < -18 ? 64 : 66, 1.75);
        }
        if (inside(x, z, -8, 36, -5, 38)) {
            c.solid(60.5, 70);
        }
        c.floor(CAVE_SILL, x, z, 0.75);
        if (inside(x, z, 7, 32, 10, 35)) {
            c.solid(65.75, 66.5);
        }
        if (inside(x, z, 9, 36, 11, 38)) {
            c.solid(70.75, 71.5);
        }
        c.floor(CAVE_GROTTO, x, z, 1.75);
        if (!inside(x, z, -40, 32, -32, 38)) {
            c.wall(CAVE_GROTTO, x, z, 1.25, 4.5);
        }
        c.cover(CAVE_GROTTO, x, z, Math.clamp(6 + (-x - 42) * 0.25, 6, 7.5), 2.5);
        c.floor(CAVE_SECOND_SILL, x, z, 1.5);
        c.cover(CAVE_SECOND_SILL, x, z, 3.5, 2.25);
    }

    private static void crankSills(int x, int z, Column c) {
        // Keep the entire .7875-block orbit plus a standing body on the native ledges.
        // Their heights sit inside the strict approach window for the placed crank heads.
        if (inside(x, z, 7, 33, 10, 36)) {
            c.solid(65.5, 66.75);
        }
        if (inside(x, z, -41, 31, -37, 34)) {
            c.open(x, z, -41, 31, -37, 34, 63, 65.25);
            c.solid(61.5, 63);
        }
    }

    private static void crater(int x, int z, Column c) {
        c.terrace(CRATER_LIFT_BASIN, x, z, 49.75, 3.25);
        c.terrace(CRATER_LIFT_LIP, x, z, 50.25, 2);
        if (inside(x, z, 11, -18, 14, -15)) {
            c.retainedSolid(47, 50, false);
        }
        if (inside(x, z, 9, -20, 11, -18)) {
            c.retainedSolid(49.75, 50, false);
            c.retainedSolid(50, 50.25, true);
        }
        c.terrace(SOUTH_BANK, x, z, 50, 3);
        c.floor(CRATER_RIDGE, x, z, 3.5);
        c.floor(CRATER_NORTH_SHORE, x, z, 1.25);
        c.floor(CRATER_SOUTH_SHORE, x, z, 1.25);
        if (inside(x, z, 30, -145, 38, -142)) {
            c.solid(58, 65);
        }
    }

    private static void river(int x, int z, Column c) {
        c.basin(LOWER_RIVER, RIVER_FORK, x, z, 49, 2);
        c.basin(RIVER_FORK, LOWER_RIVER, x, z, 49, 2);
        c.roof(RIVER_TUNNEL_ROOF, x, z, 2);
        c.roof(RIVER_WEST_SHELF, x, z, 1.25);
        c.floor(RIVER_FAR_BANK, x, z, 1.25);
        c.floor(HYDRO_BANK, x, z, 1.5);
        if (z >= 1) {
            c.wall(HYDRO_BANK, x, z, 1.5, 3.25);
            c.cover(HYDRO_BANK, x, z, 3.25, 2);
        }
    }

    private static boolean inside(int x, int z, int minX, int minZ, int maxX, int maxZ) {
        return x >= minX && z >= minZ && x < maxX && z < maxZ;
    }

    private record Bounds(int minX, int minZ, int maxX, int maxZ) {
        boolean contains(int x, int z) {
            return inside(x, z, minX, minZ, maxX, maxZ);
        }

        boolean intersects(ChunkPos pos) {
            return pos.getMaxBlockX() >= minX && pos.getMinBlockX() < maxX
                    && pos.getMaxBlockZ() >= minZ && pos.getMinBlockZ() < maxZ;
        }
    }

    private static Footprint outline(int... corners) {
        return new Footprint(corners);
    }

    private record Footprint(int[] corners) {
        boolean contains(int blockX, int blockZ) {
            double x = blockX + 0.5;
            double z = blockZ + 0.5;
            boolean inside = false;
            for (int i = 0, j = corners.length - 2; i < corners.length; j = i, i += 2) {
                int zi = corners[i + 1];
                int zj = corners[j + 1];
                if ((zi > z) != (zj > z) && x < corners[i] + (z - zi) * (corners[j] - corners[i]) / (zj - zi)) {
                    inside = !inside;
                }
            }
            return inside;
        }
    }

    private static Mark mark(double x, double z, double y, double radius) {
        return new Mark(x, z, y, radius);
    }

    private static Track track(Mark... marks) {
        return new Track(marks);
    }

    private record Mark(double x, double z, double y, double radius) {}

    /** A band with independent elevation and width controls: bend, flare, shore or ledge. */
    private record Track(Mark[] marks) {
        double height(int blockX, int blockZ, double margin) {
            double x = blockX + 0.5;
            double z = blockZ + 0.5;
            double nearest = 1;
            double height = Double.NaN;
            for (int i = 1; i < marks.length; i++) {
                Mark a = marks[i - 1];
                Mark b = marks[i];
                double dx = b.x - a.x;
                double dz = b.z - a.z;
                double t = Math.clamp(((x - a.x) * dx + (z - a.z) * dz) / (dx * dx + dz * dz), 0, 1);
                double ex = x - (a.x + t * dx);
                double ez = z - (a.z + t * dz);
                double radius = a.radius + t * (b.radius - a.radius) + margin;
                double distance = (ex * ex + ez * ez) / (radius * radius);
                if (distance <= nearest) {
                    nearest = distance;
                    height = a.y + t * (b.y - a.y);
                }
            }
            return height;
        }
    }

    static final class Column {
        private final NovalisTerrainBlock support = NovalisTerrainBlock.registered();
        private final int bottom;
        private final boolean original;
        final BlockState[] states;
        private final int[] solids;
        private final boolean[] wet;
        private final boolean[] transition;
        private int first;
        private int end;

        Column(int bottom, int top) {
            this(bottom, top, false);
        }

        Column(int bottom, int top, boolean original) {
            this.bottom = bottom;
            this.original = original;
            int height = top - bottom;
            states = new BlockState[height];
            solids = new int[height];
            wet = new boolean[height];
            transition = new boolean[height];
        }

        private void reset() {
            Arrays.fill(states, AIR);
            Arrays.fill(solids, 0);
            Arrays.fill(wet, false);
            Arrays.fill(transition, false);
            first = solids.length;
            end = 0;
        }

        private void finish() {
            for (int i = first; i < end; i++) {
                if (!states[i].isAir()) {
                    continue;
                }
                int mask = solids[i];
                if (mask != 0) {
                    // Coalesce sub-block seams between adjoining solids in a single cell.
                    int low = Integer.numberOfTrailingZeros(mask);
                    int high = Integer.SIZE - Integer.numberOfLeadingZeros(mask);
                    states[i] = support.piece(low, high, transition[i], wet[i]);
                } else if (wet[i]) {
                    states[i] = WATER;
                }
            }
        }

        private void put(int y, BlockState state) {
            int i = y - bottom;
            if (i >= 0 && i < states.length) {
                states[i] = state;
            }
        }

        private void solid(double bottomY, double topY) {
            solid(bottomY, topY, false);
        }

        private void solid(double bottomY, double topY, boolean adapted) {
            if (!original) retainedSolid(bottomY, topY, adapted);
        }

        private void retainedSolid(double bottomY, double topY, boolean adapted) {
            if (!Double.isFinite(topY)) {
                return;
            }
            int from = Math.max(0, (int) Math.round((bottomY - bottom) * 4));
            int to = Math.min(solids.length * 4, (int) Math.round((topY - bottom) * 4));
            for (int q = from; q < to; q++) {
                int i = q / 4;
                solids[i] |= 1 << (q % 4);
                transition[i] |= adapted;
                first = Math.min(first, i);
                end = Math.max(end, i + 1);
            }
        }

        private void water(int bottomY, int topY) {
            int from = Math.max(0, bottomY - bottom);
            int to = Math.min(wet.length, topY - bottom);
            if (from < to) {
                Arrays.fill(wet, from, to, true);
                first = Math.min(first, from);
                end = Math.max(end, to);
            }
        }

        private void terrace(Footprint outline, int x, int z, double y, double depth) {
            if (outline.contains(x, z)) {
                solid(y - depth, y);
            }
        }

        private void fittedFloor(double lower, int capY, int eighths) {
            if (original) return;
            solid(lower, capY);
            put(capY, support.fittedFloorCap(eighths));
        }

        private void floor(Track track, int x, int z, double depth) {
            double y = track.height(x, z, 0);
            solid(y - depth, y);
        }

        private void adaptedFloor(Track track, int x, int z, double depth) {
            double y = track.height(x, z, 0);
            retainedSolid(y - depth, y, true);
        }

        private void roof(Track track, int x, int z, double thickness) {
            double y = track.height(x, z, 0);
            solid(y, y + thickness);
        }

        private void cover(Track track, int x, int z, double clearance, double thickness) {
            double y = track.height(x, z, 1);
            solid(y + clearance, y + clearance + thickness);
        }

        private void wall(Track track, int x, int z, double width, double height) {
            if (!Double.isFinite(track.height(x, z, 0))) {
                double y = track.height(x, z, width);
                solid(y - 2, y + height);
            }
        }

        private void basin(Track track, int x, int z, int waterTop, double retainingWidth) {
            basin(track, null, x, z, waterTop, retainingWidth);
        }

        private void basin(Track track, Track joined, int x, int z, int waterTop, double retainingWidth) {
            double bed = track.height(x, z, 0);
            if (Double.isFinite(bed)) {
                pool(bed, waterTop);
            } else if (joined == null || !Double.isFinite(joined.height(x, z, 0))) {
                double edge = track.height(x, z, retainingWidth);
                if (Double.isFinite(edge)) {
                    retainedSolid(edge - 2, waterTop, false);
                }
            }
        }

        private void pool(double bed, int waterTop) {
            retainedSolid(bed - 3, bed, false);
            water((int) Math.floor(bed), waterTop);
        }

        private void open(int x, int z, int minX, int minZ, int maxX, int maxZ, double lower, double upper) {
            if (inside(x, z, minX, minZ, maxX, maxZ)) {
                int from = Math.max(0, (int) Math.round((lower - bottom) * 4));
                int to = Math.min(solids.length * 4, (int) Math.round((upper - bottom) * 4));
                for (int q = from; q < to; q++) {
                    solids[q / 4] &= ~(1 << (q % 4));
                    wet[q / 4] = false;
                }
            }
        }
    }
}
