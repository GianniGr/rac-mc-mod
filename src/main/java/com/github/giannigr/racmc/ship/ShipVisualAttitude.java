package com.github.giannigr.racmc.ship;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Visual rotation around the cockpit only. Rider and collision positions remain upright. */
public record ShipVisualAttitude(Vec3 pivot, float pitch, float bank) {
    public Quaternionf rotation() {
        return new Quaternionf().rotationX(pitch * Mth.DEG_TO_RAD).rotateZ(bank * Mth.DEG_TO_RAD);
    }

    public Vec3 toYawLocal(Vec3 hullPoint) {
        return hullPoint.subtract(pivot).zRot(-bank * Mth.DEG_TO_RAD)
                .xRot(-pitch * Mth.DEG_TO_RAD).add(pivot);
    }

    public Vec3 toHullLocal(Vec3 yawLocalPoint) {
        return directionToHullLocal(yawLocalPoint.subtract(pivot)).add(pivot);
    }

    public Vec3 directionToHullLocal(Vec3 yawLocalDirection) {
        return yawLocalDirection.xRot(pitch * Mth.DEG_TO_RAD).zRot(bank * Mth.DEG_TO_RAD);
    }
}
