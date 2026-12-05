package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.MobySequenceReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Actor;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.ActorKey;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Rig;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.TrailPair;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Transform;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec3;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.Data;
import java.io.IOException;
import java.util.Arrays;

/** Class-local sequence 2, key zero, overlaid by the flight slot's four rotations. */
record FlightRig(Rig publicRig, Rac1Skeleton skeleton, Rac1Animation closed, int canopy, int engine1, int engine2) {
    static FlightRig decode(int id, Data data, Rac1Texture texture) throws IOException {
        try {
            var reader = MobyClassReader.of(data.copy());
            float scale = reader.scale();
            int joints = reader.jointCount();
            require(Float.isFinite(scale) && scale > 0 && scale <= 1
                    && joints >= 4 && joints <= 64 && reader.sequenceCount() == 3, "flight rig header");
            data.range(MobyClassReader.HEADER_SIZE, 3 * 4);
            int bind = data.i32(0x14);
            int rest = data.i32(0x18);
            data.range(bind, joints * 64);
            data.range(rest, joints * 16);
            for (int j = 0; j < joints; j++) {
                for (int axis = 0; axis < 16; axis++) data.f32(bind + j * 64 + axis * 4);
                data.vec3(rest + j * 16);
                int parentPointer = data.i32(rest + j * 16 + 12);
                long displacement = parentPointer - 0x70000000L;
                require(j == 0 ? parentPointer == 0
                        : displacement >= 0 && displacement % 64 == 0 && displacement / 64 < j, "rig hierarchy");
            }
            var original = reader.readSkeleton();
            var skeleton = new Rac1Skeleton(original.inverseBind(), original.parents(), original.restTranslations());
            int table = data.i32(0x1c);
            int lists = data.i32(table);
            require(lists >= 3 && lists <= 64, "attachment list count");
            data.range(table, 4 + lists * 4);
            for (int j = 0; j < 3; j++) {
                int at = data.i32(table + 4 + j * 4);
                data.range(at, 4);
                int count = data.u16(at);
                int targets = data.u16(at + 2);
                require(count > 0 && count <= joints && targets <= joints
                        && data.u8(data.relative(at, 4 + count + targets, 1)) == 0xff, "attachment list extent");
            }
            var jointLists = reader.readJointLists().subList(0, 3);
            int[] endpoints = new int[3];
            for (int j = 0; j < 3; j++) {
                int last = -1;
                for (byte value : jointLists.get(j).chain()) {
                    int joint = Byte.toUnsignedInt(value);
                    require(joint < joints && skeleton.parents()[joint] == last, "attachment chain");
                    last = joint;
                }
                endpoints[j] = last;
            }
            int sequence = reader.sequenceOffset(2);
            data.range(sequence, MobySequenceReader.SEQUENCE_HEADER_SIZE);
            var keys = reader.readSequence(sequence);
            require(keys.times().length > 0 && keys.sourceTiming().sampledSourceKeys()[0] == 0,
                    "closed sequence key zero");
            Rac1Animation closed = firstPose(keys, joints);
            var hull = reader.readMesh();
            require(hull.vertexCount() > 0 && hull.triangleCount() > 0, "flight hull triangles");
            // MobyClassReader already includes class scale. Remove it here so Actor.scale is the
            // sole scale and the original inverse binds and translations share the mesh basis.
            float[] positions = hull.positions();
            for (int i = 0; i < positions.length; i++) positions[i] /= scale;
            var mesh = new Rac1SkinnedMesh(positions, hull.normals(), hull.uvs(), hull.indices(),
                    hull.materials(), hull.joints(), hull.weights());
            var rig = new Rig(id, scale, mesh, texture, skeleton, closed, jointLists);
            return new FlightRig(rig, skeleton, closed, endpoints[0], endpoints[1], endpoints[2]);
        } catch (AssetFormatException | IndexOutOfBoundsException | IllegalArgumentException ex) {
            throw new IOException("Invalid transition rig " + id, ex);
        }
    }

    private static Rac1Animation firstPose(MobySequenceReader.Keys keys, int joints) {
        int translations = firstKeyChannels(keys.translationKeys());
        int scales = firstKeyChannels(keys.scaleKeys());
        return new Rac1Animation("flight_closed", new float[] {0}, false,
                Arrays.copyOf(keys.rotations(), joints * 4), new int[translations],
                Arrays.copyOf(keys.translationJoints(), translations),
                Arrays.copyOf(keys.translationValues(), translations * 3), new int[scales],
                Arrays.copyOf(keys.scaleJoints(), scales), Arrays.copyOf(keys.scaleValues(), scales * 3),
                Arrays.copyOf(keys.scaleInherited(), scales));
    }

    private static int firstKeyChannels(int[] keys) {
        int count = 0;
        while (count < keys.length && keys[count] == 0) count++;
        return count;
    }

    Pose overlay(ActorKey next) {
        float[] rotations = closed.rotations().clone();
        for (int i = 0; i < 4; i++) {
            var q = next.quaternions().get(i);
            rotations[i * 4] = q.x();
            rotations[i * 4 + 1] = q.y();
            rotations[i * 4 + 2] = q.z();
            rotations[i * 4 + 3] = q.w();
        }
        // Both retail frame buffers address the same class-local key. The next-key write wins.
        var overlaid = new Rac1Animation(closed.name(), closed.times(), false, rotations,
                closed.translationKeys(), closed.translationJoints(), closed.translationValues(), closed.scaleKeys(),
                closed.scaleJoints(), closed.scaleValues(), closed.scaleInherited());
        float[] matrices = Rac1AnimationEvaluator.evaluate(skeleton, overlaid, 0, 1);
        float[] chain = Rac1AnimationEvaluator.evaluateChain(skeleton, overlaid, 0);
        return new Pose(matrices, chain);
    }

    Actor sample(Pose pose, Vec3 first, Vec3 second, float firstShotScale, float shotScale) {
        // The native update records the trail pair before writing the new scale on each half-step.
        float firstScale = publicRig.classScale() * firstShotScale;
        float scale = publicRig.classScale() * shotScale;
        return new Actor(second, scale, pose.matrices, socket(pose.chain, canopy, second, scale),
                new TrailPair(origin(pose.chain, engine1, first, firstScale),
                        origin(pose.chain, engine2, first, firstScale)),
                new TrailPair(origin(pose.chain, engine1, second, scale), origin(pose.chain, engine2, second, scale)));
    }

    private static Transform socket(float[] chain, int joint, Vec3 position, float scale) {
        int at = joint * 16;
        // The native attachment adds the scaled joint translation but keeps the joint's axes.
        // Canopy table vertices are already in attachment-local scene units.
        return new Transform(origin(chain, joint, position, scale), xyz(chain, at),
                xyz(chain, at + 4), xyz(chain, at + 8));
    }

    private static Vec3 origin(float[] chain, int joint, Vec3 position, float scale) {
        return xyz(chain, joint * 16 + 12).multiply(scale).add(position);
    }

    private static Vec3 xyz(float[] matrix, int at) {
        return new Vec3(matrix[at], matrix[at + 1], matrix[at + 2]);
    }

    record Pose(float[] matrices, float[] chain) {}
}
