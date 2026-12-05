package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Class 176 idle geometry is common to the mesh, pilot and both muzzle captures. */
final class PyrocitorPose {
    // The converted nozzle joint is behind the indexed circular face by this amount.
    static final float LIP_FROM_JOINT = .101264f;
    static final float HAND_CAMERA_SCALE = 1.05f;
    static final float PALM_SCALE = .66f;
    private static final float LIP_SIDE = .41f, LIP_HEIGHT = -.44f;
    private static final float INNER_EDGE = .88f, OUTER_CROP = 1.10f, BOTTOM_CROP = 1.28f;

    record Model(float[] vertices, float[] normals, float[] skin, Vector3f nozzle) {
        Vector3f bore() { return new Vector3f(0, 0, 1); }
        Vector3f lip() { return new Vector3f(nozzle).fma(LIP_FROM_JOINT, bore()); }
    }

    private PyrocitorPose() {}

    static Model idle(Rac1AnimatedAsset weapon) {
        var idle = Rac1ImportedItemPose.sample(weapon, 1, 0);
        var joint = Rac1AttachmentSampler.sample(weapon, "sequence_1", 0, 0).orElseThrow();
        return new Model(idle.positions(), idle.normals(), idle.skin(), new Vector3f(joint[12], joint[13], joint[14]));
    }

    static Quaternionf aimedBasis(float yaw, float pitch) {
        // The class-176 ring faces +Z; source stance 51 seats local +X as grip-up.
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Model model) {
        float focalX = projection.m00(), focalY = projection.m11();
        float side = left ? -1 : 1;
        var lip = model.lip();
        var basis = aimedBasis(180, 0);
        var relative = new Vector3f();
        float depth = .90f * HAND_CAMERA_SCALE;
        for (int i = 0; i < model.vertices().length; i += 3) {
            relative.set(model.vertices()[i], model.vertices()[i + 1], model.vertices()[i + 2])
                    .sub(lip).rotate(basis).mul(HAND_CAMERA_SCALE);
            float outward = side * relative.x * focalX;
            depth = Math.max(depth, relative.z + .34f * HAND_CAMERA_SCALE);
            depth = Math.max(depth, (outward + OUTER_CROP * relative.z) / (OUTER_CROP - LIP_SIDE));
            depth = Math.max(depth, (-outward + INNER_EDGE * relative.z) / (INNER_EDGE + LIP_SIDE));
            depth = Math.max(depth, (-relative.y * focalY + BOTTOM_CROP * relative.z) / (BOTTOM_CROP + LIP_HEIGHT));
        }
        return new Matrix4f().translation(side * LIP_SIDE * depth / focalX, LIP_HEIGHT * depth / focalY, -depth)
                .rotate(basis).scale(HAND_CAMERA_SCALE).translate(-lip.x, -lip.y, -lip.z);
    }

    static Matrix4f thirdPerson(Matrix4fc palm, float yaw, float pitch) {
        // Preserve the actual animated palm origin and player scale. Replace the wrist's
        // carry rotation with the same bore/grip basis used in the hand camera.
        var relative = new Quaternionf().setFromUnnormalized(palm).normalize().invert().mul(aimedBasis(yaw, pitch));
        return new Matrix4f().rotation(relative).scale(PALM_SCALE);
    }
}
