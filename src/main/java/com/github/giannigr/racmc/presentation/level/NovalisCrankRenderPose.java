package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.presentation.client.crank.CrankClient;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** GPU geometry is held in its rest placement; draw and cull from the same accepted receiver sample. */
final class NovalisCrankRenderPose {
    record Binding(int placement, int crank, Bounds localBounds, Matrix4dc rest, MechanismTrack track) {
        static Binding accepted(int placement, Bounds bounds, Matrix4dc authored) {
            return new Binding(placement, -1, bounds, authored, null);
        }

        static Binding from(int placement, Bounds bounds, Matrix4dc authored) {
            for (var receiver : NovalisMechanismTracks.RECEIVERS) {
                if (receiver.placement() == placement) {
                    return new Binding(placement, receiver.crankPlacement(), bounds,
                            matrix(receiver.track().rest()), receiver.track());
                }
            }
            return new Binding(placement, placement, bounds, authored, null);
        }

        Matrix4d moved(double progress, double sink) {
            if (track != null) return matrix(track.sample(progress));
            var pivot = rest.getTranslation(new Vector3d());
            // Progress is accepted in the source +Z (world +Y) orbit sense.
            return new Matrix4d().translation(pivot.x, pivot.y - sink, pivot.z)
                    .rotateY(progress * Math.TAU).translate(-pivot.x, -pivot.y, -pivot.z).mul(rest);
        }
    }

    record Draw(NovalisLevelScene.Part part, Matrix4f transform) {}

    private final Map<Integer, Integer> staticCranks;
    private final Map<Integer, Binding> dynamic;
    private final Vec3 origin;

    NovalisCrankRenderPose(Map<Integer, Integer> staticCranks, Map<Integer, Binding> dynamic, Vec3 origin) {
        this.staticCranks = staticCranks;
        this.dynamic = dynamic;
        this.origin = origin;
    }

    boolean moves(NovalisLevelScene.Part part) { return dynamic.containsKey(part.ordinal()); }

    boolean hasAcceptedRigidPart(int placement) {
        return dynamic.values().stream().anyMatch(binding -> binding.crank() == -1 && binding.placement() == placement);
    }

    boolean hiddenStatic(NovalisLevelScene.Part part, ClientLevel level) {
        var id = staticCranks.get(part.ordinal());
        return id != null && CrankClient.installed(level, id);
    }

    Draw sample(NovalisLevelScene.Part part, ClientLevel level, float partial, Rac1LevelPresentation.Hooks hooks) {
        var binding = dynamic.get(part.ordinal());
        if (binding.crank() == -1) {
            var pose = hooks.acceptedRigidPose(level, binding.placement(), binding.rest());
            return pose == null ? null : transform(part, binding, pose, origin);
        }
        var frame = CrankClient.frame(level, binding.crank());
        if (frame == null) return null;
        var moved = binding.moved(CrankClient.progress(level, binding.crank(), partial),
                CrankClient.sink(level, binding.crank(), partial));
        var pivot = moved.getTranslation(new Vector3d());
        if (!level.hasChunkAt(BlockPos.containing(pivot.x, pivot.y, pivot.z))) return null;
        return transform(part, binding, moved, origin);
    }

    static Draw transform(NovalisLevelScene.Part part, Binding binding, Matrix4dc moved, Vec3 origin) {
        return transform(part, binding.localBounds(), binding.rest(), moved, origin);
    }

    static Draw transform(NovalisLevelScene.Part part, Bounds localBounds, Matrix4dc rest, Matrix4dc moved, Vec3 origin) {
        var delta = new Matrix4d().translation(-origin.x, -origin.y, -origin.z)
                .mul(moved).mul(new Matrix4d(rest).invert()).translate(origin.x, origin.y, origin.z);
        var bounds = NovalisLevelScene.worldBounds(localBounds, moved);
        return new Draw(new NovalisLevelScene.Part(part.ordinal(), bounds, part.visibilityBit(), part.drawDistance()),
                new Matrix4f(delta));
    }

    static Matrix4d matrix(MechanismTrack.Pose pose) {
        Vec3 x = pose.axisX().scale(pose.scale()), y = pose.axisY().scale(pose.scale());
        Vec3 z = pose.axisZ().scale(pose.scale()), p = pose.pivot();
        return new Matrix4d(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, p.x, p.y, p.z, 1);
    }
}
