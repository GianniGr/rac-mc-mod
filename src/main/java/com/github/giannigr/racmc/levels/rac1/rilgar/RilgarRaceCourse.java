package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Transport- and event-independent geometry in authoritative Minecraft coordinates. */
public final class RilgarRaceCourse {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_race_course"));

    private static final double READY_HALF_WIDTH = 0.39;
    private static final double READY_HEIGHT = 2.0;

    private RilgarRaceCourse() {}

    /** Feet on the support plane; yaw is in Minecraft degrees, +Z at zero. */
    public record Pose(Vec3 position, float yaw) {
        public Pose {
            if (!finite(position) || !Float.isFinite(yaw)) {
                throw new IllegalArgumentException("Invalid course pose");
            }
        }
    }

    /** A finite race plane with a planar unit forward vector and absolute world Y limits. */
    public record Gate(Vec3 center, Vec3 forward, Gate.Opening road, @Nullable Gate.Opening alternate) {
        /** Signed left offsets from the gate midpoint, and absolute world heights. */
        public record Opening(double minLateral, double maxLateral, double minY, double maxY) {
            public Opening {
                if (!Double.isFinite(minLateral) || !Double.isFinite(maxLateral) || minLateral >= maxLateral
                        || !Double.isFinite(minY) || !Double.isFinite(maxY) || minY >= maxY) {
                    throw new IllegalArgumentException("Invalid course opening");
                }
            }
        }

        public Gate {
            if (!finite(center) || !finite(forward) || forward.y != 0 || forward.lengthSqr() < 1.0E-8
                    || road == null || road.minY() > center.y || road.maxY() <= center.y) {
                throw new IllegalArgumentException("Invalid course gate");
            }
            forward = forward.normalize();
        }

        public double maxY() {
            return road.maxY();
        }
    }

    public static Pose entry() {
        return RilgarTrackLayout.ENTRY;
    }

    public static Pose exit() {
        return RilgarTrackLayout.EXIT;
    }

    /** Player, then original rival numbers 0 through 3. */
    public static List<Pose> startGrid() {
        return RilgarTrackLayout.START_GRID;
    }

    /** In riding order; start/finish is last. */
    public static List<Gate> gates() {
        return RilgarTrackLayout.GATES;
    }

    /** Index is the next gate, including both endpoints of each leg; leg zero begins at start/finish. */
    public static List<List<Vec3>> rankLegs() {
        return RilgarTrackLayout.RANK_LEGS;
    }

    /** Independently fitted dry recovery sites, in course order. */
    public static List<Pose> recoverySpots() {
        return RilgarTrackLayout.RECOVERY_SPOTS;
    }

    public static @Nullable Vec3 fitRecoveryFeet(ServerLevel level, Vec3 feet) {
        var mesh = RilgarTerrain.mesh(level);
        return mesh == null ? feet : fitRecoveryFeet(mesh, feet);
    }

    static @Nullable Vec3 fitRecoveryFeet(TriangleMesh mesh, Vec3 feet) {
        return RilgarTerrain.fitFeet(mesh, feet, boardEnvelope(feet), .125);
    }

    public static boolean isOutOfBounds(Vec3 feet) {
        return !finite(feet) || !RilgarTrackLayout.RACING_BOUNDS.contains(feet);
    }

    /** Checks fully loaded chunks, dry contact and the board/rider envelope without loading or moving anything. */
    public static boolean isReady(ServerLevel level, Pose pose) {
        if (!LEVEL.equals(level.dimension()) || isOutOfBounds(pose.position())) {
            return false;
        }
        // The native support check reads collision and hazard state only from the chunks already in memory.
        return NovalisTerrainSupport.hasSafeSupport(level, null, boardEnvelope(pose.position()));
    }

    static AABB boardEnvelope(Vec3 feet) {
        return new AABB(feet.x - READY_HALF_WIDTH, feet.y, feet.z - READY_HALF_WIDTH,
                feet.x + READY_HALF_WIDTH, feet.y + READY_HEIGHT, feet.z + READY_HALF_WIDTH);
    }

    public static BoundingBox nativeBounds() {
        return RilgarTrackLayout.GEOMETRY.bounds();
    }

    private static boolean finite(Vec3 value) {
        return value != null && Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
