package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** One lazy, revocable client-side model shared by all tracked taxis. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class TaxiMedia {
    private static final int CLASS = 998;
    private static final int LEVEL = 5;
    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("rilgar_taxi_998");

    private record Selection(ClientLevel world, Path path, String key, long generation, long textureEpoch) {}
    record Model(Rac1AnimatedAsset asset, float[] positions, float[] normals) {}
    record Ready(Model model, ResourceLocation[] textures) {}

    private static Selection current;
    private static Selection reading;
    private static CompletableFuture<Model> pending;
    private static Ready ready;
    private static boolean attempted;

    private TaxiMedia() {}

    static Ready get() {
        var selection = selection();
        update(selection, true);
        var latest = selection();
        if (!Objects.equals(selection, latest)) update(latest, false);
        return ready;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) { update(selection(), false); }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { update(null, false); }

    private static Selection selection() {
        var world = Minecraft.getInstance().level;
        var media = RacMcClient.media();
        long generation = media.generation();
        if (world == null || !RilgarRaceCourse.LEVEL.equals(world.dimension()) || !media.isReady()
                || media.isChecking()) return null;
        var path = media.configuredPath().orElse(null);
        var cache = RacMcClient.assets().content().orElse(null);
        if (path == null || cache == null || generation != media.generation()) return null;
        return new Selection(world, path, cache.discKey(), generation, Rac1ImportedItemDrawing.epoch());
    }

    private static void update(Selection next, boolean visible) {
        if (!Objects.equals(current, next)) {
            current = next;
            ready = null;
            attempted = false;
            TEXTURES.clear();
        }
        if (pending != null && pending.isDone() && (visible || reading != current)) {
            try {
                if (reading == current) {
                    var model = pending.join();
                    var textures = TEXTURES.get(model, current.textureEpoch, model.asset.textures());
                    ready = new Ready(model, textures.toArray(ResourceLocation[]::new));
                }
            } catch (RuntimeException failure) {
                RacMcMod.LOGGER.warn("Original Rilgar taxi art unavailable ({}).", failure.getClass().getSimpleName());
            } finally {
                pending = null;
                reading = null;
            }
        }
        if (visible && current != null && !attempted && pending == null) {
            attempted = true;
            Selection request = reading = current;
            pending = CompletableFuture.supplyAsync(() -> read(request), Util.backgroundExecutor());
        }
    }

    private static Model read(Selection request) {
        try (var lease = RacMcClient.media().lease(request.path, request.key)) {
            if (lease.generation() != request.generation) throw new IOException("Stale Rilgar taxi lease");
            return decode(lease);
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    static Model decode(Rac1MediaLease lease)
            throws IOException, DiscFormatException, WadFormatException, AssetFormatException {
        var art = Rac1AssetExtractor.readAnimatedAsset(Rac1LevelAssets.load(lease, LEVEL), CLASS);
        var idle = Arrays.stream(art.animations()).filter(animation -> animation.name().equals("sequence_0"))
                .findFirst().orElseThrow(() -> new IOException("Rilgar taxi has no rest pose"));
        var positions = new float[art.mesh().positions().length];
        var normals = new float[art.mesh().normals().length];
        Rac1AnimationEvaluator.pose(art.mesh(),
                Rac1AnimationEvaluator.evaluate(art.skeleton(), idle, 0, Rac1AssetExtractor.UNIT_SCALE),
                positions, normals);
        lease.checkValid();
        return new Model(art, positions, normals);
    }
}
