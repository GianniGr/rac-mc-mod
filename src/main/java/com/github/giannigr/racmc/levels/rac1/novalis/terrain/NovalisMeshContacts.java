package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Direct position changes by travel and platforms use the same loaded level mesh as movement. */
public final class NovalisMeshContacts {
    private NovalisMeshContacts() {}

    public static boolean clear(Level level, AABB body) {
        return LevelTriangleMeshes.get(level).map(mesh -> !mesh.overlaps(body)).orElse(true);
    }

    public static boolean clearSweep(Level level, AABB body, Vec3 step) {
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        return mesh == null || clearSweep(mesh, body, step);
    }

    public static boolean clearSweep(TriangleMesh mesh, AABB body, Vec3 step) {
        var sweep = mesh.sweep(body, step);
        return !sweep.embedded() && sweep.contact().filter(contact -> contact.fraction() < 1).isEmpty();
    }

    public static boolean supports(Level level, AABB body, double depth) {
        return LevelTriangleMeshes.get(level).map(mesh -> TriangleMovement.supported(mesh, body, depth)).orElse(false);
    }

    static boolean supports(TriangleMesh mesh, AABB body) {
        return !mesh.overlaps(body) && TriangleMovement.supported(mesh, body);
    }
}
