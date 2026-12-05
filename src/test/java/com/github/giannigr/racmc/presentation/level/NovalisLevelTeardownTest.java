package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaState;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.joml.Matrix4d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

/** Reconstructs disconnected and still-attached client objects without creating a window or GL resources. */
class NovalisLevelTeardownTest {
    private static final AABB PAD = new AABB(-3, 65, -3, -1, 66, 0);
    private static final BoundingBox NATIVE_ART = new BoundingBox(7, 64, 10, 31, 74, 30);
    private Minecraft client;
    private ClientLevel level;
    private RecordingRenderer renderer;
    private Thread oldRenderThread;

    @BeforeEach
    void attachClient() throws Exception {
        assertNull(field(Minecraft.class, "instance").get(null));
        assertNull(field(NovalisLevelPadAppearance.class, "covered").get(null));
        assertNull(field(NovalisTerrainAppearance.class, "coverage").get(null));
        client = allocate(Minecraft.class);
        level = allocate(ClientLevel.class);
        field(Level.class, "dimension").set(level, NovalisLevel.LEVEL);
        renderer = allocate(RecordingRenderer.class);
        installView(renderer, level);
        client.level = level;
        field(Minecraft.class, "levelRenderer").set(client, renderer);
        field(Minecraft.class, "instance").set(null, client);
        Field renderThread = field(RenderSystem.class, "renderThread");
        oldRenderThread = (Thread) renderThread.get(null);
        renderThread.set(null, Thread.currentThread());
    }

    @AfterEach
    void detachClient() throws Exception {
        try {
            if (client != null) {
                client.level = null;
                Rac1LevelDisplay.logout(null);
            }
        } finally {
            field(Minecraft.class, "instance").set(null, null);
            field(RenderSystem.class, "renderThread").set(null, oldRenderThread);
        }
    }

    @Test
    void nativePresentationSelectionPreservesLevelSpecificFallback() throws Exception {
        var select = Rac1LevelDisplay.class.getDeclaredMethod("presentation", ClientLevel.class);
        select.setAccessible(true);
        var dimension = field(Level.class, "dimension");
        assertSame(NovalisLevelDisplay.PRESENTATION, select.invoke(null, level));
        dimension.set(level, KerwanLevel.LEVEL);
        assertSame(KerwanLevelPresentation.PROFILE, select.invoke(null, level));
        dimension.set(level, RilgarRaceCourse.LEVEL);
        assertSame(RilgarLevelPresentation.PROFILE, select.invoke(null, level));
        dimension.set(level, AridiaLevel.KEY);
        assertNull(select.invoke(null, level));
        dimension.set(level, NovalisGoldRoom.LEVEL);
        assertNull(select.invoke(null, level));
    }

    @Test
    void unloadTickRetiresCoverageAfterVanillaDetachedViewWithoutLogout() throws Exception {
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        var resources = installUnuploadedRender();
        field(LevelRenderer.class, "viewArea").set(renderer, null);
        client.level = null;
        Rac1LevelDisplay.onTick(new ClientTickEvent.Post());
        Rac1LevelDisplay.onTick(new ClientTickEvent.Post());
        assertEquals(1, renderer.dirtyCalls);
        assertCleared(resources);
    }

    @Test
    void reloadAndMediaRevokeRestoreTheSameLiveView() throws Exception {
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        assertEquals(1, renderer.dirtyCalls);
        assertEquals(List.of(-3, 65, -3, -1, 66, 0), renderer.lastBounds);
        var resources = installUnuploadedRender();
        try (var manager = new CapturingResources()) {
            Rac1LevelDisplay.Resources.reload(new RegisterClientReloadListenersEvent(manager));
            ((ResourceManagerReloadListener) manager.listener).onResourceManagerReload(manager);
        }
        assertEquals(2, renderer.dirtyCalls);
        assertCleared(resources);

        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        Rac1LevelDisplay.onTick(new ClientTickEvent.Post()); // No verified media in the fixture.
        assertEquals(4, renderer.dirtyCalls);
        assertNull(field(NovalisLevelPadAppearance.class, "covered").get(null));
    }

    @Test
    void detachedAndReplacementViewsAreNeverDirtiedByOldCoverage() throws Exception {
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        field(LevelRenderer.class, "viewArea").set(renderer, null);
        Rac1LevelDisplay.logout(null); // The ClientLevel can still be set while its renderer is detached.
        assertEquals(1, renderer.dirtyCalls);

        installView(renderer, level);
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        installView(renderer, level); // A rebuild can replace the grid on the same renderer and level.
        Rac1LevelDisplay.logout(null);
        assertEquals(2, renderer.dirtyCalls);

        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        var replacement = allocate(RecordingRenderer.class);
        installView(replacement, level);
        field(Minecraft.class, "levelRenderer").set(client, replacement);
        Rac1LevelDisplay.logout(null);
        assertEquals(3, renderer.dirtyCalls);
        assertEquals(0, replacement.dirtyCalls);

        field(Minecraft.class, "levelRenderer").set(client, renderer);
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        client.level = allocate(ClientLevel.class);
        Rac1LevelDisplay.logout(null);
        assertEquals(4, renderer.dirtyCalls);

        client.level = level;
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        installUnuploadedRender();
        field(Minecraft.class, "levelRenderer").set(client, null);
        Rac1LevelDisplay.logout(null);
        assertEquals(5, renderer.dirtyCalls);
        assertNull(field(NovalisLevelPadAppearance.class, "covered").get(null));
    }

    @Test
    void dirtyFailurePropagatesButStillReleasesTheRenderExactlyOnce() throws Exception {
        NovalisLevelPadAppearance.cover(level, renderer, PAD);
        var resources = installUnuploadedRender();
        renderer.failure = new IllegalStateException("fixture dirtying failure");
        assertSame(renderer.failure, assertThrows(IllegalStateException.class, () -> Rac1LevelDisplay.logout(null)));
        Rac1LevelDisplay.logout(null);
        assertEquals(2, renderer.dirtyCalls);
        assertCleared(resources);
    }

    @Test
    void nativeSupportUsesTheVisitBoundsAndIsRestoredByTeardown() throws Exception {
        var resources = installUnuploadedRender();
        NovalisTerrainAppearance.cover(level, renderer, NATIVE_ART);
        NovalisTerrainAppearance.cover(level, renderer, NATIVE_ART);
        assertEquals(1, renderer.dirtyCalls);
        assertEquals(List.of(7, 64, 10, 31, 74, 30), renderer.lastBounds);
        Rac1LevelDisplay.logout(null);
        assertEquals(2, renderer.dirtyCalls);
        assertCleared(resources);

        NovalisTerrainAppearance.cover(level, renderer, NATIVE_ART);
        var replacement = allocate(ClientLevel.class);
        installView(renderer, replacement);
        client.level = replacement;
        Rac1LevelDisplay.logout(null);
        assertEquals(3, renderer.dirtyCalls, "Retiring the old visit must not dirty the replacement view");
        assertNull(field(NovalisTerrainAppearance.class, "coverage").get(null));
    }

    @Test
    void shutdownEventBeforeFinalPostTicksRetiresWorkAndCoverageForAnySharedLevel() throws Exception {
        Field loaderField = field(Rac1LevelDisplay.class, "LOAD");
        var originalLoader = loaderField.get(null);
        var media = RacMcClient.media();
        Field mediaState = field(Rac1MediaManager.class, "state");
        Field mediaPath = field(Rac1MediaManager.class, "configuredPath");
        var originalState = mediaState.get(media);
        var originalPath = mediaPath.get(media);
        var allowWorkerFinish = new CountDownLatch(1);
        try (var load = new NovalisLevelLoad<NovalisLevelScene>(); var resources = new CapturingResources()) {
            setStatic(loaderField, load);
            // The final tick still sees an attached level and the media gate open. No ISO is accessed.
            mediaState.set(media, Rac1MediaState.VALID);
            mediaPath.set(media, Path.of("unused-shutdown-fixture.iso"));
            long generation = media.generation();
            var rendererResources = installUnuploadedRender();
            NovalisLevelPadAppearance.cover(level, renderer, PAD);
            NovalisTerrainAppearance.cover(level, renderer, NATIVE_ART);
            var started = new CountDownLatch(1);
            var interrupted = new CountDownLatch(1);
            var prepared = new NovalisLevelScene(new Matrix4d(), Vec3.ZERO, 1, null, null,
                    List.of(), List.of(), List.of(), List.of(), List.of(), 3, null, Map.of(), Map.of(), Map.of(),
                    null, null, Map.of(), Map.of(), Map.of(), -1, Map.of());
            load.start(level, generation, () -> {
                started.countDown();
                for (;;) {
                    try {
                        assertTrue(allowWorkerFinish.await(5, TimeUnit.SECONDS));
                        return prepared;
                    } catch (InterruptedException stopped) {
                        // Simulate a bounded read that completes after its Future is cancelled.
                        interrupted.countDown();
                    }
                }
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                var pending = (Future<?>) field(NovalisLevelLoad.class, "pending").get(load);
                var worker = (ThreadPoolExecutor) field(NovalisLevelLoad.class, "worker").get(load);
                var bus = BusBuilder.builder().build();
                bus.addListener(GameShuttingDownEvent.class, Rac1LevelDisplay::shutdown);
                bus.addListener(ClientTickEvent.Post.class, Rac1LevelDisplay::onTick);
                bus.addListener(RenderLevelStageEvent.class, Rac1LevelDisplay::onRender);
                Rac1LevelDisplay.Resources.reload(new RegisterClientReloadListenersEvent(resources));
                bus.post(new GameShuttingDownEvent());
                assertTrue(interrupted.await(5, TimeUnit.SECONDS));
                assertTrue(pending.isCancelled());
                assertTrue(worker.isShutdown());
                assertCleared(rendererResources);
                assertEquals(4, renderer.dirtyCalls);

                // T56's failing sequence, followed by the other shared dimension on the same closed loader.
                assertDoesNotThrow(() -> bus.post(new ClientTickEvent.Post()));
                var replacement = allocate(ClientLevel.class);
                field(Level.class, "dimension").set(replacement, KerwanLevel.LEVEL);
                installView(renderer, replacement);
                client.level = replacement;
                assertDoesNotThrow(() -> bus.post(new ClientTickEvent.Post()));
                assertEquals(NovalisLevelDisplay.Status.STALE, Rac1LevelDisplay.status(replacement, generation));
                ((ResourceManagerReloadListener) resources.listener).onResourceManagerReload(resources);
                Rac1LevelDisplay.logout(null);
                bus.post(new GameShuttingDownEvent());

                allowWorkerFinish.countDown();
                assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
                assertNull(load.poll(level, generation));
                assertNull(load.poll(replacement, generation));
                bus.post(new RenderLevelStageEvent(RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS,
                        renderer, null, null, null, 0, null, null, null));
                assertCleared(rendererResources);
                assertEquals(4, renderer.dirtyCalls);
                assertEquals(1, worker.getTaskCount(), "Only the original preparation was admitted");
            } finally {
                allowWorkerFinish.countDown();
                load.close();
            }
        } finally {
            mediaState.set(media, originalState);
            mediaPath.set(media, originalPath);
            setStatic(loaderField, originalLoader);
        }
    }

    private static CountingPages installUnuploadedRender() throws ReflectiveOperationException {
        var scene = new NovalisLevelScene(new Matrix4d(), Vec3.ZERO, 1, null, null,
                List.of(), List.of(), List.of(), List.of(), List.of(), 3, PAD, Map.of(), Map.of(), Map.of(),
                null, null, Map.of(), Map.of(), Map.of(), -1, Map.of());
        var render = new NovalisLevelRender(scene, NovalisLevelDisplay.PRESENTATION.hooks());
        NovalisPlatformClient.publishOriginal(render, Set.of(1));
        var resources = new CountingPages();
        field(NovalisLevelRender.class, "pendingPages").set(render, resources);
        field(Rac1LevelDisplay.class, "render").set(null, render);
        return resources;
    }

    private static void assertCleared(CountingPages resources) throws ReflectiveOperationException {
        assertNull(field(NovalisLevelPadAppearance.class, "covered").get(null));
        assertNull(field(NovalisTerrainAppearance.class, "coverage").get(null));
        assertNull(field(Rac1LevelDisplay.class, "render").get(null));
        assertNull(field(NovalisPlatformClient.class, "originalOwner").get(null));
        assertEquals(1, resources.releases);
    }

    private static void installView(LevelRenderer renderer, ClientLevel level) throws ReflectiveOperationException {
        var area = allocate(ViewArea.class);
        field(ViewArea.class, "level").set(area, level);
        field(LevelRenderer.class, "viewArea").set(renderer, area);
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        Unsafe allocator = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        return type.cast(allocator.allocateInstance(type));
    }

    private static void setStatic(Field field, Object value) throws ReflectiveOperationException {
        Unsafe accessor = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        accessor.putObjectVolatile(accessor.staticFieldBase(field), accessor.staticFieldOffset(field), value);
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    // The Forge JUnit launcher runs in a server environment and skips client-only mixins.
    private static final class RecordingRenderer extends LevelRenderer implements NovalisLevelViewAccess {
        int dirtyCalls;
        List<Integer> lastBounds;
        RuntimeException failure;

        private RecordingRenderer() { super(null, null, null, null); }

        @Override public ViewArea racmc$novalisViewArea() {
            try {
                return (ViewArea) field(LevelRenderer.class, "viewArea").get(this);
            } catch (ReflectiveOperationException missing) {
                throw new AssertionError(missing);
            }
        }

        @Override public void setBlocksDirty(int x0, int y0, int z0, int x1, int y1, int z1) {
            dirtyCalls++;
            lastBounds = List.of(x0, y0, z0, x1, y1, z1);
            if (failure != null) throw failure;
        }
    }

    private static final class CapturingResources extends ReloadableResourceManager {
        PreparableReloadListener listener;

        CapturingResources() { super(PackType.CLIENT_RESOURCES); }

        @Override public void registerReloadListener(PreparableReloadListener listener) {
            this.listener = listener;
        }
    }

    private static final class CountingPages extends ArrayDeque<NovalisLevelScene.Page> {
        int releases;

        @Override public void clear() {
            releases++;
            super.clear();
        }
    }
}
