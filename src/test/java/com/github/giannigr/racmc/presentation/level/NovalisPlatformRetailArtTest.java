package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisLevelImporter;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.HashSet;
import java.util.stream.Collectors;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verified original client-local geometry and re-anchoring without a Minecraft client or GL. */
class NovalisPlatformRetailArtTest {
    @TempDir Path temp;

    @Test
    void ntscPlatformPresentationInputs() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palPlatformPresentationInputs() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    @Test
    void fallbackRequiresUnavailableOrUnregisteredCurrentArtwork() {
        assertTrue(NovalisPlatformClient.drawsFallback(NovalisLevelDisplay.Status.PREPARING, true));
        assertTrue(NovalisPlatformClient.drawsFallback(NovalisLevelDisplay.Status.UNAVAILABLE, true));
        assertTrue(NovalisPlatformClient.drawsFallback(NovalisLevelDisplay.Status.STALE, true));
        assertTrue(NovalisPlatformClient.drawsFallback(NovalisLevelDisplay.Status.READY, false));
        assertFalse(NovalisPlatformClient.drawsFallback(NovalisLevelDisplay.Status.READY, true));
    }

    @Test
    void trackedBoundsDriveFrustumAndDepthAtTheNewPose() {
        var rest = new NovalisLevelScene.Part(0, new AABB(0, 0, 0, 1, 1, 1),
                Rac1LevelVisibility.ALWAYS_VISIBLE, 0);
        var pose = new NovalisPlatformRenderPose(1, Map.of(0, new NovalisPlatformRenderPose.Anchor(1, Vec3.ZERO)));
        var view = NovalisLevelView.from(Vec3.ZERO, new Vec3(0, 0, 1), 8, new Matrix4d(), null,
                box -> box.minZ > 2);
        pose.sample(Map.of(1, new Vec3(0, 0, 4)), placement -> false);
        var moved = pose.atTrackedPose(rest);
        assertFalse(view.sees(rest));
        assertTrue(view.sees(moved));
        var intervening = new AABB(0, 0, 2, 1, 1, 3);
        assertTrue(view.depth(rest.bounds()) < view.depth(intervening));
        assertTrue(view.depth(moved.bounds()) > view.depth(intervening));
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete media validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                var art = NovalisLevelImporter.load(lease);
                var scene = NovalisLevelScene.prepare(art, NovalisLevelDisplay.sourceToWorld(),
                        NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
                var driven = art.instances().stream().filter(i -> NovalisPlatformRenderPose.matches(i) != null)
                        .collect(Collectors.groupingBy(i -> i.id()));
                assertEquals(PlatformRoute.ALL.size(), driven.size());
                var enrolled = new HashSet<>(driven.keySet());
                enrolled.addAll(WaterworksStones.ROWS);
                assertEquals(enrolled.size(), scene.movingAnchors().size());
                for (var route : PlatformRoute.ALL) {
                    var drawn = new NovalisPlatformRenderPose(scene.parts().size(), scene.movingAnchors());
                    assertEquals(enrolled, drawn.originalPlacements());
                    var instances = driven.get(route.placement());
                    assertEquals(1, instances.size());
                    var instance = instances.getFirst();
                    var mesh = art.scenery().get(instance.key());
                    assertNotNull(mesh);
                    assertFalse(mesh.faces().isEmpty());
                    var original = instance.transform();
                    var pivot = NovalisLevel.sourceToWorld(original.x(), original.y(), original.z());
                    assertTrue(pivot.distanceTo(route.stops().getFirst()) < .06,
                            "Source pivot and native home differ for placement " + route.placement());
                    var admission = scene.movingAnchors().entrySet().stream()
                            .filter(entry -> entry.getValue().placement() == route.placement()).findFirst().orElseThrow();
                    var anchor = admission.getValue();
                    assertTrue(pivot.distanceToSqr(anchor.authoredPivot()) < 1E-12);
                    var part = scene.parts().get(admission.getKey());
                    int drawnFaces = scene.pages().stream().flatMap(page -> page.spans().stream())
                            .filter(span -> span.part() == part).mapToInt(span -> span.count() / 3).sum();
                    assertEquals(mesh.faces().size(), drawnFaces, "Resident geometry must be packed once");
                    assertTrue(drawn.moves(part), "Owned platform must be excluded from static batching");
                    drawn.sample(Map.of(), placement -> false);
                    assertEquals(part, drawn.atTrackedPose(part), "Rest art covers first tracking");
                    var far = route.stops().getLast();
                    drawn.sample(Map.of(route.placement(), far), placement -> false);
                    var offset = drawn.offset(part);
                    assertTrue(pivot.add(offset).distanceToSqr(far) < 1E-12);
                    var moved = drawn.atTrackedPose(part);
                    assertTrue(part.bounds().getCenter().add(offset).distanceToSqr(moved.bounds().getCenter()) < 1E-12);
                    assertEquals(part.visibilityBit(), moved.visibilityBit());
                    assertEquals(part.drawDistance(), moved.drawDistance());
                    drawn.sample(Map.of(), placement -> false);
                    assertNull(drawn.atTrackedPose(part), "Known bodies must not leave a rest ghost after tracking ends");
                }
                var stones = NovalisWaterworksMedia.read(lease).stones();
                for (var stone : stones.stones()) {
                    var binding = scene.movingAnchors().entrySet().stream()
                            .filter(entry -> entry.getValue().placement() == stone.placement()).findFirst().orElseThrow();
                    var drawn = new NovalisPlatformRenderPose(scene.parts().size(), scene.movingAnchors());
                    var part = scene.parts().get(binding.getKey());
                    assertTrue(stone.home().distanceToSqr(binding.getValue().authoredPivot()) < 1E-12);
                    drawn.sample(Map.of(), WaterworksStones.ROWS::contains);
                    assertNull(drawn.atTrackedPose(part), "Marker-only art appeared before pose tracking");
                    drawn.sample(Map.of(stone.placement(), stone.home().add(0, -15, 0)), WaterworksStones.ROWS::contains);
                    assertTrue(drawn.offset(part).distanceToSqr(new Vec3(0, -15, 0)) < 1E-12);
                    drawn.sample(Map.of(), WaterworksStones.ROWS::contains);
                    assertNull(drawn.atTrackedPose(part), "Unloaded stone left a visible pose behind");
                }
                lease.checkValid();
            }
        }
    }
}
