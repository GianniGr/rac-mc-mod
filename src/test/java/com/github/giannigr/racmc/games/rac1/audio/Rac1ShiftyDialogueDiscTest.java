package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in verification with the claimed local retail images; PCM stays within the test JVM. */
class Rac1ShiftyDialogueDiscTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P105_NTSC", matches = ".+")
    void ntscScenes() throws Exception {
        verify("RACMC_P105_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P105_PAL", matches = ".+")
    void palScenes() throws Exception {
        verify("RACMC_P105_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private static void verify(String input, Rac1DiscRevision edition) throws Exception {
        Path iso = Path.of(System.getenv(input)).toAbsolutePath().normalize();
        Path scratch = Path.of(System.getenv("RACMC_P105_EVIDENCE"));
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == edition).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(),
                scratch.resolve("shifty-" + edition.name() + ".properties"))) {
            media.select(iso);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
            while (media.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Owned disc did not reach verified media state");
            try (var lease = media.lease(iso, Rac1DiscIdentity.key(edition, profile))) {
                for (var scene : Rac1ShiftyDialogue.Scene.values()) {
                    for (var language : Rac1ShiftyDialogue.Language.values()) {
                        var clip = Rac1ShiftyDialogue.read(lease, scene, language);
                        assertEquals(scene, clip.scene());
                        assertEquals(44056, clip.sampleRate());
                        assertEquals(scene == Rac1ShiftyDialogue.Scene.OFFER ? 1_550_892 : 992_292,
                                clip.sampleCount());
                        if (language == Rac1ShiftyDialogue.Language.EN) {
                            assertEquals(scene == Rac1ShiftyDialogue.Scene.OFFER
                                            ? "aa911f01a447bf2fb61b83bc243ada888c1d829f8039e01d10103268101adea2"
                                            : "709a4df6a3b6a63718c978b5d71451f48075b0eed8fcf98afd5174a2b2ecbb4f",
                                    SoundBytes.hash(clip.pcm()));
                        }
                        System.out.printf("%s scene %d %s: %d PCM samples at %d Hz%n",
                                edition.name(), scene.id(), language, clip.sampleCount(), clip.sampleRate());
                    }
                }
                media.invalidateLeases();
                assertThrows(IOException.class, () -> Rac1ShiftyDialogue.read(lease,
                        Rac1ShiftyDialogue.Scene.OFFER, Rac1ShiftyDialogue.Language.EN));
            }
        }
    }
}
