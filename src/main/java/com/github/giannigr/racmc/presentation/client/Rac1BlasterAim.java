package com.github.giannigr.racmc.presentation.client;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Hand-pass projection for the Blaster's visual placement. */
public final class Rac1BlasterAim {
    private Rac1BlasterAim() {}

    /** Find the point on the requested screen ray at the given camera depth. */
    static Vector3f atDepth(Matrix4fc projection, Vector2f screen, float depth) {
        var ray = new Vector4f(screen.x, screen.y, -1, 1).mul(new Matrix4f(projection).invert());
        if (ray.z == 0) return new Vector3f(0, 0, -depth);
        return new Vector3f(ray.x, ray.y, ray.z).mul(-depth / ray.z);
    }
}
