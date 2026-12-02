package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.asset.novalis.NovalisLevelVisibility;
import com.github.giannigr.racmc.client.novalis.NovalisLevelScene.Part;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/** Source occlusion and native camera clipping are independent visibility tests. */
record NovalisLevelView(Vec3 eye, Vec3 forward, double distance, int mask,
                        NovalisLevelVisibility visibility, Predicate<AABB> frustum) {
    static NovalisLevelView from(Vec3 eye, Vec3 forward, int renderChunks, Matrix4dc worldToSource,
                                 NovalisLevelVisibility visibility, Predicate<AABB> frustum) {
        var source = worldToSource.transformPosition(new Vector3d(eye.x, eye.y, eye.z));
        int mask = visibility == null ? NovalisLevelVisibility.ALL_VISIBLE : visibility.maskAt(source.x, source.y, source.z);
        return new NovalisLevelView(eye, forward, renderChunks * 16.0, mask, visibility, frustum);
    }

    boolean sees(Part part) {
        AABB box = part.bounds();
        if (visibility != null && !visibility.visible(mask, part.visibilityBit())) {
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

    double depth(AABB box) {
        return ((box.minX + box.maxX) * 0.5 - eye.x) * forward.x
                + ((box.minY + box.maxY) * 0.5 - eye.y) * forward.y
                + ((box.minZ + box.maxZ) * 0.5 - eye.z) * forward.z;
    }
}
