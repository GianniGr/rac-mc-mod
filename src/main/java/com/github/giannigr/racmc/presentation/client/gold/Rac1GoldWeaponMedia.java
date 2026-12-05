package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.sound.Rac1ClientAudio;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Publishes local art only while the matching verified disc and resource epoch are current. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldWeaponMedia {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-gold-weapon-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long epoch, Path path) {}

    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<Rac1GoldWeaponArt> loading;
    private static Rac1GoldWeaponArt current;

    private Rac1GoldWeaponMedia() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        get();
    }

    public static Rac1AudioCatalog.OneShot sound(Rac1GoldWeapon weapon) {
        var art = get();
        return art == null ? null : art.sounds().get(weapon);
    }

    public static void play(Rac1GoldWeapon weapon, long seed, Vec3 point) {
        var oneShot = sound(weapon);
        if (oneShot != null) Rac1ClientAudio.playVerifiedOneShot(
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "gold_" + weapon.id()), seed, point, oneShot);
    }

    static Rac1GoldWeaponArt get() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var path = manager.configuredPath();
        var main = assets.isReady() ? assets.content().orElse(null) : null;
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch(), path.get()) : null;
        if (!Objects.equals(requested, key)) {
            current = null;
            requested = null;
            Rac1GoldWeaponDrawing.clearTextures();
        }
        if (loading != null && loading.isDone()) {
            try {
                var art = loading.join();
                if (loadingKey.equals(key)) current = art;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key))
                    RacMcMod.LOGGER.warn("Original Gold weapon media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
            }
            loading = null;
        }
        if (key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(key.path(), key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale Gold weapon media");
                    return Rac1GoldWeaponArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
