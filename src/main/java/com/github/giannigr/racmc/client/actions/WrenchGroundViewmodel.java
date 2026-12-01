package com.github.giannigr.racmc.client.actions;

import com.github.giannigr.racmc.actions.SteveWrenchPose;
import com.github.giannigr.racmc.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.actions.WrenchSteveRig;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.client.render.Rac1WrenchItemRenderer;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Grounded local hand pass, in camera space before the native hand bob and sway. */
final class WrenchGroundViewmodel {
    private WrenchGroundViewmodel() {}

    static Pose prepare(WrenchGroundRendering.Draw draw, WrenchGroundRendering.Mesh clips,
            Rac1AnimatedAsset asset, float cameraYaw, float equip, Matrix4fc projection) {
        float side = draw.left() ? -1 : 1;
        float weight = draw.weight();
        var arc = draw.arc();
        var direction = arc.head().subtract(arc.hand());
        float yaw = (draw.yaw() - Math.clamp(Mth.wrapDegrees(draw.yaw() - cameraYaw), -25, 25)) * Mth.DEG_TO_RAD;
        float sweep = Math.clamp((float) (-direction.x() * Mth.cos(yaw) - direction.z() * Mth.sin(yaw))
                / 1.35F, -1, 1);
        float height = Math.clamp((float) (arc.head().y() - 1.07) / .41F, -1, 1);
        var body = draw.body();
        var authoredArm = WrenchSteveRig.modelPart(draw.left() ? body.left() : body.right(), 0)
                .transformDirection(0, 1, 0, new Vector3f());
        body.root().transformDirection(authoredArm);
        float windup = -authoredArm.y;
        float opening = Math.clamp(projection.m11() / projection.m00() * .72F, .45F, 1);
        // Retarget the lateral and descending cues to a shorter, readable camera-space shaft.
        // The native item display stays the basis, including at the first and last blended frames.
        var display = WrenchSteveRig.itemDisplay();
        var target = new Vector3f(.45F * opening * sweep + .10F * side,
                .68F + .30F * height + .15F * windup, -.25F).normalize(.49F);
        new Matrix4f(display).invert().transformDirection(target);
        var wrench = Rac1WrenchItemRenderer.fitGrounded(asset, clips, target, weight);

        float depth = .79F + .05F * Math.abs(sweep);
        float lower = .60F * equip;
        var grip = new Vector3f(side * .56F, -.52F - lower, -.72F);
        var fit = fitWrench(display, wrench.sample().positions(), side, depth, projection);
        float x = Math.clamp(.43F + side * sweep * .10F, fit.left, fit.right);
        float y = Math.clamp(-.44F + .075F * height + .035F * windup, fit.bottom, fit.top);
        grip.lerp(new Vector3f(side * x, y - lower, -depth), weight);
        var item = new Matrix4f().translation(grip).mul(display).scale(.70F + (fit.scale - .70F) * weight);
        float supportDepth = .63F;
        var support = new Vector3f(-side * Math.min(.34F - .045F * side * sweep,
                .62F * supportDepth / projection.m00()),
                (-.69F + .065F * height) * supportDepth / projection.m11() - lower, -supportDepth);
        return new Pose(arm(grip, draw.left(), lower), arm(support, !draw.left(), lower), item, wrench);
    }

    private static Matrix4f arm(Vector3f grip, boolean left, float lower) {
        // Reach from a stable, near-camera shoulder to the palm. Adjust along the limb,
        // keeping native cube width, texture and wrist depth and drawing the sleeve with it.
        var shoulder = new Vector3f(left ? -.175F : .175F, -.49F - lower, -.30F);
        var reach = new Vector3f(grip).sub(shoulder);
        var nativePalm = SteveWrenchPose.socket(new Matrix4f(), left).getTranslation(new Vector3f());
        float length = (float) Math.sqrt(reach.lengthSquared() - nativePalm.x * nativePalm.x
                - nativePalm.z * nativePalm.z) / nativePalm.y;
        nativePalm.y *= length;
        var aim = new Quaternionf().rotationTo(nativePalm.normalize(), reach.normalize());
        return new Matrix4f().translation(shoulder).rotate(aim).scale(1, length, 1);
    }

    private static Fit fitWrench(Matrix4fc display, float[] mesh, float side, float depth, Matrix4fc projection) {
        // Compute a translation interval at the chosen depth. A narrow hand projection
        // can reduce the mesh uniformly about its attached palm; nothing backs the arms away.
        float x = projection.m00();
        float y = projection.m11();
        float inner = Math.clamp(.175F * x, .09F, .35F) / x;
        float outer = .80F / x;
        float bottom = -.70F / y;
        float top = -.175F / y;
        float leftInset = 0, rightInset = 0, bottomInset = 0, topInset = 0;
        var vertex = new Vector3f();
        for (int i = 0; i < mesh.length; i += 3) {
            display.transformDirection(vertex.set(mesh[i], mesh[i + 1], mesh[i + 2]))
                    .mul(WrenchActionGeometry.STEVE_MESH_SCALE);
            float lateral = side * vertex.x;
            leftInset = Math.max(leftInset, -lateral - inner * vertex.z);
            rightInset = Math.max(rightInset, lateral + outer * vertex.z);
            bottomInset = Math.max(bottomInset, -vertex.y - bottom * vertex.z);
            topInset = Math.max(topInset, vertex.y + top * vertex.z);
        }
        float scale = Math.min(.70F, Math.min(depth * (outer - inner) / (leftInset + rightInset),
                depth * (top - bottom) / (bottomInset + topInset)));
        float left = depth * inner + scale * leftInset;
        float floor = depth * bottom + scale * bottomInset;
        return new Fit(scale, left, Math.max(left, depth * outer - scale * rightInset),
                floor, Math.max(floor, depth * top - scale * topInset));
    }

    private record Fit(float scale, float left, float right, float bottom, float top) {}

    record Pose(Matrix4f main, Matrix4f support, Matrix4f item,
            Rac1WrenchItemRenderer.GroundedGeometry wrench) {}
}
