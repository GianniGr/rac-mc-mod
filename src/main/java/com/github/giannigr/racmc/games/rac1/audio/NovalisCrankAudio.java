package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;

/** Positional cues for L01 class handlers, decoded only from the active verified lease. */
public record NovalisCrankAudio(Rac1AudioCatalog.Clip completion, Rac1AudioCatalog.Clip travel,
                                Rac1AudioCatalog.Clip arrival) {
    private static final String ONE_SHOT =
            "f92e7bb82ebcedab227884b3cfd2ae251aeff677749a5fc2b9c6054028856cef";
    private static final String LOOP =
            "37b5fdf57aa07613e8a65263adf777bad829973957da25b5da9857df10136433";

    public static NovalisCrankAudio read(Rac1MediaLease lease)
            throws IOException, DiscFormatException, WadFormatException {
        lease.checkValid();
        var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(1));
        var data = Rac1LevelData.read(lease, header);
        byte[] index = lease.readBytes(data.base() + data.coreIndexOffset(), data.coreIndexSize());
        var assets = Rac1LevelAssets.loadCore(lease, 1, data, index);
        return readFromLevel(lease, data, index, assets);
    }

    /** Reuses the existing Novalis art visit's decoded core and bounded container. */
    public static NovalisCrankAudio readFromLevel(Rac1MediaLease lease, Rac1LevelData data,
            byte[] index, Rac1LevelAssets assets) throws IOException, DiscFormatException {
        lease.checkValid();
        var crank = assets.classBlob(assets.coreIndex().mobyClass(280).offset());
        var slider = assets.classBlob(assets.coreIndex().mobyClass(665).offset());
        var completion = definition(index, crank, 280, 0, 156, ONE_SHOT);
        var travel = definition(index, slider, 665, 0, 215, LOOP);
        var arrival = definition(index, slider, 665, 1, 215, ONE_SHOT);
        var bank = new Rac1SoundBank(data.soundBank(lease));
        var crankTone = bank.tone(completion.cue());
        var doorTone = bank.tone(travel.cue());
        String bankHash = bank.digest();
        var audio = new NovalisCrankAudio(clip(completion, crankTone, bankHash, false),
                clip(travel, doorTone, bankHash, true), clip(arrival, doorTone, bankHash, false));
        lease.checkValid();
        return audio;
    }

    private static Rac1SoundMap.Definition definition(byte[] index, byte[] blob, int classId,
            int slot, int cue, String hash) throws IOException {
        var result = Rac1SoundMap.resolve(index, blob, classId, slot);
        if (result.cue() != cue || !SoundBytes.hash(result.metadata()).equals(hash)) {
            throw new IOException("Unexpected Novalis mechanism sound definition");
        }
        return result;
    }

    private static Rac1AudioCatalog.Clip clip(Rac1SoundMap.Definition definition, Rac1SoundBank.Tone tone,
            String bankHash, boolean loop) throws IOException {
        var waveform = tone.decoded();
        int loopStart = loop && waveform.repeat() ? waveform.loopStart() : -1;
        if (loop && loopStart < 0) loopStart = 0;
        return new Rac1AudioCatalog.Clip(waveform.pcm(), tone.sampleRate(), definition.metadata(),
                tone.rawCue(), tone.rawGrain(), bankHash, tone.adpcmHash(),
                definition.cue(), loopStart, waveform.loopEnd(), loop);
    }
}
