package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.List;

/** Source-layout guard for the Novalis Gold Bolt and Ratchet sequence 130, on both retail revisions. */
public final class Rac1GoldBoltCue {
    public static final int RATE = 48_000;
    public static final int WINDOW_TICKS = 133;

    private static final int LEVEL = 1;
    private static final int GOLD_CLASS = 1134;
    private static final int HERO_SEQUENCE = 130;
    private static final int OPENING = 269;
    private static final int FIRST_GRAIN = 555;
    static final int OPENING_GAIN = 2048;
    private static final int[] GRAIN_TYPES = {
        1, 30, 21, 27, 1, 33, 34, 22, 27, 1, 27, 1, 27, 1, 27, 1, 30, 28, 21, 1, 29, 33, 34, 22, 1
    };
    private static final int[] GRAIN_DELAYS = {
        0, 560, 0, 0, 0, 0, 20, 0, 0, 0, 0, 35, 0, 35, 0, 35, 20, 0, 0, 15, 0, 0, 0, 0, 0
    };

    enum Wave {
        A(720, "b713e17498cc0538"), B(94, "5dbed6ca2285690f"), C(238, "a222ee9cb7b51cb2"),
        D(428, "d3d5e7921da59533"), HERO_30(166, "eaa1cf4f0315f5bf"), HERO_42(42, "99fd0e0ef8cbe558");

        final int frames;
        final String pcmSignature;
        Wave(int frames, String pcmSignature) {
            this.frames = frames;
            this.pcmSignature = pcmSignature;
        }
    }

    record Tone(Wave wave, int volume, int center, int fine, int bendRange, int adsr1, int adsr2) {}
    record Hero(int slot, int time16, int cue, int grain, int cueVolume, int far, int gain,
                int bendMin, int bendMax, Tone tone) {
        int tick() {
            // Sequence130: eight nominal 60 Hz updates per key, with 1/16-key subframes.
            return time16 * 2;
        }
    }

    static final List<Tone> OPENING_TONES = List.of(
            new Tone(Wave.A, 75, -81, 124, 0, 0xaeff, 0x9fc0),
            new Tone(Wave.B, 30, -73, 124, 1, 0x00ff, 0x4ec0),
            new Tone(Wave.C, 65, -74, 124, 1, 0xa5ff, 0xca80),
            new Tone(Wave.C, 65, -73, 124, 1, 0xa5ff, 0xca80),
            new Tone(Wave.C, 65, -72, 124, 1, 0xa5ff, 0xca80),
            new Tone(Wave.C, 65, -71, 124, 1, 0xa5ff, 0xca80),
            new Tone(Wave.A, 127, -80, 124, 6, 0x800f, 0xccc0),
            new Tone(Wave.D, 127, -80, 124, 0, 0x80ff, 0x9fc0));

    static final List<Hero> HERO = List.of(
            new Hero(26, 140, 42, 241, 127, 64, 716, -127, 127,
                    new Tone(Wave.B, 127, 77, 6, 127, 0x1eff, 0xdfcc)),
            new Hero(30, 152, 44, 243, 127, 64, 716, -254, 254,
                    new Tone(Wave.HERO_30, 127, 72, 0, 127, 0x1eff, 0xdfcc)),
            new Hero(63, 264, 64, 297, 127, 90, 1126, 0, 0,
                    new Tone(Wave.C, 127, -80, 124, 2, 0x80ff, 0xcbc0)),
            new Hero(42, 348, 53, 257, 127, 64, 2027, -254, 635,
                    new Tone(Wave.HERO_42, 127, 77, 6, 127, 0x1eff, 0xdfcc)),
            new Hero(49, 432, 58, 267, 100, 64, 921, 0, 0,
                    new Tone(Wave.B, 110, -84, 124, 0, 0x80ff, 0x9fd0)));

    private final EnumMap<Wave, short[]> waves;

    private Rac1GoldBoltCue(EnumMap<Wave, short[]> waves) {
        this.waves = waves;
    }

    public static Rac1GoldBoltCue read(Rac1MediaLease lease) throws IOException, DiscFormatException, WadFormatException {
        lease.checkValid();
        var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(LEVEL));
        var level = Rac1LevelData.read(lease, header);
        byte[] index = lease.readBytes(level.base() + level.coreIndexOffset(), level.coreIndexSize());
        var assets = Rac1LevelAssets.loadCore(lease, LEVEL, level, index);
        var core = assets.coreIndex();
        var gold = core.mobyClass(GOLD_CLASS);
        var hero = core.mobyClass(0);
        int[] sequences = core.ratchetSequences();
        require(gold != null && hero != null && sequences.length > HERO_SEQUENCE, "class table");
        verifyHeroKeys(assets.classBlob(sequences[HERO_SEQUENCE]));

        byte[] goldClass = assets.classBlob(gold.offset());
        byte[] heroClass = assets.classBlob(hero.offset());
        verifyDefinition(Rac1SoundMap.resolve(index, goldClass, GOLD_CLASS, 0),
                OPENING, 64, OPENING_GAIN, OPENING_GAIN, 0, 0, 0);
        for (Hero key : HERO) {
            verifyDefinition(Rac1SoundMap.resolve(index, heroClass, 0, key.slot),
                    key.cue, key.far, key.gain, 0, key.bendMin, key.bendMax, 2);
        }
        var cue = readBank(new Rac1SoundBank(level.soundBank(lease)));
        lease.checkValid();
        return cue;
    }

    static void verifyHeroKeys(byte[] sequence) throws IOException {
        SoundBytes.range(0, 28, sequence.length);
        var data = SoundBytes.view(sequence);
        int keys = u8(data, 16);
        require(keys == 43 && u8(data, 17) == 255 && u8(data, 18) == HERO.size(), "hero sequence 130 header");
        int firstTrigger = 28 + keys * 4;
        SoundBytes.range(firstTrigger, HERO.size() * 4L, sequence.length);
        for (int i = 0; i < HERO.size(); i++) {
            Hero key = HERO.get(i);
            require(data.getInt(firstTrigger + i * 4) == (key.time16 << 16 | key.slot), "hero sequence 130 key");
        }
        float override = data.getFloat(24);
        for (int key = 0; key < HERO.getLast().time16 / 16; key++) {
            float rate = override;
            if (rate == 0) {
                int frame = data.getInt(28 + key * 4);
                SoundBytes.range(frame, 4, sequence.length);
                rate = data.getFloat(frame);
            }
            require(rate == 0.125f, "hero sequence 130 rate");
        }
    }

    static Rac1GoldBoltCue readBank(Rac1SoundBank bank) throws IOException {
        var offsets = new EnumMap<Wave, Integer>(Wave.class);
        verifyCue(bank, OPENING, 127, FIRST_GRAIN, GRAIN_TYPES.length);
        int tone = 0;
        for (int i = 0; i < GRAIN_TYPES.length; i++) {
            var row = bank.grainRow(FIRST_GRAIN + i);
            int opcode = GRAIN_TYPES[i];
            require(row.getInt(0) == opcode && row.getInt(4) == GRAIN_DELAYS[i], "opening grain " + i);
            if (opcode == 1) {
                verifyTone(row, OPENING_TONES.get(tone++), 0, offsets);
            } else {
                switch (i) {
                    case 1 -> verifyParams(row, 0, 24);
                    case 3, 8, 10, 12, 14 -> verifyParams(row, 70, 0);
                    case 6, 22 -> verifyParams(row, 0, 2);
                    case 16 -> verifyParams(row, 0, 10);
                    case 17 -> verifyParams(row, -127, 0);
                    case 20 -> verifyParams(row, 25, 0);
                    default -> verifyParams(row, 0, 0);
                }
            }
        }
        for (Hero key : HERO) {
            boolean bendGrain = key.slot == 63;
            verifyCue(bank, key.cue, key.cueVolume, key.grain, bendGrain ? 2 : 1);
            if (bendGrain) {
                var bend = bank.grainRow(key.grain);
                require(bend.getInt(0) == 27 && bend.getInt(4) == 0, "hero slot 63 pitch grain");
                verifyParams(bend, 100, 0);
            }
            var row = bank.grainRow(key.grain + (bendGrain ? 1 : 0));
            require(row.getInt(0) == 1 && row.getInt(4) == 0, "hero slot " + key.slot + " tone");
            verifyTone(row, key.tone, 100, offsets);
        }

        var waves = new EnumMap<Wave, short[]>(Wave.class);
        for (var entry : offsets.entrySet()) {
            Wave wave = entry.getKey();
            var decoded = bank.goldWave(entry.getValue(), wave.frames);
            byte[] pcm = decoded.pcm();
            require(SoundBytes.hash(pcm).startsWith(wave.pcmSignature), "wave " + wave + " identity");
            short[] samples = new short[decoded.samples()];
            SoundBytes.view(pcm).asShortBuffer().get(samples);
            waves.put(wave, samples);
        }
        return new Rac1GoldBoltCue(waves);
    }

    public byte[] mix(long seed) throws IOException {
        return Rac1GoldBoltMix.render(waves, seed).pcm();
    }

    Rac1GoldBoltMix.Result inspectMix(long seed) throws IOException {
        return Rac1GoldBoltMix.render(waves, seed);
    }

    private static void verifyDefinition(Rac1SoundMap.Definition def, int cue, int far,
            int nearGain, int farGain, int bendMin, int bendMax, int flags) throws IOException {
        var data = SoundBytes.view(def.metadata());
        require(def.cue() == cue && data.getFloat(0) == 0 && data.getFloat(4) == far
                && data.getInt(8) == farGain && data.getInt(12) == nearGain && data.getInt(16) == bendMin
                && data.getInt(20) == bendMax && u8(data, 24) == 0 && u8(data, 25) == flags, "class sound " + cue);
    }

    private static void verifyCue(Rac1SoundBank bank, int cue, int volume, int grain, int count) throws IOException {
        var header = bank.cueHeader(cue);
        require(u8(header, 0) == volume && u8(header, 1) == 0 && header.getShort(2) == 0
                && u8(header, 4) == count && u8(header, 5) == 0 && header.getShort(6) == 0
                && header.getInt(8) == grain * 40, "cue " + cue);
    }

    private static void verifyParams(ByteBuffer row, int first, int second) throws IOException {
        require(row.getShort(8) == first && row.getShort(10) == second && row.getInt(12) == 0, "control parameters");
    }

    private static void verifyTone(ByteBuffer row, Tone tone, int priority, EnumMap<Wave, Integer> offsets)
            throws IOException {
        require(u8(row, 8) == priority && u8(row, 9) == tone.volume && row.get(10) == tone.center
                && u8(row, 11) == tone.fine && row.getShort(12) == 0
                && u8(row, 16) == tone.bendRange && u8(row, 17) == tone.bendRange
                && Short.toUnsignedInt(row.getShort(18)) == tone.adsr1
                && Short.toUnsignedInt(row.getShort(20)) == tone.adsr2 && row.getShort(22) == 1, "tone metadata");
        int start = row.getInt(24);
        var known = offsets.get(tone.wave);
        require(known == null ? !offsets.containsValue(start) : known == start, "tone region identity");
        offsets.put(tone.wave, start);
    }

    private static int u8(ByteBuffer data, int index) {
        return Byte.toUnsignedInt(data.get(index));
    }

    private static void require(boolean valid, String field) throws IOException {
        if (!valid) throw new IOException("Unsupported Novalis Gold Bolt " + field);
    }
}
