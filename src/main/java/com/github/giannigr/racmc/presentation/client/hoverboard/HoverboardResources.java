package com.github.giannigr.racmc.presentation.client.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.hoverboard.HoverboardMedia;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ClientTextures;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** One queued generation at most; no graphics upload, disc data or file I/O in entity rendering. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
final class HoverboardResources {
    private record Selection(Path path, String key, long generation) {}
    private record Job(Selection selection, CompletableFuture<Prepared> future) {}
    private record Prepared(HoverboardMedia media, Rac1ImportedItemPose.Sample neutral,
                            Rac1ImportedItemPose.Sample[] jump, Rac1ImportedItemPose.Sample[] ramp) {}
    record View(HoverboardMedia media, ResourceLocation[] textures, Rac1ImportedItemPose.Sample neutral,
                Rac1ImportedItemPose.Sample[] jump, Rac1ImportedItemPose.Sample[] ramp) {}

    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES = new Rac1ItemTextureLease<>(
            (i, texture) -> Rac1ClientTextures.register("hoverboard_" + i, texture), Rac1ClientTextures::release);
    private static Selection attempted;
    private static Selection installed;
    private static Job job;
    private static View view;
    private static boolean requested;

    static View get() {
        return installed != null && installed.equals(selection()) ? view : null;
    }

    static void request() { requested = true; }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Selection current = selection();
        if (installed != null && !installed.equals(current)) {
            TEXTURES.clear();
            view = null;
            installed = null;
        }
        if (job != null && job.future.isDone()) {
            Job completed = job;
            job = null;
            if (completed.selection.equals(current)) install(completed);
        }
        if (requested && current != null && job == null && !current.equals(attempted)) {
            requested = false;
            attempted = current;
            job = new Job(current, CompletableFuture.supplyAsync(() -> prepare(current), runnable -> {
                var worker = new Thread(runnable, "racmc-hoverboard-media");
                worker.setDaemon(true);
                worker.start();
            }));
        }
    }

    private static void install(Job completed) {
        try {
            var result = completed.future.join();
            ResourceLocation[] textures = new ResourceLocation[0];
            if (result.media.art() != null) {
                try {
                    textures = TEXTURES.get(result.media.art(), completed.selection.generation,
                            result.media.art().textures()).toArray(ResourceLocation[]::new);
                } catch (RuntimeException failure) {
                    RacMcMod.LOGGER.debug("Using fallback hoverboard deck after texture preparation failed", failure);
                }
            }
            view = new View(result.media, textures, result.neutral, result.jump, result.ramp);
            installed = completed.selection;
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.debug("Verified local hoverboard media is unavailable", failure);
        }
    }

    private static Prepared prepare(Selection selection) {
        try (var lease = RacMcClient.media().lease(selection.path, selection.key)) {
            if (lease.generation() != selection.generation) throw new IOException("Stale hoverboard media request");
            var media = HoverboardMedia.load(lease);
            var art = media.art();
            if (art == null) return new Prepared(media, null, null, null);
            var neutral = Rac1ImportedItemPose.sample(art, 0, 0);
            var jump = bake(art, 6);
            var ramp = bake(art, 5);
            lease.checkValid();
            return new Prepared(media, neutral, jump, ramp);
        } catch (IOException failure) {
            throw new CompletionException(failure);
        }
    }

    static Rac1ImportedItemPose.Sample[] bake(Rac1AnimatedAsset art, int sequence) {
        var frames = new Rac1ImportedItemPose.Sample[40];
        // Source jump starts at key 5; clamp before the loop wraps. Timed from tracked airtime.
        for (int frame = 0; frame < frames.length; frame++) {
            frames[frame] = Rac1ImportedItemPose.sample(art, sequence, (frame + 5) / 30F);
        }
        return frames;
    }

    private static Selection selection() {
        var media = RacMcClient.media();
        if (Minecraft.getInstance().level == null || !media.isReady() || media.isChecking()) return null;
        var main = RacMcClient.assets().content().orElse(null);
        var path = media.configuredPath().orElse(null);
        return main == null || path == null ? null : new Selection(path, main.discKey(), media.generation());
    }

    private HoverboardResources() {}
}
