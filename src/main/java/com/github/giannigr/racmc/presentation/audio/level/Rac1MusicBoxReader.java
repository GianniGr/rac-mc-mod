package com.github.giannigr.racmc.presentation.audio.level;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded client-side view of RaC1 class-6 sound rows and their authored PVARs.
 * Layout: ReRAC ae1e3432, rc-formats sound_bank.rs and rc-game audio/music.rs.
 */
final class Rac1MusicBoxReader {
    private static final int SOUND_DIRECTORY = 0x0c;
    private static final int PVAR_TABLE = 0x54;
    private static final int PVAR_DATA = 0x58;
    private static final int SOUND_HEADER_BYTES = 0x10;
    private static final int SOUND_ROW_BYTES = 0x90;
    private static final int PVAR_ENTRY_BYTES = 8;
    private static final int MUSIC_PVAR_BYTES = 16;
    private static final int MUSIC_CLASS = 6;

    record Parameters(int trackA, int trackB, int initialArm, int stingerA, int stingerB) {}

    record Volume(Vec3 center, Vec3 inverseX, Vec3 inverseY, Vec3 inverseZ) {}

    final class Row {
        private final int index;
        private final int at;

        private Row(int index) {
            this.index = index;
            at = rowOffset(index);
        }

        int index() {
            return index;
        }

        int pvarIndex() {
            return sounds.getInt(at + 8);
        }

        Parameters parameters() throws IOException {
            // Sound rows index the shared table directly; no Moby needs to refer to this PVAR.
            long entry = (long) pvarIndex() * PVAR_ENTRY_BYTES;
            require(fits(table, entry, PVAR_ENTRY_BYTES), "PVAR index");
            int offset = table.getInt((int) entry);
            int length = table.getInt((int) entry + Integer.BYTES);
            require(length == MUSIC_PVAR_BYTES && fits(data, offset, length), "PVAR extent");
            return new Parameters(data.getInt(offset), data.getInt(offset + 4), data.getInt(offset + 8),
                    data.getShort(offset + 12), data.getShort(offset + 14));
        }

        Volume volume() throws IOException {
            var center = vector(sounds, at + 0x40, Float.BYTES);
            // The file stores three rows. Each projection takes one column of those rows.
            var x = vector(sounds, at + 0x50, 16);
            var y = vector(sounds, at + 0x54, 16);
            var z = vector(sounds, at + 0x58, 16);
            require(x.dot(y.cross(z)) != 0, "singular volume");
            return new Volume(center, x, y, z);
        }
    }

    private final ByteBuffer sounds;
    private final ByteBuffer table;
    private final ByteBuffer data;
    private final int rowCount;

    private Rac1MusicBoxReader(ByteBuffer sounds, ByteBuffer table, ByteBuffer data, int rowCount) {
        this.sounds = sounds;
        this.table = table;
        this.data = data;
        this.rowCount = rowCount;
    }

    static Rac1MusicBoxReader read(ByteBuffer gameplay) throws IOException {
        var view = gameplay.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        var sounds = section(view, SOUND_DIRECTORY);
        var table = section(view, PVAR_TABLE);
        var data = section(view, PVAR_DATA);
        int soundStart = view.getInt(SOUND_DIRECTORY);
        int tableStart = view.getInt(PVAR_TABLE);
        int dataStart = view.getInt(PVAR_DATA);
        require(soundStart != tableStart && soundStart != dataStart && tableStart != dataStart,
                "overlapping source sections");
        require(sounds.limit() >= SOUND_HEADER_BYTES, "sound header extent");
        int count = sounds.getInt(0);
        require(count >= 0 && fits(sounds, SOUND_HEADER_BYTES, (long) count * SOUND_ROW_BYTES), "sound row extent");
        return new Rac1MusicBoxReader(sounds, table, data, count);
    }

    int rowCount() {
        return rowCount;
    }

    int soundClass(int row) {
        return sounds.getShort(rowOffset(row));
    }

    List<Row> musicRows() {
        var rows = new ArrayList<Row>();
        for (int row = 0; row < rowCount; row++) {
            if (soundClass(row) == MUSIC_CLASS) rows.add(new Row(row));
        }
        return List.copyOf(rows);
    }

    private int rowOffset(int row) {
        return SOUND_HEADER_BYTES + Objects.checkIndex(row, rowCount) * SOUND_ROW_BYTES;
    }

    static Vec3 vector(ByteBuffer bytes, int start, int stride) throws IOException {
        float x = bytes.getFloat(start), y = bytes.getFloat(start + stride), z = bytes.getFloat(start + 2 * stride);
        require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "non-finite sound vector");
        return new Vec3(x, y, z);
    }

    static ByteBuffer section(ByteBuffer gameplay, int field) throws IOException {
        require(gameplay.limit() >= 0x94, "gameplay header");
        int start = gameplay.getInt(field);
        require(start >= 0x94 && start < gameplay.limit(), "gameplay section offset");
        int end = gameplay.limit();
        for (int at = 0; at <= 0x8c; at += Integer.BYTES) {
            int pointer = gameplay.getInt(at);
            if (pointer > start && pointer < end) end = pointer;
        }
        return gameplay.slice(start, end - start).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static boolean fits(ByteBuffer bytes, long at, long length) {
        return at >= 0 && length >= 0 && at <= bytes.limit() - length;
    }

    private static void require(boolean valid, String field) throws IOException {
        if (!valid) throw new IOException("Unexpected RaC1 audio " + field);
    }
}
