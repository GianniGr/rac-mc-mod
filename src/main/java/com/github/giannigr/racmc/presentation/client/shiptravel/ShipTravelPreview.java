package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLEnvironment;

/** Explicit local developer entry; may be called by a separately coordinated test trigger. */
public final class ShipTravelPreview {
    public enum Mode { ORDINARY, APPROACH_ONLY }
    public enum OpenResult { OPENED, DISABLED, NO_LOCAL_VIEW, MEDIA_UNAVAILABLE }

    private ShipTravelPreview() {}

    /** Opens the original Novalis presentation with the green class 531. */
    public static OpenResult openNovalis(Mode mode) {
        return openNovalis(mode, 531);
    }

    /** Uses the same presentation with a specific compatible transition class (531–533). */
    public static OpenResult openNovalis(Mode mode, int shipClass) {
        Objects.requireNonNull(mode);
        if (shipClass < 531 || shipClass > 533) throw new IllegalArgumentException("Invalid ship class");
        if (FMLEnvironment.production || !Boolean.getBoolean("racmc.shipTravelPreview")) {
            return OpenResult.DISABLED;
        }
        Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread() || client.screen != null || client.getOverlay() != null
                || !client.hasSingleplayerServer() || !client.isWindowActive() || client.player == null
                || client.level == null || client.getConnection() == null) {
            return OpenResult.NO_LOCAL_VIEW;
        }
        var media = RacMcClient.media();
        long generation = media.generation();
        var path = media.configuredPath().orElse(null);
        var content = RacMcClient.assets().content().orElse(null);
        if (!RacMcClient.allowsWorldEntry() || path == null || content == null) {
            return OpenResult.MEDIA_UNAVAILABLE;
        }
        var selection = new ShipTravelLoad.Selection(path, content.discKey(), generation);
        if (!selection.current(media)) return OpenResult.MEDIA_UNAVAILABLE;

        var screen = new ShipTravelScreen(client, selection, client.getLanguageManager().getSelected(),
                mode, shipClass);
        client.setScreen(screen);
        return client.screen == screen ? OpenResult.OPENED : OpenResult.NO_LOCAL_VIEW;
    }
}
