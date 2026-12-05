package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** CPU-only preparation for the confirmation page, tied to the current verified selection. */
public final class ShipTravelPreparation implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShipTravelPreparation.class);
    public enum State { LOADING, READY, UNAVAILABLE }

    private final ShipTravelLoad.Selection selection;
    private ShipTravelLoad<ShipTravelMedia> loading;
    private ShipTravelMedia media;

    private ShipTravelPreparation(ShipTravelLoad.Selection selection, ShipTravelLoad<ShipTravelMedia> loading) {
        this.selection = selection;
        this.loading = loading;
    }

    public static ShipTravelPreparation start(Minecraft client) {
        var manager = RacMcClient.media();
        long generation = manager.generation();
        var path = manager.configuredPath().orElse(null);
        var content = RacMcClient.assets().content().orElse(null);
        if (!RacMcClient.allowsWorldEntry() || path == null || content == null) return null;
        var selection = new ShipTravelLoad.Selection(path, content.discKey(), generation);
        if (!selection.current(manager)) return null;
        int language = ShipTravelScreen.gameLanguage(client.getLanguageManager().getSelected());
        try {
            return new ShipTravelPreparation(selection, new ShipTravelLoad<>(manager, selection,
                    lease -> ShipTravelMedia.load(lease, language)));
        } catch (RejectedExecutionException busy) {
            return null;
        }
    }

    public State state() {
        if (!selection.current(RacMcClient.media())) {
            close();
        } else if (loading != null) {
            try {
                var result = loading.takeReady();
                if (result != null) {
                    loading = null;
                    if (result.generation() == selection.generation() && selection.current(RacMcClient.media())) {
                        media = result;
                    }
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                close();
            } catch (ExecutionException unavailable) {
                LOGGER.warn("Original flight media unavailable ({})",
                        unavailable.getCause().getClass().getSimpleName());
                close();
            }
        }
        if (media != null) return State.READY;
        return loading == null ? State.UNAVAILABLE : State.LOADING;
    }

    ShipTravelLoad.Selection selection() { return selection; }

    ShipTravelMedia take() {
        if (state() != State.READY) return null;
        var result = media;
        media = null;
        return result;
    }

    @Override public void close() {
        if (loading != null) {
            loading.close();
            loading = null;
        }
        media = null;
    }
}
