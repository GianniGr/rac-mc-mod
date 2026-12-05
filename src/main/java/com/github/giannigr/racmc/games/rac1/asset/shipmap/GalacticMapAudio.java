package com.github.giannigr.racmc.games.rac1.asset.shipmap;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundMap;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

/** Novalis class 0x472's menu one-shots. Cue and grain IDs verify the remap, rather than select it. */
public record GalacticMapAudio(Map<Cue, Rac1AudioCatalog.Clip> clips) {
    public GalacticMapAudio {
        clips = Map.copyOf(clips);
    }

    public enum Cue {
        OPEN(3, 275, 585, 17248), CURSOR(1, 273, 583, 1708), BLAST_OFF(0, 272, 582, 2996);

        private final int slot;
        private final int bankCue;
        private final int grain;
        private final int samples;

        Cue(int slot, int bankCue, int grain, int samples) {
            this.slot = slot;
            this.bankCue = bankCue;
            this.grain = grain;
            this.samples = samples;
        }
    }

    static GalacticMapAudio read(Rac1MediaLease lease, Rac1LevelData container, Rac1LevelAssets level)
            throws IOException, DiscFormatException {
        var entry = level.coreIndex().mobyClass(GalacticMapImporter.FRAME_CLASS);
        if (entry == null) throw new IOException("Missing original Galactic Map sound class");
        byte[] moby = level.classBlob(entry.offset());
        var bank = new Rac1SoundBank(container.soundBank(lease));
        var clips = new EnumMap<Cue, Rac1AudioCatalog.Clip>(Cue.class);
        clips.put(Cue.OPEN, clip(level, moby, bank, Cue.OPEN));
        clips.put(Cue.CURSOR, clip(level, moby, bank, Cue.CURSOR));
        try {
            clips.put(Cue.BLAST_OFF, clip(level, moby, bank, Cue.BLAST_OFF));
        } catch (IOException unavailable) {
            // A missing confirmation cue must not take away the original browse presentation.
        }
        return new GalacticMapAudio(clips);
    }

    private static Rac1AudioCatalog.Clip clip(Rac1LevelAssets level, byte[] moby, Rac1SoundBank bank, Cue cue)
            throws IOException {
        // ReRAC menus.md §3 and OpenRAC pause_menu.c / sound.c: page events are class slots.
        var definition = Rac1SoundMap.resolve(level.coreIndex().bytes(), moby, GalacticMapImporter.FRAME_CLASS,
                cue.slot);
        if (definition.cue() != cue.bankCue) throw new IOException("Unexpected Galactic Map sound remap");
        var tone = bank.tone(definition.cue());
        var decoded = tone.decoded();
        byte[] pcm = decoded.pcm();
        if (tone.grain() != cue.grain || tone.sampleRate() != 22050 || tone.centerNote() != 72
                || tone.fine() != 0 || tone.toneFlags() != 0 || decoded.repeat()
                || decoded.loopStart() != -1 || pcm.length != 2 * cue.samples) {
            throw new IOException("Unexpected Galactic Map one-shot metadata");
        }
        return new Rac1AudioCatalog.Clip(pcm, tone.sampleRate(), definition.metadata(),
                tone.rawCue(), tone.rawGrain(), bank.digest(), tone.adpcmHash(), tone.cue(),
                decoded.loopStart(), decoded.loopEnd(), decoded.repeat());
    }
}
