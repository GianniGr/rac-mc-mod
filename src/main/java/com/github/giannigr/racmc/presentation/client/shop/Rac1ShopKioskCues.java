package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.disc.*;
import com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.audio.*;
import java.io.IOException;

/** Verified Novalis class-11 one-shots loaded together from the level bank. */
final class Rac1ShopKioskCues {
    private Rac1ShopKioskCues() {}
    private static final String CURSOR_ADPCM="2500b2b095f5d7526e7792bd391e25a1b44c53ff1daa939c4bffcba0c76a08af";
    private static final String PURCHASE_ADPCM="7818a571259cdcffc1c5b76be53c2cb34e096995f547c85e4d6521ed765d0217";
    record Clips(Rac1AudioCatalog.Clip cursor,Rac1AudioCatalog.Clip denied,Rac1AudioCatalog.Clip purchased) {}

    static Rac1AudioCatalog.Clip read(Rac1DiscImage image,Rac1LevelAssets level) throws Exception {
        return read(bank(image),level,Role.DENIED);
    }
    private static Rac1SoundBank bank(Rac1DiscImage image) throws Exception {
        var tables=Rac1DiscTables.read(image);
        var header=Rac1LevelHeader.read(image,tables.levelSector(1));
        var container=Rac1LevelData.read(image,header);
        return new Rac1SoundBank(container.soundBank(image));
    }
    private static Rac1AudioCatalog.Clip read(Rac1SoundBank bank,Rac1LevelAssets level,Role role) throws Exception {
        var entry=level.coreIndex().mobyClass(11);
        if (entry==null) throw new IOException("Missing vendor sound class");
        // Placed and remote Novalis class-11 instances use the same level remap slots.
        var definition=Rac1SoundMap.resolve(level.coreIndex().bytes(),level.classBlob(entry.offset()),11,role.slot());
        if (definition.cue()!=68+role.slot()) throw new IOException("Vendor sound binding differs from verified reference");
        var tone=bank.tone(definition.cue());
        verifyTone(role,tone);
        var decoded=tone.decoded();
        return new Rac1AudioCatalog.Clip(decoded.pcm(),tone.sampleRate(),definition.metadata(),
                tone.rawCue(),tone.rawGrain(),bank.digest(),tone.adpcmHash(),tone.cue(),
                decoded.loopStart(),decoded.loopEnd(),decoded.repeat());
    }
    static void verifyTone(Role role,Rac1SoundBank.Tone tone) throws IOException {
        int frames=switch (role) {
            case CURSOR -> 61;
            case DENIED -> 514;
            case PURCHASE -> 660;
            default -> throw new IllegalArgumentException("Unsupported kiosk cue: "+role);
        };
        var decoded=tone.decoded();
        if (tone.cue()!=68+role.slot() || tone.grain()!=302+role.slot() || tone.toneFlags()!=0
                || tone.centerNote()!=72 || tone.fine()!=0
                || decoded.repeat() || decoded.loopStart()!=-1 || decoded.frames()!=frames
                || (role==Role.CURSOR && !CURSOR_ADPCM.equals(tone.adpcmHash()))
                || (role==Role.PURCHASE && !PURCHASE_ADPCM.equals(tone.adpcmHash())))
            throw new IOException("Vendor one-shot metadata differs from verified reference: "+role);
    }
    static Clips optional(Rac1DiscImage image,Rac1LevelAssets level) {
        try {
            var bank=bank(image);
            return new Clips(optional(bank,level,Role.CURSOR),optional(bank,level,Role.DENIED),
                    optional(bank,level,Role.PURCHASE));
        } catch (Exception unavailable) {
            warn("bank",unavailable);
            return new Clips(null,null,null);
        }
    }
    private static Rac1AudioCatalog.Clip optional(Rac1SoundBank bank,Rac1LevelAssets level,Role role) {
        try { return read(bank,level,role); }
        catch (Exception unavailable) {
            warn(role.name(),unavailable);
            return null;
        }
    }
    private static void warn(String role,Exception unavailable) {
        org.slf4j.LoggerFactory.getLogger(Rac1ShopKioskCues.class)
                .warn("Verified original Gadgetron {} audio unavailable: {}",role,unavailable.toString());
    }
}
