package com.github.giannigr.racmc.gameplay.crank;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Level-authored installation. Target IDs are in the same level as the crank ID. */
public record CrankPlacement(ResourceLocation level, ResourceLocation id, Vec3 anchor,
        float restYaw, double turns, Vec3 radialZero, Vec3 positiveTangent, double radius,
        List<ResourceLocation> targets, Camera camera) {
    public CrankPlacement {
        Objects.requireNonNull(level);
        Objects.requireNonNull(id);
        Objects.requireNonNull(camera);
        targets = List.copyOf(targets);
        if (!finite(anchor) || !Float.isFinite(restYaw) || !Double.isFinite(turns) || turns <= 0
                || !Double.isFinite(radius) || radius <= 0 || !finite(radialZero) || !finite(positiveTangent)
                || radialZero.y != 0 || positiveTangent.y != 0
                || Math.abs(radialZero.lengthSqr() - 1) > 1e-6
                || Math.abs(positiveTangent.lengthSqr() - 1) > 1e-6
                || Math.abs(radialZero.dot(positiveTangent)) > 1e-6 || targets.isEmpty()
                || targets.contains(id) || targets.stream().distinct().count() != targets.size()) {
            throw new IllegalArgumentException("Invalid crank placement");
        }
    }

    public Vec3 radial(double angle) {
        return radialZero.scale(Math.cos(angle)).add(positiveTangent.scale(Math.sin(angle)));
    }

    public Vec3 tangent(double angle) {
        return radial(angle + Math.PI / 2);
    }

    public double angle(Vec3 feet) {
        Vec3 offset = feet.subtract(anchor);
        return Math.atan2(offset.dot(positiveTangent), offset.dot(radialZero));
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    /** Source Euler angles in radians; position is in Minecraft world space. */
    public record Camera(Vec3 eye, Vec3 sourceEuler, double startSlope, double endSlope) {
        public Camera {
            if (!finite(eye) || !finite(sourceEuler) || !Double.isFinite(startSlope) || !Double.isFinite(endSlope)) {
                throw new IllegalArgumentException("Invalid crank camera framing");
            }
        }
    }
}
