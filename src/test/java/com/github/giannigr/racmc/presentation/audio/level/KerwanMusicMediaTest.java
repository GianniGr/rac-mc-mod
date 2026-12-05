package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** R42's independent samples, digests and physical crossings, through the verified client loader. */
class KerwanMusicMediaTest {
    private static final int[] SAMPLES = {
            313_628, 10_192_028, 313_628, 5_644_828, 78_428, 2_587_228, 264_908, 264_880, 264_880
    };
    private static final int[] ONSETS = {262, 240, 241, 241, 261, 238, 3042, 226, 262};
    private static final String[] PCM_SHA256 = {
            "534c3cf1aa1a9b2993c178baa87cdbd0a26df16dac50234c84c3656fea57d6e5",
            "2f9db69b991f87d715d28846940f3b3a5bffc20f32c94c13dd75a286ee7e7469",
            "c52b0c736124f7b291e061f1b48ded6126796f95eb7e63b8183307b767a4e1f2",
            "9d9b0b75f24a655f176c745c65d2168fda5a0420c1dbd2f28ed6590f275bf537",
            "104d51ff12002d240cd9ed4e125fdd1d7b5ccc7ad8b2da547a81083599900de0",
            "82d6c7869099e37e0bc1ecdc4760d31cabc2ba3bd75580fd8ae386f37d4e87e7",
            "f4aa441aa6cbd534e864ec61e7a60f92a643a8f410cf3f8877c9a3be2a11cb78",
            "d08548d0f314f17aed4306bdb64dd1d36517bb8d9848782354584d1001897a95",
            "365aac8072183e2f0debf1d6cdf33c23e59619737083398b9d39764644177772"
    };
    private static final NovalisMusicBox.Request A = new NovalisMusicBox.Request(0, 8);
    private static final NovalisMusicBox.Request B = new NovalisMusicBox.Request(2, 6);

    @TempDir Path temp;

    @Test
    void ntscMatchesSurveyedBankAndCrossings() throws Exception {
        verify("RACMC_KERWAN_MUSIC_NTSC", Rac1DiscRevision.NTSC_U_V1_00,
                "8e70f46f6a8a93d54e6ec3ab2eb5622d750a870a227657a9591f4e60a681166e");
    }

    @Test
    void palMatchesSurveyedBankAndCrossings() throws Exception {
        verify("RACMC_KERWAN_MUSIC_PAL", Rac1DiscRevision.PAL_V2_00,
                "22f1cb4a4e85d9fa730d1a259286440576af594e8af470f0ae30d302a40dbd7e");
    }

    @Test
    void rejectsMovedTruncatedOrUnexpectedTrackSectorsBeforeMediaReads() throws Exception {
        int first = 1_555_889;
        long headerAt = 1_911_092L * 2048;
        var table = ByteBuffer.allocate(15 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int lba : new int[] {first, 1_555_977, 1_558_821, 1_558_909, 1_560_485, 1_560_507,
                1_561_229, 1_561_303, 1_561_377}) {
            table.putInt(lba);
        }
        assertEquals(9, KerwanMusicMedia.trackOffsets(table, first, headerAt).length);
        assertThrows(IOException.class, () -> KerwanMusicMedia.trackOffsets(table, first, (first + 1L) * 2048));
        table.putInt(9 * Integer.BYTES, first);
        assertThrows(IOException.class, () -> KerwanMusicMedia.trackOffsets(table, first, headerAt));
        table.putInt(9 * Integer.BYTES, 0).putInt(Integer.BYTES, -1);
        assertThrows(IOException.class, () -> KerwanMusicMedia.trackOffsets(table, first, headerAt));
    }

    @Test
    void admitsOnlyTheSurveyedSoundRowsAndExactWalkingRequests() throws Exception {
        int sounds = 0xa0, table = 0xd20, data = 0xf00;
        var gameplay = ByteBuffer.allocate(0xf40).order(ByteOrder.LITTLE_ENDIAN);
        gameplay.putInt(0x0c, sounds).putInt(0x54, table).putInt(0x58, data).putInt(sounds, 22);
        int first = sounds + 0x10 + 20 * 0x90;
        gameplay.putShort(sounds + 0x10, (short) 3).putShort(sounds + 0xa0, (short) 3);
        for (int i = 0; i < 2; i++) {
            int row = first + i * 0x90, pvar = 54 + i, offset = 32 - i * 16;
            gameplay.putShort(row, (short) 6).putInt(row + 8, pvar).putFloat(row + 0x40, i * 10);
            gameplay.putFloat(row + 0x50, 1).putFloat(row + 0x64, 1).putFloat(row + 0x78, 1);
            gameplay.putInt(table + pvar * 8, offset).putInt(table + pvar * 8 + 4, 16);
            gameplay.putInt(data + offset + 4, 2).putShort(data + offset + 12, (short) 8)
                    .putShort(data + offset + 14, (short) 6);
        }
        var boxes = KerwanMusicMedia.boxes(gameplay);
        assertEquals(2, boxes.size());
        assertEquals(world(0, 0, 0), boxes.getFirst().center());
        assertEquals(world(10, 0, 0), boxes.getLast().center());
        walkBothWays(boxes, world(-2, 0, 0), world(0, 0, 0), world(2, 0, 0));

        int firstParameters = data + 32;
        gameplay.putShort(firstParameters + 12, (short) -1);
        assertThrows(IOException.class, () -> KerwanMusicMedia.boxes(gameplay));
        gameplay.putShort(firstParameters + 12, (short) 8).putInt(firstParameters + 4, 4);
        assertThrows(IOException.class, () -> KerwanMusicMedia.boxes(gameplay));
        gameplay.putInt(firstParameters + 4, 2).putInt(firstParameters + 8, 1);
        assertThrows(IOException.class, () -> KerwanMusicMedia.boxes(gameplay));
        gameplay.putInt(firstParameters + 8, 0).putInt(first + 8, 55);
        assertThrows(IOException.class, () -> KerwanMusicMedia.boxes(gameplay));
        gameplay.putInt(first + 8, 54).putShort(sounds + 0xa0, (short) 0);
        assertThrows(IOException.class, () -> KerwanMusicMedia.boxes(gameplay));
    }

    private void verify(String setting, Rac1DiscRevision revision, String tableHash) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                var bank = KerwanMusicMedia.readBank(lease);
                var tableDigest = MessageDigest.getInstance("SHA-256");
                tableDigest.update(bank.trackTable().duplicate());
                assertEquals(tableHash, HexFormat.of().formatHex(tableDigest.digest()));
                var score = KerwanMusicMedia.read(lease);
                assertEquals(0, score.openingTrack());
                assertEquals(Set.of(0, 1, 2, 3, 6, 8), score.pcm().keySet(), "No train music in the route player");
                for (int slot = 0; slot < SAMPLES.length; slot++) {
                    var pcm = score.pcm().get(slot);
                    if (pcm == null) pcm = KerwanMusicMedia.readTrack(lease, bank, slot);
                    assertEquals(SAMPLES[slot] * 2, pcm.length, "Slot " + slot);
                    int onset = 0;
                    while (onset < pcm.length && pcm[onset] == 0 && pcm[onset + 1] == 0) onset += 2;
                    assertEquals(ONSETS[slot], onset / 2, "Slot " + slot);
                    assertEquals(PCM_SHA256[slot],
                            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pcm)), "Slot " + slot);
                }
                long loopOffset = bank.trackOffsets()[1];
                byte[] loopHeader = lease.readBytes(loopOffset, NovalisVag.HEADER_BYTES);
                assertThrows(IOException.class, () -> NovalisVag.bodyBytes(loopHeader),
                        "The L03 loop must not enlarge the existing L01 reader");
                verifyLoop(score);
                verifyCrossings(score.boxes());
                lease.checkValid();
            }
        }
    }

    private static void verifyLoop(NovalisMusicScore score) throws Exception {
        try (var stream = score.main(0, true); var loop = score.main(0, false)) {
            assertEquals(44_100, stream.getFormat().getSampleRate());
            assertEquals(1, stream.getFormat().getChannels());
            assertFalse(stream.getFormat().isBigEndian());
            assertEquals(PCM_SHA256[0], streamHash(stream, SAMPLES[0] * 2));
            assertEquals(PCM_SHA256[1], streamHash(stream, SAMPLES[1] * 2));
            assertEquals(streamHash(loop, 2048), streamHash(stream, 2048),
                    "Loop restarts at sample zero without restarting the intro");
        }
    }

    private static String streamHash(AudioStream stream, int byteCount) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        while (byteCount > 0) {
            int amount = Math.min(64 * 1024, byteCount);
            var samples = stream.read(amount);
            assertEquals(amount, samples.remaining());
            digest.update(samples);
            byteCount -= amount;
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void verifyCrossings(List<NovalisMusicBox> boxes) {
        assertEquals(2, boxes.size());
        var first = boxes.getFirst();
        var second = boxes.getLast();
        assertEquals(0, new Vec3(-20.335548, 63.022043, -30.165159).distanceTo(first.center()), 1e-5);
        assertEquals(0, new Vec3(-81.265461, 69.214284, -22.833124).distanceTo(second.center()), 1e-5);
        // R42's west threshold at the native route's supported Y 60.5.
        walkBothWays(boxes, world(237.25, 143, 48.5), world(236.5, 143, 48.5), world(235, 143, 48.5));
        // The second box is beyond the playable slice, but its source orientation is checked here.
        walkBothWays(boxes, world(154.961349, 131.953308, 60.119045), second.center(),
                world(154.961349, 134.453308, 60.119045));
    }

    private static void walkBothWays(List<NovalisMusicBox> boxes, Vec3 a, Vec3 inside, Vec3 b) {
        var route = new NovalisMusicRoute(boxes);
        assertNull(route.sample(a).request());
        assertNull(route.sample(inside).request());
        assertEquals(B, route.sample(b).request());
        assertNull(route.sample(inside).request());
        assertEquals(A, route.sample(a).request());
        route.reset();
        assertNull(route.sample(a).request());
        assertNull(route.sample(b).request(), "Outside endpoints do not synthesize an inside sample");
        assertNull(route.sample(inside).request());
        var relocation = route.sample(b.add(6, 0, 0));
        assertTrue(relocation.relocated());
        assertNull(relocation.request(), "Relocation clears the armed box");
    }

    private static Vec3 world(double x, double y, double z) {
        return KerwanLevel.sourceToWorld(x, y, z);
    }
}
