package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.presentation.client.render.Rac1WrenchItemRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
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
        // Let the shaft rise out of the palm in screen space as it sweeps. A shaft
        // pointing into the scene puts the head behind the camera-facing sleeve.
        var display = WrenchSteveRig.itemDisplay();
        var target = new Vector3f(.58F * opening * sweep + .08F * side,
                .82F + .26F * height + .12F * windup, .14F).normalize(.66F);
        var across = new Vector3f(target.y, -target.x, 0).normalize();
        var meshFrame = new Matrix4f(display).invert();
        meshFrame.transformDirection(target);
        meshFrame.transformDirection(across);
        var wrench = Rac1WrenchItemRenderer.fitGroundedViewmodel(asset, clips, target, across, weight);

        float depth = .88F + .04F * Math.abs(sweep);
        float lower = .60F * equip;
        var grip = new Vector3f(side * .56F, -.52F - lower, -.72F);
        var fit = fitWrench(display, wrench.sample().positions(), side, depth, projection);
        float x = Math.clamp(.43F + side * sweep * .10F, fit.left, fit.right);
        float y = Math.clamp(-.53F + .075F * height + .035F * windup, fit.bottom, fit.top);
        grip.lerp(new Vector3f(side * x, y - lower, -depth), weight);
        var item = new Matrix4f().translation(grip).mul(display).scale(.70F + (fit.scale - .70F) * weight);
        float supportDepth = .79F;
        var support = new Vector3f(-side * Math.min(.44F - .055F * side * sweep,
                .56F * supportDepth / projection.m00()),
                (-.88F + .05F * height) * supportDepth / projection.m11() - lower, -supportDepth);
        return new Pose(arm(grip, draw.left(), draw.slim(), .71F, lower, projection),
                arm(support, !draw.left(), draw.slim(), .64F, lower, projection), item, wrench);
    }

    private static Matrix4f arm(Vector3f grip, boolean left, boolean slim, float width,
            float lower, Matrix4fc projection) {
        float depth = .55F;
        float x = Math.min(.42F, .72F * depth / projection.m00());
        var shoulder = new Vector3f(left ? -x : x,
                Math.min(-1.32F * depth / projection.m11() - lower, grip.y - .22F), -depth);
        var up = new Vector3f(grip).sub(shoulder);
        var palm = palm(left, slim);
        float length = up.length() / palm.y;
        up.normalize();
        // A baked arm runs along local +Y. Turn its -Z palm toward the camera
        // and scale its cross-section together with its matching skin sleeve.
        var across = new Vector3f(-up.y, up.x, 0).normalize();
        var back = new Vector3f(across).cross(up);
        across.mul(width);
        back.mul(width);
        up.mul(length);
        return new Matrix4f(across.x, across.y, across.z, 0, up.x, up.y, up.z, 0,
                back.x, back.y, back.z, 0, grip.x, grip.y, grip.z, 1)
                .translate(-palm.x, -palm.y, -palm.z);
    }

    static Vector3f palm(boolean left, boolean slim) {
        // A point inside the last pixel of the baked palm, centered across the
        // slim/classic cuboid and inset half a pixel from its camera-facing face.
        return new Vector3f((left ? 1 : -1) * (slim ? .5F : 1F) / 16, 9.5F / 16, -1.5F / 16);
    }

    private static Fit fitWrench(Matrix4fc display, float[] mesh, float side, float depth, Matrix4fc projection) {
        // Compute a translation interval at the chosen depth. A narrow hand
        // projection can reduce the mesh uniformly about its attached palm.
        float x = projection.m00();
        float y = projection.m11();
        float inner = Math.clamp(.175F * x, .09F, .35F) / x;
        float outer = .80F / x;
        // Reserve room below the wrench and grip for the native hand bob applied after this fit.
        float bottom = -.74F / y;
        float top = -.155F / y;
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
            Rac1WrenchItemRenderer.GroundedGeometry wrench) {
        void placeWrench(PoseStack poses) {
            poses.mulPose(item);
            // Apply after the hand pivot and camera fit. The mesh renderer still applies its usual Steve scale.
            poses.scale(2, 2, 2);
        }
    }
}
