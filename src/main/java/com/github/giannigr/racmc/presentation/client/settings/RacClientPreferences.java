package com.github.giannigr.racmc.presentation.client.settings;

import com.github.giannigr.racmc.RacMcConstants;
import net.neoforged.fml.loading.FMLPaths;

/** Client-local presentation preferences, published together after a successful save. */
public final class RacClientPreferences {
    private RacClientPreferences() {}

    public static Snapshot snapshot() {
        return store().snapshot();
    }

    static RacPreferenceStore store() {
        return ClientStore.INSTANCE;
    }

    private static class ClientStore {
        // Keep the original file so existing cutscene choices carry forward unchanged.
        private static final RacPreferenceStore INSTANCE = new RacPreferenceStore(
                FMLPaths.CONFIGDIR.get().resolve(RacMcConstants.MOD_ID).resolve("racmc-cutscenes.properties"));
    }

    public record Snapshot(CutscenePreferences.Snapshot cutscenes, boolean reducedCameraMotion,
                           boolean boltHudVisible) {
        public static final Snapshot DEFAULTS = new Snapshot(CutscenePreferences.Snapshot.DEFAULTS, false, true);
    }
}
