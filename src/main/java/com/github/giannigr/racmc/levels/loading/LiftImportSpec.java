package com.github.giannigr.racmc.levels.loading;

import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Source-space motion and authored fit evidence for a nonrotating, rider-driven two-dock lift. */
public record LiftImportSpec(MemberSpec source, Point lower, Point upper, Dock initialDock,
                             Departure departure, Extent witnessExtent, String authoredFitDigest) {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public LiftImportSpec {
        Objects.requireNonNull(source);
        Objects.requireNonNull(initialDock);
        Objects.requireNonNull(departure);
        if (!SHA256.matcher(authoredFitDigest).matches()) {
            throw new IllegalArgumentException("Invalid authored lift fit digest");
        }
        if (lower.x != upper.x || lower.y != upper.y || lower.z >= upper.z
                || !witnessExtent.contains(lower) || !witnessExtent.contains(upper)) {
            throw new IllegalArgumentException("Invalid vertical lift travel");
        }
    }

    public enum Dock { LOWER, UPPER }
    /** Authored source-space limits; both opposite-dock comparisons are strict. */
    public enum Departure {
        RIDER_OR_OPPOSITE_DOCK(20, 1);

        private final double horizontalRange;
        private final double heightTolerance;

        Departure(double horizontalRange, double heightTolerance) {
            this.horizontalRange = horizontalRange;
            this.heightTolerance = heightTolerance;
        }

        public double horizontalRange() { return horizontalRange; }
        public double heightTolerance() { return heightTolerance; }
    }

    public record Point(double x, double y, double z) {
        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Nonfinite lift coordinate");
            }
        }
    }

    /** Closed bounds in authored XYZ, including boundary faces. */
    public record Extent(Point min, Point max) {
        public Extent {
            if (min.x > max.x || min.y > max.y || min.z > max.z) {
                throw new IllegalArgumentException("Reversed lift extent");
            }
        }

        public boolean contains(Point p) {
            return p.x >= min.x && p.x <= max.x && p.y >= min.y && p.y <= max.y && p.z >= min.z && p.z <= max.z;
        }

        public boolean contains(Extent other) {
            return contains(other.min) && contains(other.max);
        }

        public boolean intersects(Extent other) {
            return min.x <= other.max.x && max.x >= other.min.x && min.y <= other.max.y && max.y >= other.min.y
                    && min.z <= other.max.z && max.z >= other.min.z;
        }

        public Extent union(Extent other) {
            return new Extent(new Point(Math.min(min.x, other.min.x), Math.min(min.y, other.min.y),
                    Math.min(min.z, other.min.z)), new Point(Math.max(max.x, other.max.x), Math.max(max.y, other.max.y),
                    Math.max(max.z, other.max.z)));
        }
    }

    /**
     * The owner proves this exact fitted sweep against the selected baked profile using the actual
     * hull, transforms and dock/support evidence. Mutable blocks, chunks, occupants and ownership
     * are separate server checks before attachment and during travel.
     */
    @FunctionalInterface
    public interface ExactFit<T> {
        Optional<T> verify(LiftImportSpec source, Extent exactSweep);
    }
}
