package com.github.giannigr.racmc.games.rac1.audio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Positional one-shot previews of the eight entry branches of level 01 cue 21. */
public record NovalisAmbienceCalls(int initialDelay, int randomDelay, List<Rac1AudioCatalog.Clip> calls) {
    public NovalisAmbienceCalls {
        calls = List.copyOf(calls);
    }

    // Both editions: first tone in the selected marker, and its volume-register setup, if used.
    private static final int CUE = 21;
    private static final int[] MARKERS = {3, 14, 30, 41, 65, 76, 86, 97};
    private static final int[] TONES = {8, 18, 32, 47, 70, 81, 88, 102};
    private static final int[] VOLUMES = {6, -1, 31, -1, 67, 78, 87, 99};

    public static NovalisAmbienceCalls read(Rac1SoundBank bank, byte[] definition) throws IOException {
        var cue = bank.cueHeader(CUE);
        int offset = cue.getInt(8);
        require(offset >= 0 && offset % 40 == 0 && Byte.toUnsignedInt(cue.get(4)) == 108);
        int first = offset / 40;
        var delay = bank.grainRow(first + 1);
        var choice = bank.grainRow(first + 2);
        require(delay.getInt(0) == 26 && delay.getInt(4) == 1800 && delay.getInt(8) == 2400
                && choice.getInt(0) == 37 && choice.getShort(8) == 1 && choice.getShort(10) == 8);
        String bankHash = bank.digest();
        var calls = new ArrayList<Rac1AudioCatalog.Clip>(TONES.length);
        for (int i = 0; i < TONES.length; i++) {
            var marker = bank.grainRow(first + MARKERS[i]);
            require(marker.getInt(0) == 35 && marker.getShort(8) == i + 1);
            var tone = bank.toneAt(CUE, TONES[i]);
            var gain = tone.rawGrain();
            if (VOLUMES[i] >= 0) {
                var setting = bank.grainRow(first + VOLUMES[i]);
                int op = setting.getInt(0);
                int low = setting.getShort(10);
                int high = op == 31 ? setting.getShort(12) : low;
                require(gain[9] == -4 && (op == 30 || op == 31) && setting.getShort(8) == 3
                        && low >= 0 && high >= low && high <= 127);
                // Preserve representative gain without copying the PS2 register and envelope program.
                gain[9] = (byte) ((low + high) / 2);
            } else {
                require(gain[9] > 0);
            }
            var wave = tone.decoded();
            calls.add(new Rac1AudioCatalog.Clip(wave.pcm(), tone.sampleRate(), definition, tone.rawCue(),
                    gain, bankHash, tone.adpcmHash(), CUE, -1, wave.loopEnd(), false));
        }
        return new NovalisAmbienceCalls(delay.getInt(4), delay.getInt(8), calls);
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Unexpected Novalis cue 21 layout");
    }
}
