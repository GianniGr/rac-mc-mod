package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Level-local queries for consumers that place a body without calling Entity.move. */
public final class RilgarTerrain {
    private static final double FIT_STEP = .125;
    private static final double MIN_FLOOR_NORMAL_Y = Math.sqrt(.5);

    private RilgarTerrain() {}

    public static @Nullable TriangleMesh mesh(Level level) {
        return RilgarRaceCourse.LEVEL.equals(level.dimension()) ? LevelTriangleMeshes.get(level).orElse(null) : null;
    }

    /**
     * Finds a nearby Original floor without crossing into another layer. The caller must
     * also validate loaded chunks, blocks, hazards and occupants before using the stance.
     */
    public static @Nullable Vec3 fitFeet(TriangleMesh mesh, Vec3 anchor, AABB body, double heightRange) {
        double closest = Double.POSITIVE_INFINITY;
        Vec3 fit = null;
        for (double offset = heightRange; offset > -heightRange; offset -= FIT_STEP) {
            double drop = Math.min(FIT_STEP, offset + heightRange);
            var start = body.move(0, offset, 0);
            var sweep = mesh.sweep(start, new Vec3(0, -drop, 0));
            var hit = sweep.contact().orElse(null);
            if (hit == null || hit.normal().y < MIN_FLOOR_NORMAL_Y) continue;
            double adjustment = offset - drop * hit.fraction();
            if (Math.abs(adjustment) < closest && !mesh.overlaps(body.move(0, adjustment, 0))) {
                closest = Math.abs(adjustment);
                fit = anchor.add(0, adjustment, 0);
            }
        }
        return fit;
    }
}
