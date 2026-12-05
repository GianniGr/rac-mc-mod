package com.github.giannigr.racmc.presentation.client.shiptravel;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Headless consumer proof; reads optional verified local media and emits no original assets. */
class RealDiscShipTravelPlaybackTest {
    @TempDir Path temp;

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P63_NTSC", matches = ".+")
    void ntscApproachAndOrdinarySceneInputs() throws Exception {
        verify("RACMC_P63_NTSC", "NTSC-U v1.00|SCUS_971.99|aee9275384f739c9b24cd5de6f7e200292db7b01", 60);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P63_PAL", matches = ".+")
    void palApproachAndOrdinarySceneInputs() throws Exception {
        verify("RACMC_P63_PAL", "PAL v2.00|SCES_509.16|ef304c641c7cd426ba492707dda5974679befbc0", 50);
    }

    private void verify(String input, String key, int hz) throws Exception {
        Path path = Path.of(System.getenv(input));
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            manager.select(path);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (manager.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(manager.isReady(), "Full retail validation failed");
            var selection = new ShipTravelLoad.Selection(path, key, manager.generation());
            var usedLease = new AtomicReference<Rac1MediaLease>();
            try (var job = new ShipTravelLoad<>(manager, selection, lease -> {
                usedLease.set(lease);
                return ShipTravelMedia.load(lease, ShipTravelScreen.gameLanguage("es_es"));
            })) {
                ShipTravelMedia prepared = null;
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (prepared == null && System.nanoTime() < deadline) {
                    prepared = job.takeReady();
                    if (prepared == null) Thread.sleep(10);
                }
                assertNotNull(prepared, "Verified flight media did not finish loading");
                assertFalse(usedLease.get().isCurrent(), "Worker transfers CPU data after closing the lease");
                assertEquals(selection.generation(), prepared.generation());
                assertEquals(1, manager.completedAttempts(), "Flight preparation must not rehash");
                assertTrue(selection.current(manager));
                manager.invalidateLeases();
                assertFalse(selection.current(manager), "Detached old results must not be published");
                verifyConsumer(prepared, hz);
            }
        }
    }

    private static void verifyConsumer(ShipTravelMedia media, int hz) throws Exception {
        assertEquals(hz, media.ticksPerSecond());
        var cut = media.variant(3);
        assertFalse(cut.camera(120).cut());
        assertTrue(cut.camera(121).cut());
        var held = ShipTravelCamera.sample(cut.camera(120), cut.camera(121), .99f);
        assertEquals(ShipTravelCamera.sample(cut.camera(120), cut.camera(120), 0).view(), held.view());
        assertNotEquals(ShipTravelCamera.sample(cut.camera(121), cut.camera(121), 0).view(), held.view());

        var approach = media.variant(4);
        assertEquals(148, approach.endTickExclusive());
        assertEquals(96, approach.chunks().get(1).startTick());
        var quad = approach.scenery(60).planetQuad().orElseThrow();
        assertArrival(media.arrival(Rac1ArtLevel.NOVALIS), quad, 77, 160);
        assertArrival(media.arrival(Rac1ArtLevel.ARIDIA), quad, 78, 144);
        assertArrival(media.arrival(Rac1ArtLevel.KERWAN), quad, 79, 224);
        assertArrival(media.arrival(Rac1ArtLevel.RILGAR_RACE_COURSE), quad, 81, 176);
        assertEquals(6, media.sky().size());
        assertEquals(0, approach.scenery(60).captionAlpha());
        assertEquals(1f / 64f, approach.scenery(61).captionAlpha());
        assertEquals(1, approach.scenery(124).captionAlpha());
        assertEquals(4, approach.cue().id());
        assertEquals(1, approach.cue().rawTick());
        assertEquals(22_050, approach.cue().sampleRate());
        byte[] pcm = ShipTravelScreen.pcm16le(approach.cue().pcm());
        assertEquals(104_384, pcm.length);
        assertEquals("55dc6744b7979061", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(pcm)).substring(0, 16));

        var view = ShipTravelCamera.sample(approach.camera(60), approach.camera(61), 0);
        assertEquals(.63f, view.horizontalTan());
        var hull = approach.actor(60, 531).position();
        assertEquals(-199.502487f, hull.x(), .0001f);
        var sceneProjection = view.project(ShipTravelCamera.projectionAspect(hz), false);
        var projected = sceneProjection.transformProject(new Vector3f(hull.x(), hull.y(), hull.z()));
        assertTrue(Math.abs(projected.x) < .1 && Math.abs(projected.y) < .1);
        var planet = quad.topLeft();
        assertTrue(sceneProjection.transformProject(new Vector3f(planet.x(), planet.y(), planet.z())).x
                < projected.x);
        for (int id = 531; id <= 533; id++) checkClass(media, approach, id, view.eye());
    }

    private static void assertArrival(ShipTravelMedia.ArrivalArtwork artwork, ShipTravelMedia.Quad shared,
                                      int captionEntry, float width) {
        assertEquals(captionEntry, artwork.captionEntry());
        assertEquals(128, artwork.planet().width());
        assertEquals(256, artwork.caption().width());
        var scaled = artwork.approachQuad(shared);
        assertEquals(width, scaled.topRight().x() - scaled.topLeft().x(), .0001f);
        assertEquals(width, scaled.topLeft().z() - scaled.bottomLeft().z(), .0001f);
        assertEquals(shared.topLeft().x() + shared.bottomRight().x(),
                scaled.topLeft().x() + scaled.bottomRight().x(), .0001f);
        assertEquals(shared.topLeft().y(), scaled.topLeft().y(), .0001f);
        assertEquals(shared.topLeft().z() + shared.bottomRight().z(),
                scaled.topLeft().z() + scaled.bottomRight().z(), .0001f);
    }

    private static void checkClass(ShipTravelMedia media, ShipTravelMedia.Variant approach, int id, Vector3f eye) {
        int[] pointCounts = {39, 49, 42};
        int[] quadCounts = {24, 48, 30};
        var rig = media.rig(id);
        var geometry = media.canopyGeometry(id).orElseThrow();
        assertEquals(pointCounts[id - 531], geometry.points().size());
        assertEquals(quadCounts[id - 531], geometry.quads().size());
        var mesh = rig.mesh();
        var before = approach.actor(0, id);
        var after = approach.actor(93, id);
        float[] vertices = new float[mesh.positions().length];
        float[] normals = new float[mesh.normals().length];
        Rac1AnimationEvaluator.pose(mesh, before.skinMatrices(), vertices, normals);
        float[] first = vertices.clone();
        Rac1AnimationEvaluator.pose(mesh, after.skinMatrices(), vertices, normals);
        assertTrue(vertices.length > 100 && !java.util.Arrays.equals(first, vertices));
        for (float v : vertices) assertTrue(Float.isFinite(v));
        assertEquals(rig.classScale() * (55f / 56), after.scale());
        var socket = ShipTravelScene.matrix(after.canopy());
        assertEquals(1, socket.getColumn(0, new org.joml.Vector4f()).length(), .002);
        for (float uv : ShipTravelEffects.environmentUv(socket, eye, geometry)) {
            assertTrue(Float.isFinite(uv));
        }
    }
}
