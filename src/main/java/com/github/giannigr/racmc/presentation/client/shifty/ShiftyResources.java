package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.shifty.ShiftyActorArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.shifty.ShiftyMediaSlot.Selection;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Lazy, shared client-only ownership of the original actor mesh and three dynamic textures. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class ShiftyResources {
    record Ready(ShiftyActorArt art, ResourceLocation[] textures) {}

    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("shifty_925_material");
    private static final ShiftyMediaSlot<ShiftyActorArt, Ready> SLOT = new ShiftyMediaSlot<>(
            Executors.newSingleThreadExecutor(action -> {
                var thread = new Thread(action, "racmc-shifty-media");
                thread.setDaemon(true);
                return thread;
            }), ShiftyResources::read, ShiftyResources::upload, ignored -> TEXTURES.clear(),
            failure -> RacMcMod.LOGGER.warn("Original Shifty Salesman media unavailable ({}).",
                    failure.getClass().getSimpleName()));

    private ShiftyResources() {}

    static Ready get() {
        var current = selection();
        var ready = SLOT.update(current, true);
        var latest = selection();
        if (!Objects.equals(latest, current)) {
            SLOT.update(latest, false);
            return null;
        }
        return ready;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        // Release obsolete resources even after the actor leaves the view or is removed.
        SLOT.update(selection(), false);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SLOT.update(null, false);
    }

    private static Selection selection() {
        var manager = RacMcClient.media();
        long generation = manager.generation();
        if (Minecraft.getInstance().level == null || !manager.isReady() || manager.isChecking()) return null;
        var path = manager.configuredPath().orElse(null);
        var cache = RacMcClient.assets().content().orElse(null);
        if (path == null || cache == null || generation != manager.generation()) return null;
        return new Selection(path, cache.discKey(), generation, Rac1ImportedItemDrawing.epoch());
    }

    private static ShiftyActorArt read(Selection request) {
        try (var lease = RacMcClient.media().lease(request.path(), request.discKey())) {
            if (lease.generation() != request.mediaGeneration()) throw new IOException("Stale actor media");
            return ShiftyActorArt.read(lease);
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    private static Ready upload(ShiftyActorArt art) {
        var locations = TEXTURES.get(art, Rac1ImportedItemDrawing.epoch(), art.model().textures());
        return new Ready(art, locations.toArray(ResourceLocation[]::new));
    }
}
