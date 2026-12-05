package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import java.nio.file.Path;
import java.time.Duration;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisCrankSceneTest {
    @TempDir Path temp;
    @Test
    void allFiveDrawsUseTheSameMovedPivotBasisAndBoundsAsTheAcceptedTrack() {
        var local = new Bounds(-.85, -.75, -6.9, 1.45, 2.8, .45);
        var origin = new Vec3(-120, 20, 104);
        for (var receiver : NovalisMechanismTracks.RECEIVERS) {
            var binding = NovalisCrankRenderPose.Binding.from(receiver.placement(), local, new Matrix4d());
            assertEquals(receiver.crankPlacement(), binding.crank());
            var part = new NovalisLevelScene.Part(receiver.placement(),
                    NovalisLevelScene.worldBounds(local, binding.rest()), Rac1LevelVisibility.ALWAYS_VISIBLE, 0);
            for (double progress : new double[] {0, .5, 1}) {
                var accepted = receiver.track().sample(progress);
                var moved = binding.moved(progress, 0);
                var draw = NovalisCrankRenderPose.transform(part, binding, moved, origin);
                for (var point : new Vec3[] {new Vec3(-.84, -.74, -6.89), new Vec3(1.44, 2.79, .44),
                        Vec3.ZERO}) {
                    var restPoint = binding.rest().transformPosition(new Vector3d(point.x, point.y, point.z));
                    var gpuPoint = draw.transform().transformPosition(new Vector3f(
                            (float) (restPoint.x - origin.x), (float) (restPoint.y - origin.y),
                            (float) (restPoint.z - origin.z)));
                    var presented = new Vec3(gpuPoint.x + origin.x, gpuPoint.y + origin.y, gpuPoint.z + origin.z);
                    assertTrue(presented.distanceTo(accepted.transform(point)) < 1e-4);
                    assertTrue(draw.part().bounds().contains(presented));
                }
                if (progress != 0) assertNotEquals(part.bounds(), draw.part().bounds());
            }
        }
    }

    @Test
    void rotationDoesNotCullTheRemoteGateByItsRestBounds() {
        var local = new Bounds(-.85, -.75, -6.9, 1.45, 2.8, .45);
        var binding = NovalisCrankRenderPose.Binding.from(672, local, new Matrix4d());
        var part = new NovalisLevelScene.Part(0, NovalisLevelScene.worldBounds(local, binding.rest()),
                Rac1LevelVisibility.ALWAYS_VISIBLE, 0);
        var moved = NovalisCrankRenderPose.transform(part, binding, binding.moved(1, 0), Vec3.ZERO).part();
        double newSpace = (part.bounds().minZ + moved.bounds().minZ) / 2;
        var view = NovalisLevelView.from(new Vec3(-6, 70, 0), new Vec3(0, 0, 1), 8, new Matrix4d(), null,
                box -> box.minZ < newSpace);
        assertFalse(view.sees(part));
        assertTrue(view.sees(moved));
    }

    @Test
    void ntscProductionVisitPacksTheCrankParts() throws Exception {
        verifyVisit("RACMC_NOVALIS_LEVEL_NTSC");
    }

    @Test
    void palProductionVisitPacksTheCrankParts() throws Exception {
        verifyVisit("RACMC_NOVALIS_LEVEL_PAL");
    }

    private void verifyVisit(String setting) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady());
            var scene = Rac1LevelDisplay.prepare(NovalisLevelDisplay.PRESENTATION, media,
                    media.configuredPath().orElseThrow(), media.generation());
            assertNotNull(scene.crankArt());
            assertNotNull(scene.crankAudio());
            assertEquals(2, scene.staticCranks().size());
            assertEquals(7, scene.crankParts().size());
            for (var entry : scene.crankParts().entrySet()) {
                var part = scene.parts().get(entry.getKey());
                int drawnFaces = scene.pages().stream().flatMap(page -> page.spans().stream())
                        .filter(span -> span.part() == part).mapToInt(span -> span.count() / 3).sum();
                var instance = scene.crankArt().instances().stream()
                        .filter(candidate -> candidate.id() == entry.getValue().placement()).findFirst().orElseThrow();
                assertEquals(scene.crankArt().meshes().get(instance.key()).faces().size(), drawnFaces);
            }
        }
    }
}
