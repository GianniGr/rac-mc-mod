package com.github.giannigr.racmc.games.rac1.asset.hoverboard;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Fully verified in-place reads of both supported releases, no output media. */
class RealDiscHoverboardTest {
    @TempDir Path temp;

    @Test void ntsc() throws Exception { read("RACMC_P118_NTSC", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() throws Exception { read("RACMC_P118_PAL", Rac1DiscRevision.PAL_V2_00); }

    private void read(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank());
        var path = Path.of(selection).toAbsolutePath().normalize();
        var validator = new Rac1DiscValidator();
        try (var media = new Rac1MediaManager(validator, temp.resolve("hoverboard-test.properties"))) {
            var profile = validator.catalog().profiles().stream()
                    .filter(candidate -> candidate.revision() == revision).findFirst().orElseThrow();
            var key = Rac1DiscIdentity.key(revision, profile);
            assertThrows(IOException.class, () -> media.lease(path, key));
            media.select(path);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (media.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
            assertTrue(media.isReady(), "Full-image verification did not pass");
            try (var lease = media.lease(path, key)) {
                assertEquals(revision, lease.revision());
                var board = HoverboardMedia.load(lease);
                var model = assertNotNullArt(board);
                var bounds = Rac1ImportedItemPose.bounds(Rac1ImportedItemPose.sample(model, 0, 0).positions());
                assertNotNull(bounds);
                assertEquals(0.797, 0.75 * (bounds[3] - bounds[0]), 0.01);
                assertEquals(0.460, 0.75 * (bounds[5] - bounds[2]), 0.01);
                assertEquals(0.111, 0.75 * (bounds[4] - bounds[1]), 0.01);
                for (int slot = 0; slot < model.animations().length; slot++) {
                    var sequence = model.animations()[slot];
                    assertEquals("sequence_" + slot, sequence.name());
                    assertEquals(slot != 0, sequence.loop());
                }
                assertEquals(3, board.clips().size());
                checkCue(board, HoverboardMedia.Cue.HUM, 28, 1094 * 28);
                checkCue(board, HoverboardMedia.Cue.PICKUP, -1, 745 * 28);
                checkCue(board, HoverboardMedia.Cue.BOOST, 56, 773 * 28);
                assertEquals(1, media.completedAttempts());
                media.invalidateLeases();
                assertThrows(IOException.class, () -> HoverboardMedia.load(lease));
            }
        }
    }

    private static com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset assertNotNullArt(HoverboardMedia board) {
        var model = board.art();
        assertNotNull(model, "Production importer did not admit original class 439");
        assertEquals(439, model.classNumber());
        assertEquals(1, model.textures().length);
        assertTrue(model.textures()[0].width() > 0 && model.textures()[0].height() > 0);
        return model;
    }

    private static void checkCue(HoverboardMedia board, HoverboardMedia.Cue cue, int start, int end) {
        var clip = board.clips().get(cue);
        assertNotNull(clip, cue.name());
        assertEquals(start, clip.loopStart());
        assertEquals(end, clip.loopEnd());
        var signal = ByteBuffer.wrap(clip.pcm()).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(end * 2, signal.remaining());
        int peak = 0;
        while (signal.hasRemaining()) peak = Math.max(peak, Math.abs((int) signal.getShort()));
        assertTrue(peak > 128, cue.name() + " has non-silent decoded samples");
    }
}
