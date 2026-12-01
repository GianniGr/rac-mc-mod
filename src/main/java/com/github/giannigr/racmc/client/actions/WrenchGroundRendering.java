package com.github.giannigr.racmc.client.actions;

import com.github.giannigr.racmc.actions.ActionRotation;
import com.github.giannigr.racmc.actions.ActionVector;
import com.github.giannigr.racmc.actions.SteveWrenchPose;
import com.github.giannigr.racmc.actions.WrenchActionPresentation;
import com.github.giannigr.racmc.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.actions.WrenchGroundArc;
import com.github.giannigr.racmc.actions.WrenchGroundSwing;
import com.github.giannigr.racmc.actions.WrenchOriginalClock;
import com.github.giannigr.racmc.actions.WrenchSteveRig;
import com.github.giannigr.racmc.actions.WrenchSteveRig.Part;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.Rac1Animation;
import com.github.giannigr.racmc.cache.Rac1CacheContent;
import com.github.giannigr.racmc.client.RacMcClient;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Client-only ISO-backed poses. Each optional channel falls back independently. */
public final class WrenchGroundRendering {
    private static Rac1CacheContent content;
    private static WrenchGroundRendering local = new WrenchGroundRendering(null, null);
    private static final Body REST = new Body(new Matrix4f(),
            new Part(-5, 2, 0, -.85F, -.15F, .20F), new Part(5, 2, 0, -.85F, .15F, -.20F),
            new Quaternionf());
    private static final float HAND_CENTER_Y = -.45F;

    private final Map<WrenchGroundSwing, Clip> body = new EnumMap<>(WrenchGroundSwing.class);
    private final Map<WrenchGroundSwing, Clip> child = new EnumMap<>(WrenchGroundSwing.class);
    private final WrenchSteveRig rig;

    WrenchGroundRendering(Rac1AnimatedAsset hero, Rac1AnimatedAsset wrench) {
        WrenchSteveRig projection = null;
        if (hero != null) {
            try {
                projection = new WrenchSteveRig(hero, wrench);
            } catch (IllegalArgumentException unusableRig) {
                // This actor can still present the authored grounded pose.
            }
        }
        rig = projection;
        for (var swing : WrenchGroundSwing.values()) {
            if (rig != null) load(body, swing, hero, "ratchet_sequence_", swing.bodySequence, swing.bodyIndex);
            if (wrench != null) load(child, swing, wrench, "sequence_", swing.childSequence, swing.childIndex);
        }
    }

    private static void load(Map<WrenchGroundSwing, Clip> clips, WrenchGroundSwing swing,
            Rac1AnimatedAsset asset, String prefix, int sequence, int index) {
        for (var animation : asset.animations()) {
            if (!animation.name().equals(prefix + sequence)) continue;
            try {
                var clock = new WrenchOriginalClock.Timeline(animation.sourceTiming());
                double start = clock.indexSeconds(index);
                if (start < clock.lastSeconds() && Double.isFinite(start)) {
                    clips.put(swing, new Clip(animation, start, clock.lastSeconds()));
                }
            } catch (IllegalArgumentException unavailable) {
                // A missing individual clock must not disable the other clip or grounded input.
            }
            return;
        }
    }

    private static WrenchGroundRendering local() {
        var current = RacMcClient.assets().content().orElse(null);
        if (current != content) {
            content = current;
            local = current == null ? new WrenchGroundRendering(null, null)
                    : new WrenchGroundRendering(current.animatedAsset(), current.wrench());
        }
        return local;
    }

    static WrenchActionPresentation presentation(WrenchGroundClient.Frame frame) {
        var visual = local();
        var swing = frame.swing();
        var mesh = visual.mesh(frame);
        var clip = visual.body.get(swing);
        return new WrenchActionPresentation(frame.snapshot().action(), WrenchActionPresentation.Phase.NORMAL,
                swing.bodySequence, mesh.current.sequence, clip == null ? 0 : clip.seconds(frame.age(), swing.bodyBlend),
                mesh.current.seconds, weight(frame, false).total(), mesh.currentWeight,
                true, ActionVector.ZERO, 0, ActionRotation.IDENTITY);
    }

    public static Mesh mesh(Player player, float partialTick) {
        var frame = WrenchGroundClient.frame(player, partialTick);
        return frame == null ? Mesh.HELD : local().mesh(frame);
    }

    static Draw pose(Player player, float partialTick) {
        var frame = WrenchGroundClient.frame(player, partialTick);
        if (frame == null) return null;
        boolean slim = player instanceof AbstractClientPlayer client && client.getSkin().model() == PlayerSkin.Model.SLIM;
        return local().pose(frame, slim);
    }

    Draw pose(WrenchGroundClient.Frame frame, boolean slim) {
        var swing = frame.swing();
        var state = frame.snapshot();
        boolean left = state.left();
        var current = sample(swing, frame.age(), left, slim);
        var weights = weight(frame, false);
        float yaw = state.yaw();
        var arc = WrenchGroundArc.sample(swing, frame.age(), left, Vec3.ZERO, yaw);
        if (weights.outgoing > 0) {
            var before = sample(swing.previous(), state.outgoingAge(), left, slim);
            float blend = weights.current / weights.total();
            current = interpolate(before, current, blend);
            arc = WrenchGroundArc.sample(swing.previous(), state.outgoingAge(), left, Vec3.ZERO,
                    state.outgoingYaw()).lerp(arc, blend);
            yaw = net.minecraft.util.Mth.rotLerp(blend, state.outgoingYaw(), yaw);
        }
        return new Draw(current, weights.total(), yaw, left, slim, arc);
    }

    Mesh mesh(WrenchGroundClient.Frame frame) {
        var swing = frame.swing();
        var weights = weight(frame, true);
        return new Mesh(meshFrame(swing, frame.age()),
                weights.outgoing > 0 ? meshFrame(swing.previous(), frame.snapshot().outgoingAge())
                        : MeshFrame.HELD, weights.current, weights.outgoing);
    }

    private MeshFrame meshFrame(WrenchGroundSwing swing, double age) {
        var clip = child.get(swing);
        return clip == null ? MeshFrame.HELD : new MeshFrame(swing.childSequence, clip.seconds(age, swing.childBlend));
    }

    private Body sample(WrenchGroundSwing swing, double age, boolean left, boolean slim) {
        var clip = body.get(swing);
        if (clip != null) {
            try {
                var sample = rig.sampleGrounded(clip.animation, clip.seconds(age, swing.bodyBlend),
                        clip.start, left, slim);
                if (sample.root().isFinite() && sample.itemAdjustment().isFinite()) {
                    return new Body(sample.root(), sample.rightArm(), sample.leftArm(),
                            rotation(sample.itemAdjustment()));
                }
            } catch (IllegalArgumentException unusablePose) {
                // Retain a pose even if an optional source track cannot be mapped to the rigid arm.
            }
        }
        return fallback(swing, age, left);
    }

    /** Three authored presentation-only gestures for a missing body track. */
    private static Body fallback(WrenchGroundSwing swing, double age, boolean left) {
        float windup = smooth(age / swing.firstActive());
        float strike = smooth((age - swing.firstActive()) / (swing.lastActive() - swing.firstActive()));
        float side = left ? -1 : 1;
        float direction = swing == WrenchGroundSwing.B ? -side : side;
        float turn = direction * (.60F * windup - 1.20F * strike);
        float pitch = swing == WrenchGroundSwing.C ? -.45F * windup + .75F * strike : .12F * strike;
        var root = WrenchSteveRig.modelRoot(new Quaternionf().rotationYXZ(turn * .50F, pitch, 0), false);
        float armPitch = swing == WrenchGroundSwing.C ? -1.05F - 1.55F * windup + 1.95F * strike
                : -.85F - .48F * windup - .24F * strike;
        var hand = new Part(-5 * side, 2, 0, armPitch, turn, side * (.32F - .70F * strike));
        var free = new Part(5 * side, 2, 0, -.40F + .20F * strike, -turn * .5F, -side * .14F);
        return new Body(root, left ? free : hand, left ? hand : free,
                new Quaternionf().rotationZ(-turn * .55F));
    }

    private static Matrix4f firstPersonFrame(Draw draw, float equip, float side, float drop) {
        // Ease the whole rig from the ordinary first-person grip into a dedicated camera fit.
        // At zero weight its item matrix is exactly the default held transform.
        float distance = 1.85F;
        var fitted = new Matrix4f().translation(side * distance, drop * distance, -distance)
                .scale(-.61F, -.61F, .61F);
        if (draw.weight == 1) return fitted;
        var nativeGrip = new Matrix4f().translation(draw.left ? -.56F : .56F, -.52F - equip * .60F, -.72F)
                .mul(WrenchSteveRig.itemDisplay()).scale(.70F);
        var base = nativeGrip.mul(firstPersonSocket(REST, draw.left, draw.slim).invert());
        return blendTransform(base, fitted, draw.weight).scale(.70F - .09F * draw.weight);
    }

    static Matrix4f fitFirstPerson(Draw draw, FirstPerson held, float[] mesh,
            float equip, Matrix4fc projection) {
        float side = draw.left ? -1 : 1;
        // Reserve an angle for the native offhand, including a resting shield. Convert
        // it through the hand projection so wide viewports keep more swing travel.
        float inner = Math.clamp(.175F * projection.m00(), .09F, .35F);
        float center = Math.max(.42F, inner + .225F);
        float xSlope = side * center / projection.m00();
        float ySlope = HAND_CENTER_Y / projection.m11();
        var camera = firstPersonFrame(draw, equip, xSlope, ySlope);
        if (draw.weight == 0) return camera;
        // Fit down the main-hand viewing ray rather than down the reticle ray. Keep
        // room above for aim/bob and across the center for the native offhand. Use
        // the same bounds when that hand is empty so occupancy cannot reframe the swing.
        var framing = new HandFraming(projection.m00() * side, projection.m11(), inner, center);
        var item = new Matrix4f(camera).mul(held.socket).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
        var point = new Vector3f();
        for (int vertex = 0; vertex < mesh.length; vertex += 3) {
            item.transformPosition(mesh[vertex], mesh[vertex + 1], mesh[vertex + 2], point);
            framing.include(point, true);
        }
        var root = new Matrix4f(camera).mul(held.body.root);
        framing.includeSleeve(root, held.body.right, !draw.left, held.armLength);
        framing.includeSleeve(root, held.body.left, draw.left, held.armLength);
        float depth = framing.depth * smooth(draw.weight / .25);
        return camera.m30(camera.m30() + xSlope * depth).m31(camera.m31() + ySlope * depth)
                .m32(camera.m32() - depth);
    }

    private static final class HandFraming {
        final float horizontal;
        final float vertical;
        final float inner;
        final float center;
        float depth;

        HandFraming(float horizontal, float vertical, float inner, float center) {
            this.horizontal = horizontal;
            this.vertical = vertical;
            this.inner = inner;
            this.center = center;
        }

        void include(Vector3f point, boolean main) {
            float x = point.x * horizontal;
            float y = point.y * vertical;
            float z = point.z;
            float left = main ? inner : -.82F;
            // Solve each frustum-plane inequality for the extra depth along
            // the hand's viewing ray. No per-part clamp or rescale.
            depth = Math.max(depth, z + .10F);
            depth = Math.max(depth, (x + .82F * z) / (.82F - center));
            depth = Math.max(depth, (-x - left * z) / (center - left));
            depth = Math.max(depth, (y - .16F * z) / (-.16F - HAND_CENTER_Y));
            depth = Math.max(depth, (-y + .75F * z) / (HAND_CENTER_Y + .75F));
        }

        void includeSleeve(Matrix4f root, Part arm, boolean main, float length) {
            var transform = new Matrix4f(root).mul(WrenchSteveRig.modelPart(arm, 0))
                    .scale(1, main ? length : 1, 1);
            var point = new Vector3f();
            // Bounding cuboid for slim and default arm skin and sleeve layers.
            for (float x : new float[] {-.22F, .22F}) {
                for (float y : new float[] {-.16F, .68F}) {
                    for (float z : new float[] {-.16F, .16F}) {
                        include(transform.transformPosition(x, y, z, point), main);
                    }
                }
            }
        }
    }

    static FirstPerson firstPerson(Draw draw, float cameraYaw) {
        var world = WrenchSteveRig.world(0, 0, 0, draw.yaw);
        var grip = alignGrip(interpolate(REST, draw.body, draw.weight), world, draw);
        var pose = grip.body;
        var socket = firstPersonSocket(pose, draw.left, draw.slim, grip.armLength);
        // The fit uses the same authored tip before the whole viewmodel follows the camera.
        var head = new Matrix4f(world).mul(socket).scale(WrenchActionGeometry.STEVE_MESH_SCALE)
                .invert().transformPosition(point(draw.arc.head()));
        float relativeYaw = net.minecraft.util.Mth.wrapDegrees(draw.yaw - cameraYaw);
        var facing = new Matrix4f().rotateY((float) Math.toRadians(Math.clamp(relativeYaw, -30, 30))
                * draw.weight);
        var body = new Body(new Matrix4f(facing).mul(pose.root), pose.right, pose.left, pose.wrist);
        return new FirstPerson(body, facing.mul(socket), head, grip.armLength);
    }

    static Matrix4f firstPersonSocket(Body body, boolean left, boolean slim) {
        return firstPersonSocket(body, left, slim, 1);
    }

    static Matrix4f firstPersonSocket(Body body, boolean left, boolean slim, float length) {
        float slimOffset = slim ? (left ? -.5F : .5F) : 0;
        var arm = WrenchSteveRig.modelPart(left ? body.left : body.right, slimOffset).scale(1, length, 1);
        return new Matrix4f(body.root).mul(SteveWrenchPose.socket(arm, left))
                .mul(WrenchSteveRig.itemDisplay()).mul(wristAdjustment(body.wrist, length));
    }

    static Matrix4f wristAdjustment(Quaternionf wrist, float armLength) {
        // The native arm's Y maps to the wrench display's Z. Undo length scaling after
        // translating to the actual palm so only the limb and sleeve are stretched.
        return new Matrix4f().scale(1, 1, 1 / armLength).rotate(wrist);
    }

    static GripPose alignGrip(Body pose, Matrix4fc world, Draw draw) {
        if (draw.weight == 0) return new GripPose(pose, 1);
        var arm = draw.left ? pose.left : pose.right;
        float slimOffset = draw.slim ? (draw.left ? -.5F : .5F) : 0;
        var part = WrenchSteveRig.modelPart(arm, slimOffset);
        var target = new Matrix4f(world).mul(pose.root).invert().transformPosition(point(draw.arc.hand()))
                .sub(part.getTranslation(new Vector3f()));
        if (!target.isFinite() || target.lengthSquared() < 1e-6F) return new GripPose(pose, 1);
        // Keep the pivot, width and roll of the native arm. A bounded length-only
        // correction approximates Ratchet's bent elbow on Steve's single rigid cuboid.
        var palm = SteveWrenchPose.socket(new Matrix4f(), draw.left).getTranslation(new Vector3f());
        float desiredLength = (float) Math.sqrt(Math.max(0,
                target.lengthSquared() - palm.x * palm.x - palm.z * palm.z)) / Math.abs(palm.y);
        float length = 1 + (Math.clamp(desiredLength, .70F, 1.18F) - 1) * draw.weight;
        palm.y *= length;
        var aim = new Quaternionf().rotationTo(part.transformDirection(palm).normalize(), target.normalize());
        var aimed = new Quaternionf().slerp(aim, draw.weight)
                .mul(new Quaternionf().rotationZYX(arm.zRot(), arm.yRot(), arm.xRot()));
        var rotation = new Matrix4f().rotate(aimed);
        float pitch = (float) Math.asin(Math.clamp(-rotation.m02(), -1, 1));
        float roll;
        float yaw;
        if (Math.abs(rotation.m02()) < .999999F) {
            roll = (float) Math.atan2(rotation.m12(), rotation.m22());
            yaw = (float) Math.atan2(rotation.m01(), rotation.m00());
        } else {
            roll = (float) Math.atan2(-rotation.m21(), rotation.m11());
            yaw = 0;
        }
        var aligned = new Part(arm.x(), arm.y(), arm.z(), roll, pitch, yaw);
        return new GripPose(new Body(pose.root, draw.left ? pose.right : aligned,
                draw.left ? aligned : pose.left, pose.wrist), length);
    }

    static Vector3f point(ActionVector point) {
        return new Vector3f((float) point.x(), (float) point.y(), (float) point.z());
    }

    private static Body interpolate(Body from, Body to, float weight) {
        if (weight == 0) return from;
        if (weight == 1) return to;
        return new Body(blendTransform(from.root, to.root, weight), blend(from.right, to.right, weight),
                blend(from.left, to.left, weight), new Quaternionf(from.wrist).slerp(to.wrist, weight));
    }

    static Matrix4f blendTransform(Matrix4f from, Matrix4f to, float weight) {
        return new Matrix4f().translation(from.getTranslation(new Vector3f())
                .lerp(to.getTranslation(new Vector3f()), weight))
                .rotate(rotation(from).slerp(rotation(to), weight));
    }

    private static Part blend(Part from, Part to, float weight) {
        var fromRotation = new Quaternionf().rotationZYX(from.zRot(), from.yRot(), from.xRot());
        var angles = fromRotation.slerp(new Quaternionf().rotationZYX(to.zRot(), to.yRot(), to.xRot()), weight)
                .getEulerAnglesZYX(new Vector3f());
        return new Part(from.x() + (to.x() - from.x()) * weight, from.y() + (to.y() - from.y()) * weight,
                from.z() + (to.z() - from.z()) * weight, angles.x, angles.y, angles.z);
    }

    private static Quaternionf rotation(Matrix4f matrix) {
        return matrix.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    private static Weights weight(WrenchGroundClient.Frame frame, boolean mesh) {
        var swing = frame.swing();
        float entry = smooth(frame.age() / (mesh ? swing.childBlend : swing.bodyBlend));
        float exit = recovery(swing, frame.age());
        float previous = swing == WrenchGroundSwing.A ? 0
                : recovery(swing.previous(), frame.snapshot().outgoingAge());
        return new Weights(entry * exit, (1 - entry) * previous * exit);
    }

    private static float recovery(WrenchGroundSwing swing, double age) {
        // The last active snapshot can precede exit by up to two source updates.
        // Settle into the native pose by then, so the terminal snapshot cannot cut the fade short.
        int settled = swing.recoveryEnd() - (WrenchGroundSwing.UPDATES_PER_TICK - 1);
        return smooth((settled - age) / WrenchGroundSwing.EXIT_BLEND);
    }

    private static float smooth(double fraction) {
        float t = (float) Math.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private record Clip(Rac1Animation animation, double start, double end) {
        double seconds(double age, int blend) {
            return Math.min(end, start + Math.max(0, age - blend) / WrenchGroundSwing.UPDATES_PER_SECOND);
        }
    }

    private record Weights(float current, float outgoing) {
        float total() { return current + outgoing; }
    }

    record Body(Matrix4f root, Part right, Part left, Quaternionf wrist) {}
    record Draw(Body body, float weight, float yaw, boolean left, boolean slim, WrenchGroundArc arc) {}
    record GripPose(Body body, float armLength) {}
    record FirstPerson(Body body, Matrix4f socket, Vector3f head, float armLength) {}

    public record MeshFrame(int sequence, double seconds) {
        static final MeshFrame HELD = new MeshFrame(1, 0);
    }
    public record Mesh(MeshFrame current, MeshFrame outgoing, float currentWeight, float outgoingWeight) {
        static final Mesh HELD = new Mesh(MeshFrame.HELD, MeshFrame.HELD, 1, 0);
    }
}
