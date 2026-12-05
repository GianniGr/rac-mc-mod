package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobySequenceReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Parses one size-pinned chunk without following pointers outside their owning table. */
final class StorySceneChunkReader {
    private static final int CAMERA_BYTES = 32;
    private final byte[] raw;
    private final ByteBuffer in;

    StorySceneChunkReader(byte[] raw) {
        this.raw = raw;
        this.in = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
    }

    Chunk read(StorySceneDescriptor descriptor, int index, List<Rig> rigs) throws IOException {
        int ticks = Math.min(descriptor.stride(), descriptor.endTick() - index * descriptor.stride());
        int headerEnd = 20 + 4 * rigs.size();
        range(0, headerEnd, raw.length);
        require(in.getShort(0) == descriptor.endTick() && u16(12) == rigs.size(), "chunk header");
        int audioTick = in.getShort(8);
        require(audioTick >= -descriptor.ticksPerSecond() && audioTick < descriptor.endTick(), "speech start");
        int camera = in.getInt(16);
        int subtitle = in.getInt(4);
        require(subtitle >= 0, "subtitle pointer");
        int actorsEnd = subtitle < 0x400 ? raw.length : subtitle;
        require(actorsEnd <= raw.length && camera >= headerEnd, "table bounds");
        var cameras = new ArrayList<Camera>(ticks + 1);
        int firstActor = rigs.isEmpty() ? actorsEnd : in.getInt(20);
        require(firstActor <= actorsEnd, "first actor pointer");
        range(camera, (ticks + 1) * CAMERA_BYTES, firstActor);
        for (int i = 0; i <= ticks; i++) cameras.add(camera(camera + i * CAMERA_BYTES));
        var tracks = new ArrayList<Track>(rigs.size());
        int minimum = camera + (ticks + 1) * CAMERA_BYTES;
        for (int slot = 0; slot < rigs.size(); slot++) {
            int actor = in.getInt(20 + 4 * slot);
            int limit = slot + 1 == rigs.size() ? actorsEnd : in.getInt(24 + 4 * slot);
            require(actor >= minimum && limit <= actorsEnd, "actor pointers");
            tracks.add(track(actor, limit, ticks, descriptor.ticksPerSecond(), rigs.get(slot)));
            minimum = limit;
        }
        return new Chunk(List.copyOf(cameras), List.copyOf(tracks),
                subtitle < 0x400 ? List.of() : subtitles(subtitle, descriptor.endTick()), audioTick);
    }

    private Camera camera(int at) throws IOException {
        Vector eye = vector(at);
        int cut = in.getInt(at + 12);
        Vector angles = vector(at + 16);
        float tangent = in.getFloat(at + 28);
        require((cut == 0 || cut == 1) && Float.isFinite(tangent) && tangent > 0, "camera cut or FOV");

        // Local -Z forward and +Y up, transformed by Rz * Ry * Rx.
        double sx = Math.sin(angles.x()), cx = Math.cos(angles.x());
        double sy = Math.sin(angles.y()), cy = Math.cos(angles.y());
        double sz = Math.sin(angles.z()), cz = Math.cos(angles.z());
        Vector forward = new Vector((float) (-cz * sy * cx - sz * sx),
                (float) (-sz * sy * cx + cz * sx), (float) (-cy * cx));
        Vector up = new Vector((float) (cz * sy * sx - sz * cx),
                (float) (sz * sy * sx + cz * cx), (float) (cy * sx));
        return new Camera(eye, forward, up, tangent, cut != 0);
    }

    private Track track(int at, int limit, int ticks, int hz, Rig rig) throws IOException {
        int sequenceHeader = MobySequenceReader.SEQUENCE_HEADER_SIZE;
        range(at, 16 + sequenceHeader, limit);
        require(in.getInt(at) == rig.classId(), "actor class");
        int sequence = at + 16;
        int positions = in.getInt(at + 12);
        int keys = Byte.toUnsignedInt(raw[sequence + 16]);
        require(keys >= (ticks - 1) / 2 + 2 && Byte.toUnsignedInt(raw[sequence + 18]) == 255, "actor keys");
        range(positions, keys * 16, limit);
        int frames = sequence + sequenceHeader;
        range(frames, keys * 4, positions);
        var track = new ArrayList<Vector>(keys);
        int minimumFrame = frames + keys * 4 - sequence;
        int frameBytes = MobySequenceReader.FRAME_HEADER_SIZE;
        for (int key = 0; key < keys; key++) {
            int relative = in.getInt(frames + key * 4);
            require(relative >= minimumFrame && relative <= positions - sequence - frameBytes, "frame pointer");
            int frame = sequence + relative;
            range(frame, frameBytes + 16 * u16(frame + 6), positions);
            int position = positions + key * 16;
            require(in.getFloat(position + 12) == 0, "actor position W");
            track.add(vector(position));
        }
        try {
            int joints = rig.skeleton().jointCount();
            var decoded = MobySequenceReader.read(Arrays.copyOfRange(raw, sequence, positions), 0, joints);
            int[] sampled = decoded.sourceTiming().sampledSourceKeys();
            require(sampled.length >= keys, "missing authored keys");
            float[] times = new float[keys];
            for (int key = 0; key < keys; key++) {
                require(sampled[key] == key, "reordered authored key");
                times[key] = 2f * key / hz;
            }
            int translations = authored(decoded.translationKeys(), keys);
            int scales = authored(decoded.scaleKeys(), keys);
            var animation = new Rac1Animation("story", times, false,
                    Arrays.copyOf(decoded.rotations(), keys * joints * 4),
                    Arrays.copyOf(decoded.translationKeys(), translations),
                    Arrays.copyOf(decoded.translationJoints(), translations),
                    Arrays.copyOf(decoded.translationValues(), translations * 3),
                    Arrays.copyOf(decoded.scaleKeys(), scales), Arrays.copyOf(decoded.scaleJoints(), scales),
                    Arrays.copyOf(decoded.scaleValues(), scales * 3), Arrays.copyOf(decoded.scaleInherited(), scales));
            return new Track(rig, List.copyOf(track), animation);
        } catch (AssetFormatException | IllegalArgumentException failure) {
            throw new IOException("Invalid story scene actor sequence", failure);
        }
    }

    private List<Subtitle> subtitles(int table, int endTick) throws IOException {
        int cursor = table;
        int rows = 0;
        for (;;) {
            range(cursor, 16, raw.length);
            if (in.getShort(cursor) == -1) break;
            require(++rows <= 256, "subtitle count");
            cursor += 16;
        }
        require(in.getShort(cursor + 2) == -1, "subtitle terminator");
        int textStart = cursor + 16;
        var subtitles = new ArrayList<Subtitle>(rows);
        for (int at = table; at < cursor; at += 16) {
            int start = in.getShort(at), end = in.getShort(at + 2);
            require(start >= 0 && end >= start && end < endTick, "subtitle ticks");
            var text = new ArrayList<String>(5);
            for (int language = 0; language < 5; language++) {
                int begin = table + in.getShort(at + 4 + language * 2);
                require(begin >= textStart && begin < raw.length, "subtitle text pointer");
                int finish = begin;
                while (finish < raw.length && finish - begin < 2048 && raw[finish] != 0) finish++;
                require(finish < raw.length && raw[finish] == 0, "subtitle text termination");
                text.add(new String(raw, begin, finish - begin, StandardCharsets.ISO_8859_1));
            }
            subtitles.add(new Subtitle(start, end, List.copyOf(text)));
        }
        return List.copyOf(subtitles);
    }

    private int u16(int at) { return Short.toUnsignedInt(in.getShort(at)); }

    private Vector vector(int at) throws IOException {
        float x = in.getFloat(at), y = in.getFloat(at + 4), z = in.getFloat(at + 8);
        require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "nonfinite vector");
        return new Vector(x, y, z);
    }

    private static int authored(int[] channelKeys, int count) {
        int end = 0;
        while (end < channelKeys.length && channelKeys[end] < count) end++;
        return end;
    }

    static void range(int at, int bytes, int limit) throws IOException {
        require(at >= 0 && bytes >= 0 && bytes <= limit && at <= limit - bytes, "table extent");
    }

    static void require(boolean valid, String context) throws IOException {
        if (!valid) throw new IOException("Invalid story scene " + context);
    }
}
