package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

/** Novalis class-slot mapping and independently checked one-shots for the base Devastator. */
public final class Rac1DevastatorAudio {
    // R23 measured these normalized definitions, programs and ADPCM spans on both revisions.
    // Cue and grain indices are witnesses for Novalis only; lookup starts at the class definition.
    public enum Cue {
        LAUNCH("launch", 157, 0, 93, 333, 72, 0, 604,
                "526a38e143100b9cfd3635fdcc1ffbd46ab61a95b6fd9dd59f334ea4348191ef",
                "09b5cddad21b4bdbbce5faa0d9c5a9d8b284afe9a48f8d3c43a7f66403496588",
                "df9d3c69a4058506170c661469d3c282cb8494380383a7575043cb0c009d9f1a",
                "7e9deaeb8ecde03b98a5e00b04b4037256d49cd3153194634282e96273dee76f"),
        DRY("dry", 157, 1, 94, 334, 72, 0, 311,
                "854097bd239cf22677d1875fb1e28a6cdc1fb9c7ee574b3dea40ef1a2920d446",
                "e0dceba34359989c65b01735c233bbc158ada921355da734826d8b1e61a86129",
                "53be58e91b1b3ec5e0ade104ffd4dff9b2d589edda339c1663c23b77d9461677",
                "a27bd4d9d9cfbe3aa35b93be979e2e427b4404fc058e920f4e027f1886db1e35"),
        EQUIP_FIRST("equip_first", 157, 2, 95, 335, 77, 6, 364,
                "ae00a8b992126533b9e91c1789d1ed590f7eaa84c9bcb90f6ad34ca3a364a489",
                "cdd45fba68a0282ab452db70f753c6b2fe2dad06ca9a98ae708826cfbceae04c",
                "3632a9ac5ce0191b6c3fdf58048c710963867fa5290cd065eec8e0559e26a3ac",
                "e7981d4b3525286f8c45836315708b361d230154cdc5602e5b7b4562dddf2471"),
        EQUIP_SECOND("equip_second", 157, 3, 96, 336, 72, 0, 476,
                "2a3f3fd9981972fca8e076f3d12dcc267b138c8e437109ceca65275899d8c4a5",
                "a033e1f61bfdc0e3cdec3f49ed37e2b52d5c6f0c8f4ff6ced257671c7da5662d",
                "50cd740e0a860dfa10e8434c85e9014002214e968107dcf56dfd91e949b0ae4a",
                "5239b7d14e749770bcbd5fbf8b57361f519625778de32915e6119c68cd877373"),
        BLAST("blast", 153, 0, 91, 331, 72, 0, 1300,
                "2c7c2478bea3be0d85784d7717a843c6f9a67c69e6db2c0e2d8508823c61eeb0",
                "6bc68455a202584b6ab4098cf1cdbb078590508eab4e3c822b56f37ebe16ce06",
                "5935005b5a5c355ec1271fbf3bcf167535c1d13f47c9fc88821fc55f65749251",
                "235ab4fcb38626a2536b3853060dd5b060cd02c8b0f93e5dbcaf44fc82df65e4");

        private final String key, definitionHash, cueHash, grainHash, spanHash;
        private final int classId, slot, cue, grain, note, fine, frames;

        Cue(String key, int classId, int slot, int cue, int grain, int note, int fine, int frames,
            String definitionHash, String cueHash, String grainHash, String spanHash) {
            this.key = key;
            this.classId = classId;
            this.slot = slot;
            this.cue = cue;
            this.grain = grain;
            this.note = note;
            this.fine = fine;
            this.frames = frames;
            this.definitionHash = definitionHash;
            this.cueHash = cueHash;
            this.grainHash = grainHash;
            this.spanHash = spanHash;
        }

        public String key() { return key; }

        private Rac1AudioCatalog.Clip read(byte[] index, byte[] blob, Rac1SoundBank bank, String bankHash)
                throws IOException {
            var definition = Rac1SoundMap.resolve(index, blob, classId, slot);
            byte[] metadata = definition.metadata();
            if (definition.cue() != cue || !definitionHash.equals(SoundBytes.hash(metadata)))
                throw new IOException("Unexpected Devastator class sound definition: " + key);
            var tone = bank.tone(definition.cue());
            var decoded = tone.decoded();
            if (tone.grain() != grain || tone.centerNote() != note || tone.fine() != fine
                    || decoded.frames() != frames || decoded.loopStart() != -1 || decoded.repeat()
                    || !cueHash.equals(SoundBytes.hash(tone.rawCue()))
                    || !grainHash.equals(SoundBytes.hash(tone.rawGrain())) || !spanHash.equals(tone.adpcmHash()))
                throw new IOException("Unexpected Devastator one-shot program: " + key);
            return new Rac1AudioCatalog.Clip(decoded.pcm(), tone.sampleRate(), metadata,
                    tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(), tone.cue(),
                    decoded.loopStart(), decoded.loopEnd(), false);
        }
    }

    private Rac1DevastatorAudio() {}

    public static Map<Cue, Rac1AudioCatalog.Clip> read(Rac1MediaLease lease, Rac1LevelData container,
            Rac1LevelAssets level) throws Exception {
        if (level.level() != 1) throw new IOException("Expected Novalis Devastator sound");
        byte[] bankBytes = container.soundBank(lease);
        var bank = new Rac1SoundBank(bankBytes);
        var header = SoundBytes.view(bankBytes);
        int metadata = header.getInt(8);
        if (header.getInt(metadata + 0x0c) != 0x00574144
                || header.getShort(metadata + 0x16) != 290 || header.getShort(metadata + 0x18) != 601)
            throw new IOException("Wrong Devastator level bank");
        var index = level.coreIndex();
        if (index.mobyClasses().stream().filter(entry -> entry.classNumber() == 157).count() != 1
                || index.mobyClasses().stream().filter(entry -> entry.classNumber() == 153).count() != 1)
            throw new IOException("Missing or duplicate Devastator sound class");
        byte[] launcher = level.gadgetClass(157);
        byte[] missile = level.classBlob(index.mobyClass(153).offset());
        String bankHash = bank.digest();
        var clips = new EnumMap<Cue, Rac1AudioCatalog.Clip>(Cue.class);
        for (var cue : Cue.values()) {
            clips.put(cue, cue.read(index.bytes(), cue.classId == 157 ? launcher : missile, bank, bankHash));
        }
        return Map.copyOf(clips);
    }
}
