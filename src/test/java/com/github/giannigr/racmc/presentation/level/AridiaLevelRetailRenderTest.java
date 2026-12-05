package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Packs the actual Aridia presentation without opening a client or a display. */
class AridiaLevelRetailRenderTest {
    @TempDir Path temp;

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P63_NTSC", matches = ".+")
    void ntscPreparesAridiaFromTheCurrentSelection() throws Exception {
        verify("RACMC_P63_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P63_PAL", matches = ".+")
    void palPreparesAridiaFromTheCurrentSelection() throws Exception {
        verify("RACMC_P63_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        var path = Path.of(System.getenv(setting));
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(path);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady());
            assertEquals(revision, media.attemptResult().orElseThrow().revision());

            var profile = AridiaLevelPresentation.PROFILE;
            assertEquals(AridiaLevel.KEY, profile.dimension());
            assertEquals(Rac1ArtLevel.ARIDIA, profile.artLevel());
            long generation = media.generation();
            var scene = Rac1LevelDisplay.prepare(profile, media, path, generation);
            var entry = AridiaLevel.ENTRY;
            var source = scene.worldToSource().transformPosition(new Vector3d(entry.x, entry.y, entry.z));
            var origin = AridiaLevel.SOURCE_ORIGIN;
            assertEquals(0, source.distance(origin.x, origin.y, origin.z), 1e-8);
            assertTrue(scene.parts().size() > 5_000);
            assertFalse(scene.textures().isEmpty());
            assertTrue(scene.pages().stream().allMatch(page -> page.bytes() <= NovalisLevelScene.PAGE_BYTES));
            assertTrue(scene.waterSurfaces().isEmpty());
            assertEquals(2, scene.movingAnchors().size());

            media.invalidateLeases();
            assertThrows(IOException.class, () -> Rac1LevelDisplay.prepare(profile, media, path, generation));
        }
    }
}
