package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Separate camera-space and world-palm placements, using the same posed mesh and mouth. */
public final class SuckCannonPose {
    static final float PALM_SCALE = .75f;
    static final float REST_BORE_SCALE = .8249259f;
    static final float LIP_FROM_JOINT = .141342f;
    private static final float HAND_SCALE = 1.16f;
    private static final float LIP_SIDE = .48f, LIP_Y = -.43f;
    private static final float OUTER_CROP = 1.16f, INNER_EDGE = .93f, BOTTOM_CROP = 1.34f;

    record Sample(float[] vertices, float[] normals, float[] skin, Vector3f mouth, Vector3f bore) { }

    private SuckCannonPose() {}

    static Sample sample(Rac1AnimatedAsset held, int sequence, float time) {
        var mesh = Rac1ImportedItemPose.sample(held, sequence, time);
        float[] socket = Rac1AttachmentSampler.sample(held, "sequence_" + sequence, time, 0).orElseThrow();
        var mouth = new Vector3f(socket[12], socket[13], socket[14]);
        var bore = new Vector3f(socket[0], socket[1], socket[2]);
        float extension = LIP_FROM_JOINT * bore.length() / REST_BORE_SCALE;
        bore.normalize();
        mouth.fma(extension, bore);
        return new Sample(mesh.positions(), mesh.normals(), mesh.skin(), mouth, bore);
    }

    static Quaternionf basis(float yaw, float pitch) {
        return new Quaternionf().rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch)).rotateZ((float) (Math.PI / 2));
    }

    static Matrix4f firstPerson(Matrix4fc projection, boolean left, Sample neutral) {
        float side = left ? -1 : 1;
        var rotation = basis(180, 0);
        var mouth = neutral.mouth();
        var point = new Vector3f();
        float depth = .79f * HAND_SCALE;
        for (int i = 0; i < neutral.vertices().length; i += 3) {
            point.set(neutral.vertices()[i], neutral.vertices()[i + 1], neutral.vertices()[i + 2])
                    .sub(mouth).rotate(rotation).mul(HAND_SCALE);
            float outward = side * point.x * projection.m00();
            depth = Math.max(depth, point.z + .31f * HAND_SCALE);
            depth = Math.max(depth, (outward + OUTER_CROP * point.z) / (OUTER_CROP - LIP_SIDE));
            depth = Math.max(depth, (-outward + INNER_EDGE * point.z) / (INNER_EDGE + LIP_SIDE));
            depth = Math.max(depth, (-point.y * projection.m11() + BOTTOM_CROP * point.z) / (BOTTOM_CROP + LIP_Y));
        }
        return new Matrix4f().translation(side * LIP_SIDE * depth / projection.m00(), LIP_Y * depth / projection.m11(),
                -depth).rotate(rotation).scale(HAND_SCALE).translate(-mouth.x, -mouth.y, -mouth.z);
    }

    static Matrix4f palm(Matrix4fc wrist, float yaw, float pitch) {
        var relative = new Quaternionf().setFromUnnormalized(wrist).normalize().invert().mul(basis(yaw, pitch));
        return new Matrix4f().rotation(relative).scale(PALM_SCALE);
    }
}
