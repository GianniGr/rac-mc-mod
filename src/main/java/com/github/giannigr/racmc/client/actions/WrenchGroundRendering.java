package com.github.giannigr.racmc.client.actions;

import com.github.giannigr.racmc.actions.ActionRotation;
import com.github.giannigr.racmc.actions.ActionVector;
import com.github.giannigr.racmc.actions.WrenchActionPresentation;
import com.github.giannigr.racmc.actions.WrenchActionGeometry;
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
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Client-only ISO-backed poses. Each optional channel falls back independently. */
public final class WrenchGroundRendering {
    private static Rac1CacheContent content;
    private static WrenchGroundRendering local = new WrenchGroundRendering(null, null);
    private static final Body REST = new Body(new Matrix4f(),
            new Part(-5, 2, 0, -.85F, -.15F, .20F), new Part(5, 2, 0, -.85F, .15F, -.20F),
            new Quaternionf());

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
        if (weights.outgoing > 0) {
            var before = sample(swing.previous(), state.outgoingAge(), left, slim);
            float blend = weights.current / weights.total();
            current = interpolate(before, current, blend);
            yaw = net.minecraft.util.Mth.rotLerp(blend, state.outgoingYaw(), yaw);
        }
        return new Draw(current, weights.total(), yaw, left, slim);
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

    static Matrix4f firstPersonFrame(Draw draw, float equip) {
        // Ease the whole rig from the ordinary first-person grip into a dedicated camera fit.
        // At zero weight its item matrix is exactly the default held transform.
        var fitted = new Matrix4f().translation(0, .04F, -1.75F).scale(-.73F, -.73F, .73F);
        if (draw.weight == 1) return fitted;
        var nativeGrip = new Matrix4f().translation(draw.left ? -.56F : .56F, -.52F - equip * .60F, -.72F)
                .mul(WrenchSteveRig.itemDisplay()).scale(.70F);
        var base = nativeGrip.mul(firstPersonSocket(REST, draw.left, draw.slim).invert());
        return blendTransform(base, fitted, draw.weight).scale(.70F + .03F * draw.weight);
    }

    static Matrix4f fitFirstPerson(Draw draw, Body body, Matrix4f socket, float[] mesh,
            float equip, float aspect) {
        var camera = firstPersonFrame(draw, equip);
        if (draw.weight == 0) return camera;
        // The hand pass uses a 70-degree projection. Fit the actual deformed mesh and both
        // sleeves in camera space, reserving room for vanilla view bob and camera lag.
        float rise = .81F * (float) Math.tan(Math.toRadians(35));
        float run = rise * Math.max(.25F, aspect);
        var item = new Matrix4f(camera).mul(socket).scale(WrenchActionGeometry.STEVE_MESH_SCALE);
        var point = new Vector3f();
        float depth = 0;
        for (int vertex = 0; vertex < mesh.length; vertex += 3) {
            item.transformPosition(mesh[vertex], mesh[vertex + 1], mesh[vertex + 2], point);
            depth = Math.max(depth, requiredDepth(point, run, rise));
        }
        var root = new Matrix4f(camera).mul(body.root);
        depth = Math.max(depth, Math.max(sleeveDepth(root, body.right, run, rise),
                sleeveDepth(root, body.left, run, rise)));
        // Ease the framing correction in/out with the native held hand. It does not move the
        // camera or the grip relative to the arm, even during the very long source mesh keys.
        return camera.m32(camera.m32() - depth * smooth(draw.weight / .25));
    }

    private static float requiredDepth(Vector3f point, float run, float rise) {
        return point.z + Math.max(.10F, Math.max(Math.abs(point.x) / run, Math.abs(point.y) / rise));
    }

    private static float sleeveDepth(Matrix4f root, Part arm, float run, float rise) {
        var transform = new Matrix4f(root).mul(WrenchSteveRig.modelPart(arm, 0));
        var point = new Vector3f();
        float depth = 0;
        // Slim and default arm cubes and their outer player-skin layers.
        for (float x : new float[] {-.22F, .22F}) {
            for (float y : new float[] {-.16F, .68F}) {
                for (float z : new float[] {-.16F, .16F}) {
                    depth = Math.max(depth, requiredDepth(transform.transformPosition(x, y, z, point), run, rise));
                }
            }
        }
        return depth;
    }

    static Body firstPersonBody(Draw draw, float cameraYaw) {
        float relativeYaw = net.minecraft.util.Mth.wrapDegrees(draw.yaw - cameraYaw);
        var facing = new Matrix4f().rotateY((float) Math.toRadians(Math.clamp(relativeYaw, -30, 30))
                * draw.weight);
        var pose = interpolate(REST, draw.body, draw.weight);
        return new Body(facing.mul(pose.root), pose.right, pose.left, pose.wrist);
    }

    static Matrix4f firstPersonSocket(Body body, boolean left, boolean slim) {
        return WrenchSteveRig.nativeSocket(body.root, left ? body.left : body.right, left, slim)
                .rotate(body.wrist);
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
    record Draw(Body body, float weight, float yaw, boolean left, boolean slim) {}

    public record MeshFrame(int sequence, double seconds) {
        static final MeshFrame HELD = new MeshFrame(1, 0);
    }
    public record Mesh(MeshFrame current, MeshFrame outgoing, float currentWeight, float outgoingWeight) {
        static final Mesh HELD = new Mesh(MeshFrame.HELD, MeshFrame.HELD, 1, 0);
    }
}
