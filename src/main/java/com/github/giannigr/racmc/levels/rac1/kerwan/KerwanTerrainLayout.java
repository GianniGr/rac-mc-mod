package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainBlock;
import java.util.Arrays;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Bounded dry decks, grades and covered passages fitted to the first city's measured landmarks. */
final class KerwanTerrainLayout {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState DEPARTURE_FLOOR = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
    private static final double DECK = 65;
    private static final double PLAZA_TOP = 61.5;

    private static final Outline LANDING = new Outline(
            -4, -3, 5, -3, 7, -1, 10, 0, 11, 4, 9, 9, -8, 9, -8, 5, -6, 2, -6, 0);
    private static final Outline COVERED_WALK = new Outline(
            -2, -17, 3, -17, 4, -12, 4, -7, 3, -2, -2, -2, -4, -7, -3, -12);
    private static final Outline PLAZA = new Outline(
            -4, -26, 5, -26, 8, -28, 8, -31, 5, -34, -4, -34, -6, -32, -8, -30, -8, -28);
    private static final Outline WEST_ARCADE = new Outline(
            -7, -27, -12, -27, -18, -28, -20, -28, -22, -27, -29, -27, -30, -28, -30, -33,
            -25, -33, -22, -32, -18, -34, -12, -32, -7, -32);

    private KerwanTerrainLayout() {}

    private static double floor(int x, int z) {
        if (x >= -1 && x <= 1 && z >= -26 && z <= -17) return descent(z);
        if (LANDING.contains(x, z) || COVERED_WALK.contains(x, z)) return DECK;
        if (WEST_ARCADE.contains(x, z)) return westGrade(x);
        if (PLAZA.contains(x, z)) return PLAZA_TOP;
        return Double.NaN;
    }

    private static double descent(int z) {
        // The narrow ramp is continuous; the lower street seen beside it is not part of this route.
        if (z >= -21) return DECK - Math.max(0, -18 - z) * .25;
        return Math.max(PLAZA_TOP, 64.25 - (-21 - z) * .5);
    }

    private static double westGrade(int x) {
        if (x >= -12) return PLAZA_TOP - (-7 - x) * .25;
        // The threshold needs feet above the source volume's lower face; grade back down past it.
        if (x >= -19 || x <= -27) return 60.25;
        return x >= -21 || x <= -25 ? 60.5 : 60.75;
    }

    static final class Column {
        private final int bottom;
        private final BlockState[] states;

        Column(int bottom, int top) {
            this.bottom = bottom;
            states = new BlockState[top - bottom];
        }

        BlockState[] fill(int x, int z) {
            Arrays.fill(states, AIR);
            double floor = floor(x, z);
            if (Double.isFinite(floor)) paint(floor - 2, floor, true);

            if (z >= -18 && z <= -3 && x >= -3 && x <= 3) {
                double underside = z >= -6 || z <= -16 ? 70.75 : 71.5;
                paint(underside, 72, true);
                // Gate jambs taper out into the wider covered walk.
                if (z >= -7 && z <= -4 && (x == -3 || x == 3)) paint(DECK - 2, 72, true);
            }
            if (x >= -24 && x <= -20 && z >= -33 && z <= -28) {
                double underside = x <= -23 ? 65.5 : 66;
                paint(underside, underside + 1, true);
                if (z == -33 || z == -28) paint(60, underside + 1, true);
            }
            if (x == -30 && z >= -33 && z <= -27) {
                // Visible Minecraft cutoff beyond the surveyed route, independent of the original street art.
                paint(58.25, 62.25, false);
            }

            paintDeparture(x, z);
            return states;
        }

        BlockState[] fillOriginal(int x, int z) {
            Arrays.fill(states, AIR);
            paintDeparture(x, z);
            return states;
        }

        private void paintDeparture(int x, int z) {
            var departure = KerwanLevel.DEPARTURE_FLOOR;
            int marker = departure.getY() - bottom;
            if (departure.getX() == x && departure.getZ() == z && marker >= 0 && marker < states.length) {
                states[marker] = DEPARTURE_FLOOR;
            }
        }

        private void paint(double low, double high, boolean covered) {
            for (int y = Math.max(bottom, (int) Math.floor(low));
                 y < Math.min(bottom + states.length, (int) Math.ceil(high)); y++) {
                int lower = (int) (Math.max(0, low - y) * 4);
                int upper = (int) (Math.min(1, high - y) * 4);
                states[y - bottom] = NovalisTerrainBlock.dryPiece(lower, upper, covered);
            }
        }
    }

    /** A few authored boundary corners for each deck, tested at block centers. */
    private record Outline(int... points) {
        boolean contains(int blockX, int blockZ) {
            double x = blockX + .5;
            double z = blockZ + .5;
            boolean inside = false;
            for (int i = 0, last = points.length - 2; i < points.length; last = i, i += 2) {
                int z1 = points[last + 1];
                int z2 = points[i + 1];
                if ((z1 > z) != (z2 > z)) {
                    double edge = points[last] + (z - z1) * (points[i] - points[last]) / (z2 - z1);
                    if (x < edge) inside = !inside;
                }
            }
            return inside;
        }
    }
}
