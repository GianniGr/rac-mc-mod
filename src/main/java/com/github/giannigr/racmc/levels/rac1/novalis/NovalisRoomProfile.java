package com.github.giannigr.racmc.levels.rac1.novalis;

import java.util.List;

/** Authored Minecraft volumes: a terraced rim, tapered shell and ten individual display cases. */
final class NovalisRoomProfile {
    static final int GRID = 16;
    static final int ELEVATION_STEPS = 32;
    static final int MIN_X = -1;
    static final int MAX_X = 14;
    static final int MIN_Z = -3;
    static final int MAX_Z = 12;
    static final int BASE_Y = 64;
    static final int TOP_Y = 69;
    static final int FLOOR = 65 * ELEVATION_STEPS;
    static final int ROOF = 67 * ELEVATION_STEPS + 27;

    private static final double CENTER_X = 6.78125;
    private static final double CENTER_Z = 4.875;
    private static final double WALL_RADIUS = 6.57;
    private static final double WALL_TAPER = 0.08125;
    private static final double TILE_HALF = 0.5 / GRID;
    private static final Normal[] SHELL_NORMALS = normals(16, Math.PI / 16);
    private static final Normal[] CASE_NORMALS = normals(16, 0);

    // L01 placements 298–307: signed retail offer keys 9 through 0, on the authored 1/32-block grid.
    static final List<Case> CASES = List.of(
            new Case(9, 12.4375, 5.375), new Case(8, 12.0, 2.6875), new Case(7, 10.375, 0.5),
            new Case(6, 7.8125, -0.0625), new Case(5, 5.0625, 0.03125), new Case(4, 2.8125, 0.75),
            new Case(3, 1.34375, 3.0625), new Case(2, 1.125, 5.78125), new Case(1, 2.1875, 8.3125),
            new Case(0, 4.28125, 10.03125));
    private static final double[] CASE_LEVELS = {0.53125, 0.8, 1.0, 1.125, 1.25, 1.40625, 1.4375};
    private static final double[] CASE_WIDTHS = {1.0, 0.851, 0.792, 0.709, 0.557, 0.157, 0};

    private NovalisRoomProfile() {}

    /** Column shape at the center of a native tile, in 1/32-block elevation units. */
    static Column column(double x, double z) {
        Column shell = shellColumn(x, z);
        if (shell.lowerTop >= shell.upperBottom) {
            return shell;
        }
        int floor = shell.lowerTop;
        for (Case display : CASES) {
            floor = Math.max(floor, caseHeight(display, x, z));
        }
        return new Column(floor, shell.upperBottom);
    }

    static int caseHeight(Case display, double x, double z) {
        double dx = x - display.x;
        double dz = z - display.z;
        return Math.abs(dx) < 1.05 && Math.abs(dz) < 1.05 ? caseHeight(envelope(dx, dz, CASE_NORMALS)) : FLOOR;
    }

    static Column shellColumn(double x, double z) {
        double dx = x - CENTER_X;
        double dz = z - CENTER_Z;
        double rim = envelope(dx, dz, SHELL_NORMALS);
        // The narrow raised rim is walkable. It crests, then falls gently toward the wall.
        double rise = Math.min(0.1875, Math.max(0, (rim - 6.235) * 1.8));
        rise -= Math.min(0.03125, Math.max(0, (rim - 6.34) * 0.08));
        int floor = FLOOR + (int) Math.round(rise * ELEVATION_STEPS);
        // A tile's outer corner must fit under the tapered wall, even at grid and chunk seams.
        double wallAllowance = 0.065 * StrictMath.cos(4 * (StrictMath.atan2(dz, dx) - Math.PI / 16));
        int roof = Math.min(ROOF, FLOOR + 6
                + (int) Math.floor((WALL_RADIUS + wallAllowance - rim) / WALL_TAPER * ELEVATION_STEPS));
        if (roof <= floor) {
            return new Column(TOP_Y * ELEVATION_STEPS, TOP_Y * ELEVATION_STEPS);
        }
        return new Column(floor, roof);
    }

    private static int caseHeight(double distance) {
        for (int i = 1; i < CASE_WIDTHS.length; i++) {
            double outer = CASE_WIDTHS[i - 1];
            double inner = CASE_WIDTHS[i];
            if (distance > inner && distance <= outer) {
                double height = CASE_LEVELS[i - 1] + (CASE_LEVELS[i] - CASE_LEVELS[i - 1])
                        * (outer - distance) / (outer - inner);
                return FLOOR + (int) Math.ceil(height * ELEVATION_STEPS);
            }
        }
        return distance > 0 ? FLOOR : FLOOR + 46;
    }

    private static double envelope(double x, double z, Normal[] normals) {
        double distance = Double.NEGATIVE_INFINITY;
        for (Normal normal : normals) {
            distance = Math.max(distance, x * normal.x + z * normal.z + normal.tileAllowance);
        }
        return distance;
    }

    private static Normal[] normals(int count, double phase) {
        Normal[] result = new Normal[count];
        for (int i = 0; i < count; i++) {
            double angle = phase + 2 * Math.PI * i / count;
            double x = StrictMath.cos(angle);
            double z = StrictMath.sin(angle);
            result[i] = new Normal(x, z, TILE_HALF * (Math.abs(x) + Math.abs(z)));
        }
        return result;
    }

    record Case(int offerIndex, double x, double z) {}

    record Column(int lowerTop, int upperBottom) {
        // Clamp both faces to the owning block; outside the cavity the volumes meet.
        Column atY(int y) {
            int base = y * ELEVATION_STEPS;
            return new Column(clamp(lowerTop - base), clamp(upperBottom - base));
        }

        private static int clamp(int height) {
            return Math.max(0, Math.min(ELEVATION_STEPS, height));
        }
    }

    private record Normal(double x, double z, double tileAllowance) {}
}
