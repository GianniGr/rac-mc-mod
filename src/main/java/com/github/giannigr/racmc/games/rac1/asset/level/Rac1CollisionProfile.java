package com.github.giannigr.racmc.games.rac1.asset.level;

import java.util.Objects;
import java.util.Set;
import net.minecraft.world.phys.Vec3;

/** Level placement plus the low-five-bit surface IDs that may block movement. */
public record Rac1CollisionProfile(Transform transform, Set<Integer> solidSurfaces, boolean includeBit7,
                                   Set<Integer> contactSurfaces) {
    public Rac1CollisionProfile(Transform transform, Set<Integer> solidSurfaces, boolean includeBit7) {
        this(transform, solidSurfaces, includeBit7, Set.of());
    }

    public Rac1CollisionProfile {
        Objects.requireNonNull(transform, "transform");
        solidSurfaces = Set.copyOf(solidSurfaces);
        if (solidSurfaces.stream().anyMatch(id -> id < 1 || id > 31)) {
            throw new IllegalArgumentException("Solid surface IDs must be in [1, 31]; ID 0 is water");
        }
        contactSurfaces = Set.copyOf(contactSurfaces);
        for (int id : contactSurfaces) {
            if (id < 1 || id > 31 || solidSurfaces.contains(id)) {
                throw new IllegalArgumentException("Contact surfaces must be non-solid IDs in [1, 31]");
            }
        }
    }

    boolean isSolid(int type) {
        return (includeBit7 || (type & 0x80) == 0) && solidSurfaces.contains(type & 0x1f);
    }

    boolean isContact(int type) {
        return (includeBit7 || (type & 0x80) == 0) && contactSurfaces.contains(type & 0x1f);
    }

    /** Right-handed Z-up to Y-up mapping, uniform scale, and optional turn about world +Y. */
    public static final class Transform {
        private static final double MAX_COORDINATE = 30_000_000;
        private final Vec3 sourceOrigin;
        private final Vec3 worldOrigin;
        private final double scale;
        private final double cosine;
        private final double sine;

        public Transform(Vec3 sourceOrigin, Vec3 worldOrigin, double scale, double turnDegrees) {
            if (!bounded(sourceOrigin) || !bounded(worldOrigin)
                    || !(scale >= 1.0 / 64 && scale <= 64)
                    || !(turnDegrees >= -180 && turnDegrees <= 180)) {
                throw new IllegalArgumentException("Invalid collision coordinate transform");
            }
            this.sourceOrigin = sourceOrigin;
            this.worldOrigin = worldOrigin;
            this.scale = scale;
            double radians = Math.toRadians(turnDegrees);
            cosine = StrictMath.cos(radians);
            sine = StrictMath.sin(radians);
        }

        public Vec3 sourceToWorld(double x, double y, double z) {
            return worldOrigin.add(sourceToWorldDirection(x - sourceOrigin.x, y - sourceOrigin.y,
                    z - sourceOrigin.z).scale(scale));
        }

        public Vec3 sourceToWorldDirection(double x, double y, double z) {
            return new Vec3(cosine * x - sine * y, z, -sine * x - cosine * y);
        }

        /** World blocks per source unit, for distances that do not need a coordinate transform. */
        public double scale() {
            return scale;
        }

        static boolean bounded(Vec3 point) {
            return point != null && Math.abs(point.x) <= MAX_COORDINATE
                    && Math.abs(point.y) <= MAX_COORDINATE && Math.abs(point.z) <= MAX_COORDINATE;
        }
    }
}
