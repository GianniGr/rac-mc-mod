package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.novalis.NovalisLevelVisibility;
import com.github.giannigr.racmc.client.novalis.NovalisLevelScene.Part;
import java.util.BitSet;
import java.util.function.Predicate;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** Source occlusion and native camera clipping are independent visibility tests. */
record NovalisLevelView(Vec3 eye, Vec3 forward, double distance, int mask,
                        NovalisLevelVisibility visibility, BitSet adjacent, Predicate<AABB> frustum) {
    private static final double BOUNDARY_NEAR_SQUARED = 6 * 6;
    private static final double MISSING_CELL_NEAR_SQUARED = 8 * 8;

    static NovalisLevelView from(Vec3 eye, int renderChunks, Matrix4dc worldToSource,
                                 NovalisLevelVisibility visibility, Matrix4f modelView, Matrix4f projection) {
        var forward = new Vec3(-modelView.m02(), -modelView.m12(), -modelView.m22()).normalize();
        // Vanilla's chunk frustum omits projection effects such as view bob.
        var frustum = new Frustum(modelView, projection);
        frustum.prepare(eye.x, eye.y, eye.z);
        return from(eye, forward, renderChunks, worldToSource, visibility, frustum::isVisible);
    }

    static NovalisLevelView from(Vec3 eye, Vec3 forward, int renderChunks, Matrix4dc worldToSource,
                                 NovalisLevelVisibility visibility, Predicate<AABB> frustum) {
        double distance = renderChunks * 16.0;
        if (visibility == null) {
            return new NovalisLevelView(eye, forward, distance, NovalisLevelVisibility.ALL_VISIBLE, null, null, frustum);
        }
        var source = worldToSource.transformPosition(new Vector3d(eye.x, eye.y, eye.z));
        int mask = visibility.maskAt(source.x, source.y, source.z);
        BitSet adjacent = mask == NovalisLevelVisibility.ALL_VISIBLE
                ? visibility.bracketedBits(source.x, source.y, source.z)
                : visibility.boundaryBits(source.x, source.y, source.z, mask);
        return new NovalisLevelView(eye, forward, distance, mask, visibility, adjacent, frustum);
    }

    boolean sees(Part part) {
        AABB box = part.bounds();
        if (!passesSourceMask(part)) {
            return false;
        }
        double dx = Math.max(0, Math.max(box.minX - eye.x, eye.x - box.maxX));
        double dz = Math.max(0, Math.max(box.minZ - eye.z, eye.z - box.maxZ));
        if (dx * dx + dz * dz > distance * distance) {
            return false;
        }
        if (part.drawDistance() > 0) {
            double radius = (Math.abs(forward.x) * box.getXsize() + Math.abs(forward.y) * box.getYsize()
                    + Math.abs(forward.z) * box.getZsize()) * 0.5;
            if (depth(box) - radius > part.drawDistance()) {
                return false;
            }
        }
        return frustum.test(box);
    }

    private boolean passesSourceMask(Part part) {
        int bit = part.visibilityBit();
        if (visibility == null || bit == NovalisLevelVisibility.ALWAYS_VISIBLE) {
            return true;
        }
        if (bit < 0 || bit > NovalisLevelVisibility.ALWAYS_VISIBLE) {
            return false;
        }
        if (mask == NovalisLevelVisibility.ALL_VISIBLE) {
            // Nearby Minecraft viewpoints need coverage even where the PS2 camera grid has a hole.
            return adjacent == null || adjacent.get(bit) || part.bounds().distanceToSqr(eye) <= MISSING_CELL_NEAR_SQUARED;
        }
        return visibility.visible(mask, bit)
                || adjacent != null && adjacent.get(bit) && part.bounds().distanceToSqr(eye) <= BOUNDARY_NEAR_SQUARED;
    }

    double depth(AABB box) {
        return ((box.minX + box.maxX) * 0.5 - eye.x) * forward.x
                + ((box.minY + box.maxY) * 0.5 - eye.y) * forward.y
                + ((box.minZ + box.maxZ) * 0.5 - eye.z) * forward.z;
    }
}
