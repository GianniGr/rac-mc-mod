package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.actions.WrenchGroundRendering;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Client draw only: calibrate the imported child silhouette about its native palm socket. */
final class WrenchGroundMesh {
    private static final float MAX_DETAIL = .065F;
    private static final float MAX_RADIUS = .18F;
    private static final float MAX_HEAD_OVERHANG = .16F;
    private static final float MAX_HEEL = .12F;

    private WrenchGroundMesh() {}

    static Rac1WrenchItemRenderer.GroundedGeometry fit(Rac1AnimatedAsset asset,
            WrenchGroundRendering.Mesh view, Vector3f target, Vector3f across, float weight) {
        var held = Rac1ImportedItemPose.sample(asset, 1, 0);
        var heldHead = head(asset, 1, 0);
        if (heldHead == null || held.positions().length == 0 || !target.isFinite()
                || heldHead.lengthSquared() < .01F) {
            return new Rac1WrenchItemRenderer.GroundedGeometry(held, new Vector3f());
        }
        if (weight == 0) return new Rac1WrenchItemRenderer.GroundedGeometry(held, heldHead);
        float restLength = heldHead.length();
        var axis = new Vector3f(heldHead).div(restLength);
        float targetLength = target.length();
        var aim = new Quaternionf();
        if (targetLength >= .01F) {
            var shaft = new Vector3f(target).div(targetLength);
            aim.rotationTo(axis, shaft);
            if (across != null) {
                var span = aim.transform(headSpan(held.positions(), axis, restLength));
                var normal = shaft.cross(span, new Vector3f());
                float roll = (float) Math.atan2(normal.dot(across), span.dot(across));
                aim.premul(new Quaternionf().rotationAxis(roll, shaft));
            }
        }
        var orientation = new Quaternionf().slerp(aim, weight);
        float length = restLength * (1 - weight) + Math.max(.01F, targetLength) * weight;

        var animated = Rac1WrenchItemRenderer.groundedMesh(asset, view);
        var animatedHead = blendedHead(asset, view, heldHead);
        var alignDetail = new Quaternionf();
        float detailScale = .0F;
        if (animated.positions().length == held.positions().length && animatedHead.lengthSquared() >= .01F) {
            float animatedLength = animatedHead.length();
            alignDetail.rotationTo(animatedHead.div(animatedLength), axis);
            detailScale = restLength / animatedLength;
        }
        float[] positions = new float[held.positions().length];
        float[] normals = new float[held.normals().length];
        // Keep the handle under the fingers and the head thickness. Only the shaft spans
        // the extra distance between them on a rigid Steve rig.
        float endZone = Math.min(.12F, Math.min(restLength, length) * .27F);
        float shaftScale = (length - 2 * endZone) / (restLength - 2 * endZone);
        var base = new Vector3f();
        var detail = new Vector3f();
        var normal = new Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            base.set(held.positions()[i], held.positions()[i + 1], held.positions()[i + 2]);
            if (detailScale > 0) {
                detail.set(animated.positions()[i], animated.positions()[i + 1], animated.positions()[i + 2]);
                alignDetail.transform(detail);
                detail.fma(detail.dot(axis) * (detailScale - 1), axis).sub(base);
                // Preserve clip-specific deflection/twist without letting the source's
                // multi-block stretch pull the handle away or enlarge the head.
                limit(detail, MAX_DETAIL);
                base.fma(weight * Math.min(1, base.length() / .20F), detail);
            }
            float along = base.dot(axis);
            var radial = detail.set(base).fma(-along, axis);
            float radialLength = radial.length();
            if (radialLength > MAX_RADIUS) {
                radial.mul(1 - weight * (1 - MAX_RADIUS / radialLength));
            }
            float bounded = along + weight * (Math.clamp(along, -MAX_HEEL, restLength + MAX_HEAD_OVERHANG) - along);
            float shaft = Math.clamp(bounded - endZone, 0, restLength - 2 * endZone);
            orientation.transform(radial.fma(bounded + shaft * (shaftScale - 1), axis));
            put(positions, i, radial);

            normal.set(held.normals()[i], held.normals()[i + 1], held.normals()[i + 2]);
            if (along > endZone && along < restLength - endZone) {
                normal.fma(normal.dot(axis) * (1 / shaftScale - 1), axis);
            }
            orientation.transform(normal);
            if (normal.lengthSquared() > 1e-8F) normal.normalize();
            put(normals, i, normal);
        }
        var fittedHead = orientation.transform(new Vector3f(axis).mul(length));
        return new Rac1WrenchItemRenderer.GroundedGeometry(new Rac1ImportedItemPose.Sample(positions, normals),
                fittedHead);
    }

    private static Vector3f headSpan(float[] positions, Vector3f axis, float length) {
        // Find the widest radial direction at the held head. Use the held mesh
        // so clip deformation cannot flip the chosen roll from frame to frame.
        var u = axis.cross(Math.abs(axis.y) < .8F ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, 1),
                new Vector3f()).normalize();
        var v = axis.cross(u, new Vector3f());
        float uu = 0, vv = 0, uv = 0;
        var point = new Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            point.set(positions[i], positions[i + 1], positions[i + 2]);
            if (point.dot(axis) < length * .65F) continue;
            float x = point.dot(u);
            float y = point.dot(v);
            uu += x * x;
            vv += y * y;
            uv += x * y;
        }
        float angle = .5F * (float) Math.atan2(2 * uv, uu - vv);
        return u.mul((float) Math.cos(angle)).fma((float) Math.sin(angle), v);
    }

    private static Vector3f blendedHead(Rac1AnimatedAsset asset, WrenchGroundRendering.Mesh view, Vector3f held) {
        var current = head(asset, view.current().sequence(), (float) view.current().seconds());
        var result = new Vector3f(held);
        if (current != null) result.fma(view.currentWeight(), current.sub(held));
        if (view.outgoingWeight() > 0) {
            var outgoing = head(asset, view.outgoing().sequence(), (float) view.outgoing().seconds());
            if (outgoing != null) result.fma(view.outgoingWeight(), outgoing.sub(held));
        }
        return result;
    }

    private static Vector3f head(Rac1AnimatedAsset asset, int sequence, float seconds) {
        if (asset == null) return null;
        return Rac1AttachmentSampler.sample(asset, "sequence_" + sequence, seconds, 1)
                .map(pose -> new Matrix4f().set(pose).getTranslation(new Vector3f())).orElse(null);
    }

    private static void limit(Vector3f point, float maximum) {
        float length = point.length();
        if (length > maximum) point.mul(maximum / length);
    }

    private static void put(float[] data, int index, Vector3f value) {
        data[index] = value.x;
        data[index + 1] = value.y;
        data[index + 2] = value.z;
    }
}
