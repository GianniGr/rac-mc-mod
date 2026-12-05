package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.games.rac1.audio.NovalisAmbienceCalls;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Level 01's authored positional sound volumes. Music, reverb, and the underwater loop are separate. */
final class NovalisDryAmbience {
    private static final int SOUND_ROWS = 49;
    private static final int SOUND_STRIDE = 0x90;
    private static final int DEFINITION_STRIDE = 32;

    record Emitter(int row, Vec3 point, double range, NovalisAmbienceCalls program) {
        boolean admits(Vec3 listener, boolean playing) {
            double radius = range + (playing ? NovalisLevel.BLOCKS_PER_SOURCE_UNIT : 0);
            return point.distanceToSqr(listener) < radius * radius;
        }
    }

    private NovalisDryAmbience() {}

    static List<Emitter> read(Rac1MediaLease lease, Rac1LevelData level, long extent, ByteBuffer gameplay)
            throws IOException, DiscFormatException {
        int indexStart = level.coreIndexOffset(), indexSize = level.coreIndexSize();
        require(indexSize == 48_656 || indexSize == 48_736);
        require(fits(extent, indexStart, indexSize));
        var index = ByteBuffer.wrap(lease.readBytes(level.base() + indexStart, indexSize)).order(ByteOrder.LITTLE_ENDIAN);
        int remap = index.getInt(0x70);
        require(fits(index.limit(), remap, 8));
        int definitions = remap + index.getShort(remap);
        int definitionCount = index.getShort(remap + 2);
        int mapping = remap + index.getShort(remap + 4);
        int mapCount = index.getShort(remap + 6);
        require(definitionCount == 54 && mapCount == 22);
        require(fits(index.limit(), definitions, definitionCount * DEFINITION_STRIDE)
                && fits(index.limit(), mapping, mapCount * 4));

        ByteBuffer sounds = NovalisMusicMedia.section(gameplay, 0x0c);
        ByteBuffer pvars = NovalisMusicMedia.section(gameplay, 0x54);
        ByteBuffer pvarData = NovalisMusicMedia.section(gameplay, 0x58);
        require(fits(sounds.limit(), 0, 0x10 + SOUND_ROWS * SOUND_STRIDE) && sounds.getInt(0) == SOUND_ROWS);
        var emitters = new ArrayList<Emitter>();
        NovalisAmbienceCalls program = null;
        for (int row = 0; row < SOUND_ROWS; row++) {
            int at = 0x10 + row * SOUND_STRIDE;
            if (sounds.getShort(at) != 0) continue;
            int entry = sounds.getInt(at + 8);
            require(fits(pvars.limit(), entry * 8L, 8));
            int offset = pvars.getInt(entry * 8), size = pvars.getInt(entry * 8 + 4);
            require(size >= 20 && fits(pvarData.limit(), offset, size));
            int definition = pvarData.getInt(offset);
            if (definition < 21 || definition >= definitionCount) continue;
            int def = definitions + definition * DEFINITION_STRIDE;
            int map = index.getShort(def + 26);
            require(map >= 0 && map < mapCount);
            int cue = Short.toUnsignedInt(index.getShort(mapping + map * 4));
            if (cue != 21) continue;
            require(index.get(def + 24) == 0 && index.getFloat(def) == 0 && index.getInt(def + 8) == 0
                    && index.getInt(def + 12) == 2048 && pvarData.getInt(offset + 4) == 0
                    && pvarData.getInt(offset + 8) == 0);

            var source = NovalisMusicMedia.vector(sounds, at + 0x40, 4);
            float radius = sounds.getFloat(at + 12);
            require(radius > 0 && radius <= 128 && radius == index.getFloat(def + 4));
            if (program == null) {
                byte[] metadata = new byte[DEFINITION_STRIDE];
                index.get(def, metadata, 0, 28);
                program = NovalisAmbienceCalls.read(new Rac1SoundBank(level.soundBank(lease)), metadata);
            }
            emitters.add(new Emitter(row, NovalisLevel.sourceToWorld(source.x, source.y, source.z),
                    radius * NovalisLevel.BLOCKS_PER_SOURCE_UNIT, program));
        }
        require(emitters.size() == 13);
        return List.copyOf(emitters);
    }

    private static boolean fits(long limit, long at, int bytes) {
        return at >= 0 && bytes >= 0 && at <= limit - bytes;
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Unexpected Novalis local ambience layout");
    }
}
