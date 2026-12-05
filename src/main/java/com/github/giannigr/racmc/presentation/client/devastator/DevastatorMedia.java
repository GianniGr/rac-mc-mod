package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.devastator.Rac1DevastatorModels;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.gameplay.effect.EffectClock;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio.Cue;
import java.util.Map;

record DevastatorMedia(EffectClock.Profile timing, Rac1DevastatorModels models,
                       DevastatorFxAssets fx, Map<Cue, Rac1AudioCatalog.Clip> clips) {
    static DevastatorMedia read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var level = Rac1LevelAssets.load(lease, 1);
        var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(1));
        var container = Rac1LevelData.read(lease, header);
        String identity = lease.discKey();
        String sha1 = identity.substring(identity.lastIndexOf('|') + 1);
        var timing = lease.revision() == Rac1DiscRevision.PAL_V2_00 ? EffectClock.Profile.PAL : EffectClock.Profile.NTSC;
        var models = optional("models", () -> Rac1DevastatorModels.read(level), null);
        var fx = optional("effects", () -> DevastatorFxAssets.read(lease, level, sha1), null);
        var sound = optional("cues", () -> Rac1DevastatorAudio.read(lease, container, level), Map.<Cue, Rac1AudioCatalog.Clip>of());
        lease.checkValid();
        return new DevastatorMedia(timing, models, fx, sound);
    }

    @FunctionalInterface
    private interface Load<T> { T read() throws Exception; }

    private static <T> T optional(String role, Load<T> loader, T unavailable) {
        try {
            return loader.read();
        } catch (Exception failure) {
            RacMcMod.LOGGER.warn("Original Devastator {} unavailable ({})", role, failure.getClass().getSimpleName());
            return unavailable;
        }
    }
}
