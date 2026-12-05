package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.APPROACH;
import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CHUNK_TICKS;
import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.require;

import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Actor;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.ActorKey;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Camera;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Chunk;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Cue;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Quad;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Quaternion;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Scenery;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Transform;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Variant;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec3;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.Data;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Source-tick scene directories and recorded camera/position/rotation tracks. */
final class FlightTracks {
    private static final int DIRECTORY_BYTES = 0x800;
    private static final int MAX_CHUNKS = 3;
    private static final int CAMERA_BYTES = 0x20;
    private static final int FRAME_TABLE = 0x1c;
    private static final int FRAME_HEADER = 0x10;
    private static final int FADE_TICKS = 56;
    private static final float SKY_TAN = .63f;

    // Retail flight setup: sky translation direction by variant, then per-shell rotations/scale.
    private static final List<Vec3> SKY_DRIFT = List.of(new Vec3(.6f, .15f, 0), new Vec3(1, 1, 0),
            new Vec3(.9f, -.4f, 0), new Vec3(-.3f, -.9f, 0), new Vec3(.4f, .4f, 0));
    private static final float[] SKY_Y = {0, 0, -.075f, .05f, .1f, -.15f};
    private static final float[] SKY_Z = {0, 0, -.15f, .125f, -.05f, .1f};
    private static final float[] SKY_SCALE = {1, 1, 1.25f, 1.5f, 1.75f, 2};
    private static final Vec3 PLANET_START = new Vec3(-370, -280, 280);
    private static final Vec3 PLANET_STEP = new Vec3(.3f, .5f, 0);

    private FlightTracks() {}

    static Variant decode(int id, Data scene, List<FlightRig> rigs, Cue cue, int rate) throws IOException {
        Data directory = scene.span(0, DIRECTORY_BYTES);
        Data payload = scene.slice(DIRECTORY_BYTES, scene.size());
        var chunks = new ArrayList<Chunk>(MAX_CHUNKS);
        int previousEnd = 0;
        int duration = 0;
        byte[] seam = null;
        for (int index = 0; index <= MAX_CHUNKS; index++) {
            int offset = directory.i32(index * 8);
            int length = directory.i32(index * 8 + 4);
            if (length == 0) break;
            require(index < MAX_CHUNKS && offset >= previousEnd
                    && length > 0 && length <= 64 * 1024, "chunk directory");
            byte[] raw = TransitionArchive.wad(payload.span(offset, length).copy(), 64 * 1024, -1);
            previousEnd = offset + length;
            Data data = new Data(raw);
            if (index == 0) duration = data.i16(0);
            int first = index * CHUNK_TICKS;
            require(duration > first && duration <= MAX_CHUNKS * CHUNK_TICKS && data.i16(0) == duration,
                    "chunk duration");
            int ticks = Math.min(CHUNK_TICKS, duration - first);
            int cameraAt = data.i32(0x10);
            require(cameraAt >= 0x18, "camera track offset");
            Data cameras = data.span(cameraAt, (ticks + 1) * CAMERA_BYTES);
            if (seam != null) {
                require(Arrays.equals(seam, cameras.span(0, CAMERA_BYTES).copy()), "camera chunk seam");
            }
            seam = cameras.span(ticks * CAMERA_BYTES, CAMERA_BYTES).copy();
            chunks.add(new Chunk(first, cameras(id, cameras, ticks + 1), keys(data, ticks)));
        }
        require(duration > 0 && chunks.size() == (duration + CHUNK_TICKS - 1) / CHUNK_TICKS,
                "chunk directory sentinel");
        int end = duration;
        var actors = rigs.stream().map(rig -> actors(rig, id, end, chunks)).toList();
        return new Variant(id, duration, chunks, cue, actors, scenery(id, duration, rate));
    }

    private static List<Camera> cameras(int id, Data data, int count) throws IOException {
        var results = new ArrayList<Camera>(count);
        float minimum = id == APPROACH ? SKY_TAN : .3f;
        for (int i = 0; i < count; i++) {
            int at = i * CAMERA_BYTES;
            Vec3 eye = data.vec3(at);
            Vec3 euler = data.vec3(at + 16);
            float stored = data.f32(at + 28);
            require(stored > 0 && stored <= 4, "camera horizontal half-tangent");
            float tangent = Math.max(stored, minimum);
            Transform basis = euler(eye, euler, 1);
            results.add(new Camera(eye, euler, basis.zAxis().multiply(-1), basis.yAxis(), stored, tangent,
                    Math.max(tangent, SKY_TAN), data.u8(at + 12) != 0));
        }
        return results;
    }

    static List<ActorKey> keys(Data chunk, int ticks) throws IOException {
        require(chunk.u16(0x0c) == 1, "flight actor count");
        int actor = chunk.i32(0x14);
        require(actor >= 0x18 && chunk.i32(actor) == 533, "authored flight actor class");
        int track = chunk.i32(chunk.relative(actor, 12, 4));
        int seq = chunk.relative(actor, 16, FRAME_TABLE);
        int count = chunk.u8(seq + 0x10);
        int needed = (ticks - 1) / 2 + 2;
        require(count >= needed && count <= Math.min(49, needed + 1)
                && chunk.u8(seq + 0x12) == 0xff, "streamed sequence key count/sentinel");
        require(track > seq, "position track offset");
        chunk.range(track, count * 16);
        int pointers = chunk.relative(seq, FRAME_TABLE, count * 4);
        int afterTable = pointers + count * 4;
        var keys = new ArrayList<ActorKey>(count);
        for (int key = 0; key < count; key++) {
            int positionAt = track + key * 16;
            require(chunk.f32(positionAt + 12) == 0, "position track fourth component");
            Vec3 position = chunk.vec3(positionAt);
            int frame = chunk.relative(seq, chunk.i32(pointers + key * 4), FRAME_HEADER);
            require(frame >= afterTable && frame < track, "streamed sequence frame offset");
            Data packet = chunk.slice(frame, track);
            require(packet.f32(0) == .5f, "streamed key rate");
            int packed = packet.u16(8);
            int scaleCount = packet.u16(10);
            int translationStart = packet.u16(12);
            int translationCount = packet.u16(14);
            int quadwords = packet.u16(6);
            require(packed == 38 * 8 && translationStart == packed + scaleCount * 8
                    && quadwords == (translationStart + translationCount * 8 + 15) / 16,
                    "streamed sequence payload");
            packet.range(FRAME_HEADER, quadwords * 16);
            var rotations = new ArrayList<Quaternion>(4);
            for (int joint = 0; joint < 4; joint++) {
                int at = FRAME_HEADER + joint * 8;
                var q = new Quaternion(packet.i16(at) / 32768f, packet.i16(at + 2) / 32768f,
                        packet.i16(at + 4) / 32768f, packet.i16(at + 6) / 32768f);
                float length = q.x() * q.x() + q.y() * q.y() + q.z() * q.z() + q.w() * q.w();
                require(length > .99f && length < 1.01f, "streamed quaternion norm");
                rotations.add(q);
            }
            keys.add(new ActorKey(position, rotations));
        }
        return keys;
    }

    private static List<Actor> actors(FlightRig rig, int id, int duration, List<Chunk> chunks) {
        var actors = new ArrayList<Actor>(duration);
        for (Chunk chunk : chunks) {
            FlightRig.Pose pose = null;
            for (int local = 0; local < chunk.cameras().size() - 1; local++) {
                int key = local / 2;
                ActorKey current = chunk.keys().get(key);
                ActorKey next = chunk.keys().get(key + 1);
                if ((local & 1) == 0) pose = rig.overlay(next);
                float phase = (local & 1) * .5f;
                Vec3 first = interpolate(current.position(), next.position(), phase);
                Vec3 second = interpolate(current.position(), next.position(), phase + .25f);
                int tick = chunk.startTick() + local;
                float scale = id == APPROACH ? approachScale(duration, tick) : 1;
                float firstScale = id == APPROACH ? approachScale(duration, tick - 1) : 1;
                actors.add(rig.sample(pose, first, second, firstScale, scale));
            }
        }
        return List.copyOf(actors);
    }

    private static Vec3 interpolate(Vec3 from, Vec3 to, float t) {
        return from.multiply(1 - t).add(to.multiply(t));
    }

    private static float approachScale(int duration, int tick) {
        return Math.min(1, (duration - tick) / (float) FADE_TICKS);
    }

    private static List<Scenery> scenery(int id, int duration, int rate) {
        boolean approach = id == APPROACH;
        Vec3 planet = PLANET_START;
        var scenery = new ArrayList<Scenery>(duration);
        for (int tick = 0; tick < duration; tick++) {
            float endWeight = approach ? (duration - tick) / (float) duration : 1;
            Vec3 drift = SKY_DRIFT.get(id).multiply((tick - rate * 2) * 20 * endWeight);
            var transforms = new ArrayList<Transform>(SKY_Y.length);
            for (int s = 0; s < SKY_Y.length; s++) {
                float turn = approach ? 3f : 0f;
                transforms.add(skyBasis(drift, SKY_Y[s], turn + SKY_Z[s], SKY_SCALE[s]));
            }
            Optional<Quad> quad = Optional.empty();
            if (approach) {
                planet = planet.add(PLANET_STEP.multiply(endWeight));
                quad = Optional.of(new Quad(planet.add(new Vec3(-80, 0, 80)), planet.add(new Vec3(80, 0, 80)),
                        planet.add(new Vec3(-80, 0, -80)), planet.add(new Vec3(80, 0, -80))));
            }
            float captionAlpha = approach ? Math.clamp((tick - 60) / 64f, 0, 1) : 0;
            float trailAlpha = Math.min(FADE_TICKS, approach ? duration - tick : FADE_TICKS) / 128f;
            scenery.add(new Scenery(transforms, quad, captionAlpha, trailAlpha));
        }
        return List.copyOf(scenery);
    }

    /** Column basis for Rz * Ry * Rx; retail camera looks along -Z with +Y up in that basis. */
    private static Transform euler(Vec3 origin, Vec3 euler, float scale) {
        float sx = (float) Math.sin(euler.x()), cx = (float) Math.cos(euler.x());
        float sy = (float) Math.sin(euler.y()), cy = (float) Math.cos(euler.y());
        float sz = (float) Math.sin(euler.z()), cz = (float) Math.cos(euler.z());
        var x = new Vec3(cz * cy, sz * cy, -sy);
        var y = new Vec3(cz * sy * sx - sz * cx, sz * sy * sx + cz * cx, cy * sx);
        var z = new Vec3(cz * sy * cx + sz * sx, sz * sy * cx - cz * sx, cy * cx);
        return new Transform(origin, x.multiply(scale), y.multiply(scale), z.multiply(scale));
    }

    /** The sky builder applies Z then Y (and has no X turn), unlike the camera key builder. */
    private static Transform skyBasis(Vec3 origin, float yAngle, float zAngle, float scale) {
        float sy = (float) Math.sin(yAngle), cy = (float) Math.cos(yAngle);
        float sz = (float) Math.sin(zAngle), cz = (float) Math.cos(zAngle);
        var x = new Vec3(cy * cz, sz, -sy * cz);
        var y = new Vec3(-cy * sz, cz, sy * sz);
        var z = new Vec3(sy, 0, cy);
        return new Transform(origin, x.multiply(scale), y.multiply(scale), z.multiply(scale));
    }
}
