package com.github.giannigr.racmc.presentation.client.bigal;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.bigal.BigAlArt;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheState;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaState;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class BigAlResourcesTest {
    @TempDir Path temp;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void revokedUploadFallsBackAndReleasesBeforeFreshUploadReusesIds(boolean secondTextureFails) throws Exception {
        var media = RacMcClient.media();
        var assets = RacMcClient.assets();
        var textures = field(BigAlResources.class, "TEXTURES").get(null);
        var register = field(textures.getClass(), "register");
        var release = field(textures.getClass(), "release");
        var originalRegister = register.get(textures);
        var originalRelease = release.get(textures);
        var mediaState = field(media.getClass(), "state");
        var mediaPath = field(media.getClass(), "configuredPath");
        var cacheState = field(assets.getClass(), "state");
        var cacheContent = field(assets.getClass(), "content");
        var originalState = mediaState.get(media);
        var originalPath = mediaPath.get(media);
        var originalCacheState = cacheState.get(assets);
        var originalCacheContent = cacheContent.get(assets);
        var ids = List.of(ResourceLocation.withDefaultNamespace("big_al_test_0"),
                ResourceLocation.withDefaultNamespace("big_al_test_1"));
        var live = new HashSet<ResourceLocation>();
        var released = new ArrayList<ResourceLocation>();
        BigAlResources.clear();
        try {
            // Only preload the ready keys and a completed job; no real media or GPU is touched.
            mediaState.set(media, Rac1MediaState.VALID);
            mediaPath.set(media, temp.resolve("unused.iso"));
            cacheState.set(assets, Rac1CacheState.READY);
            cacheContent.set(assets, new Rac1CacheContent("synthetic", null, null, null, 0));
            release.set(textures, (Consumer<ResourceLocation>) id -> {
                assertTrue(live.remove(id), "unexpected release of " + id);
                released.add(id);
            });
            BiFunction<Integer, Rac1Texture, ResourceLocation> allocate = (index, texture) -> {
                var id = ids.get(index);
                assertTrue(live.add(id), "an earlier generation still owns " + id);
                return id;
            };
            register.set(textures, (BiFunction<Integer, Rac1Texture, ResourceLocation>) (index, texture) -> {
                if (index == 0) {
                    var id = allocate.apply(index, texture);
                    media.invalidateLeases();
                    assertNull(BigAlResources.get(false), "a reentrant render must fall back while uploading");
                    return id;
                }
                if (secondTextureFails) throw new IllegalStateException("synthetic upload failure");
                return allocate.apply(index, texture);
            });
            queue(art());
            assertNull(BigAlResources.get(false), "obsolete art must not reach the renderer");
            var staleIds = secondTextureFails ? ids.subList(0, 1) : ids;
            assertEquals(staleIds, released);
            assertTrue(live.isEmpty());

            register.set(textures, allocate);
            var fresh = art();
            queue(fresh);
            var prepared = BigAlResources.get(false);
            assertSame(fresh, prepared.art());
            assertArrayEquals(ids.toArray(ResourceLocation[]::new), prepared.textures());
            assertSame(prepared, BigAlResources.get(false), "ready art should be reused");
            assertEquals(staleIds, released, "stale cleanup must not release the new generation's ids");
            BigAlResources.clear();
            BigAlResources.clear();
            assertTrue(live.isEmpty());
            var expectedReleased = new ArrayList<>(staleIds);
            expectedReleased.addAll(ids);
            assertEquals(expectedReleased, released);
            assertNull(BigAlResources.get(false));
        } finally {
            BigAlResources.clear();
            register.set(textures, originalRegister);
            release.set(textures, originalRelease);
            mediaState.set(media, originalState);
            mediaPath.set(media, originalPath);
            cacheState.set(assets, originalCacheState);
            cacheContent.set(assets, originalCacheContent);
        }
    }

    private static BigAlArt art() {
        var pixel = new Rac1Texture(1, 1, new byte[4]);
        var actor = new Rac1AnimatedAsset(909, "synthetic", null, null, null, new Rac1Texture[]{pixel, pixel});
        return new BigAlArt(actor, null);
    }

    private static void queue(BigAlArt art) throws ReflectiveOperationException {
        var resources = BigAlResources.class;
        var activeKey = resources.getDeclaredMethod("activeKey");
        activeKey.setAccessible(true);
        var key = activeKey.invoke(null);
        assertNotNull(key);
        var load = Class.forName(resources.getName() + "$Load")
                .getDeclaredConstructor(key.getClass(), CompletableFuture.class);
        load.setAccessible(true);
        field(resources, "requested").set(null, key);
        field(resources, "loading").set(null, load.newInstance(key, CompletableFuture.completedFuture(art)));
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }
}
