package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Headless and opt-in. Reports proof metadata only, never audio or the retail source path. */
class RealGoldBoltCueDiscTest {
    private static final Pattern PAL_LINE = Pattern.compile("(?:^| )([A-Za-z]:\\\\.*?\\.iso)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final String MIX_SHA = "1c0417de09a64a64bb6732646636828098765aaaebb954d69733d9f51c724132";

    @TempDir Path temp;

    @Test void ntscVerifiedInPlace() throws Exception {
        var properties = Rac1MediaConfig.read(pointer("RACMC_GOLD_NTSC_PROPERTIES"));
        assertNotNull(properties, "Missing NTSC properties selection");
        verify(properties.path(), Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void palVerifiedInPlace() throws Exception {
        try (var reader = Files.newBufferedReader(pointer("RACMC_GOLD_PAL_POINTER"))) {
            String first = reader.readLine();
            assertNotNull(first, "Missing PAL first-line selection");
            var selection = PAL_LINE.matcher(first.strip().replace("\uFEFF", ""));
            assertTrue(selection.find(), "Invalid PAL first-line selection");
            try {
                verify(Path.of(selection.group(1)), Rac1DiscRevision.PAL_V2_00);
            } catch (InvalidPathException invalid) {
                fail("Invalid PAL retail media path");
            }
        }
    }

    private static Path pointer(String variable) {
        String path = System.getenv(variable);
        assumeTrue(path != null && !path.isBlank(), variable + " not supplied");
        return Path.of(path);
    }

    private void verify(Path selected, Rac1DiscRevision revision) throws Exception {
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        Path unused = temp.resolve("unused-media.properties");
        try (var media = new Rac1MediaManager(validator, unused)) {
            // Same verified-handle admission as media.start(), with only an in-memory path.
            // Unlike select(), this entry does not write the retail path to a properties file.
            var begin = Rac1MediaManager.class.getDeclaredMethod("begin", Path.class, boolean.class);
            begin.setAccessible(true);
            begin.invoke(media, selected.toAbsolutePath().normalize(), false);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() - deadline < 0) Thread.sleep(25);
            assertTrue(media.isReady(), "Full retail admission failed");
            assertEquals(media.bytesTotal(), media.bytesRead());
            String key = revision.label() + "|" + profile.productCode() + "|" + profile.imageSha1();
            try (var lease = media.lease(media.configuredPath().orElseThrow(), key)) {
                assertEquals(revision, lease.revision());
                assertEquals(lease.imageSizeBytes(), media.bytesRead());
                var cue = Rac1GoldBoltCue.read(lease);
                var mix = cue.inspectMix(71);
                assertArrayEquals(mix.pcm(), cue.mix(71));
                assertEquals(11, mix.maxVoices());
                assertEquals(306_166, mix.pcm().length / 2);
                var mixSamples = SoundBytes.view(mix.pcm()).asShortBuffer();
                int firstNonzero = 0;
                while (firstNonzero < mixSamples.limit() && mixSamples.get(firstNonzero) == 0) firstNonzero++;
                assertEquals(226, firstNonzero);
                assertEquals(0, mixSamples.get(528 * 200 - 1));
                String mixHash = SoundBytes.hash(mix.pcm());
                assertEquals(MIX_SHA, mixHash);

                var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(1));
                var level = Rac1LevelData.read(lease, header);
                byte[] bankBytes = level.soundBank(lease);
                var bank = new Rac1SoundBank(bankBytes);
                assertThrows(IOException.class, () -> bank.tone(269));
                assertThrows(IOException.class, () -> bank.tone(64));
                var unchanged = bank.tone(42);
                assertEquals(241, unchanged.grain());
                assertEquals(2632, unchanged.decoded().samples());
                assertTrue(SoundBytes.hash(unchanged.decoded().pcm()).startsWith("5dbed6ca2285690f"));
                var raw = SoundBytes.view(bankBytes);
                int metadata = raw.getInt(8);
                int grains = metadata + raw.getInt(metadata + 0x20);
                int slot63Bend = grains + 297 * 40;
                raw.putInt(slot63Bend + 4, 1);
                assertThrows(IOException.class, () -> Rac1GoldBoltCue.readBank(new Rac1SoundBank(bankBytes)));
                raw.putInt(slot63Bend + 4, 0);
                raw.putInt(grains + 561 * 40 + 4, 0); // Last wait in the first Gold loop.
                assertThrows(IOException.class, () -> Rac1GoldBoltCue.readBank(new Rac1SoundBank(bankBytes)));
                System.out.printf("%s bytes=%d full-sha1=%s starts=40+5 samples=%d firstNonzero=%d peakVoices=%d pcmSHA256=%s%n",
                        revision.label(), media.bytesRead(), profile.imageSha1(), mixSamples.limit(),
                        firstNonzero, mix.maxVoices(), mixHash);
                media.invalidateLeases();
                assertThrows(IOException.class, () -> Rac1GoldBoltCue.read(lease));
            }
        }
        assertFalse(Files.exists(unused));
    }
}
