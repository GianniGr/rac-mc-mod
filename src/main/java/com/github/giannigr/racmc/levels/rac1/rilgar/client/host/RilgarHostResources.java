package com.github.giannigr.racmc.levels.rac1.rilgar.client.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.host.RilgarHostArt;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

/** Publishes local actor media only to the client world and resource generation that requested it. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
final class RilgarHostResources {
    private static final Minecraft GAME = Minecraft.getInstance();
    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("rilgar_race_host");

    record Ready(RilgarHostArt art, ResourceLocation[] textures) {}
    private record Selection(ClientLevel level, Path path, String key, long generation, long epoch) {}
    private record Load(Selection selection, CompletableFuture<RilgarHostArt> future) {}

    private static @Nullable Selection current;
    private static @Nullable Load loading;
    private static @Nullable Ready ready;
    private static boolean requested;
    private static boolean attempted;

    private RilgarHostResources() {}

    static @Nullable Ready get() {
        requested = true;
        return ready != null && current.equals(selection()) ? ready : null;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!requested && current == null && loading == null) return;
        var selected = selection();
        if (!Objects.equals(current, selected)) {
            reset();
            current = selected;
        }
        if (loading != null && loading.future.isDone()) {
            var finished = loading;
            loading = null;
            // Identity also rejects a job from a generation switched away from and back to.
            if (finished.selection == current) publish(finished);
        }
        if (requested && current != null && !attempted && loading == null) {
            var request = current;
            attempted = true;
            loading = new Load(request, CompletableFuture.supplyAsync(() -> read(request), action -> {
                var worker = new Thread(action, "racmc-rilgar-race-host-media");
                worker.setDaemon(true);
                worker.start();
            }));
        }
        requested = false;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        requested = false;
        reset();
    }

    private static void reset() {
        current = null;
        ready = null;
        attempted = false;
        TEXTURES.clear();
    }

    private static void publish(Load finished) {
        try {
            var art = finished.future.join();
            var key = finished.selection;
            if (!key.equals(selection())) return;
            var textures = TEXTURES.get(art, key.epoch, art.actor().textures());
            if (key == current && key.equals(selection())) {
                ready = new Ready(art, textures.toArray(ResourceLocation[]::new));
            } else {
                TEXTURES.clear();
            }
        } catch (RuntimeException | LinkageError failure) {
            RacMcMod.LOGGER.warn("Original Rilgar race host media unavailable", failure);
        }
    }

    private static RilgarHostArt read(Selection request) {
        try (var lease = RacMcClient.media().lease(request.path, request.key)) {
            if (lease.generation() != request.generation) throw new IOException("Stale Race Girl media request");
            return RilgarHostArt.read(lease);
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    private static @Nullable Selection selection() {
        var media = RacMcClient.media();
        long generation = media.generation();
        var world = GAME.level;
        if (world == null || !media.isReady() || media.isChecking()) return null;
        var path = media.configuredPath().orElse(null);
        var content = RacMcClient.assets().content().orElse(null);
        return path != null && content != null && generation == media.generation()
                ? new Selection(world, path, content.discKey(), generation, Rac1ImportedItemDrawing.epoch()) : null;
    }
}
