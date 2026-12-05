package com.github.giannigr.racmc.levels.rac1.kerwan;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KerwanMovementAdmissionTest {
    private static final NovalisCollisionIdentity MEASURED = new NovalisCollisionIdentity(2,
            "a5f2248fd0cce7379fd52b6717e83d4e4224762b9fa59526b3570751bb276290");

    @Test
    void sharedTravelUsesTheAdmittedLevelProfileAndDigest() {
        var noLocalMedia = new IOException("fixture has no media");
        assertSame(noLocalMedia, assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(
                () -> { throw noLocalMedia; }, Map.of(KerwanLevel.LEVEL, MEASURED))),
                "The supported identity reaches media verification");
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(
                () -> null, Map.of(KerwanLevel.LEVEL, MEASURED)));

        NovalisCollisionMedia.Source unexpected = () -> {
            throw new AssertionError("An unsupported identity must fail before media is opened");
        };
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(
                unexpected, Map.of(NovalisLevel.LEVEL, MEASURED)));
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(
                unexpected, Map.of(KerwanLevel.LEVEL, NovalisCollisionIdentity.NATIVE)));
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(
                unexpected, Map.of(KerwanLevel.LEVEL, new NovalisCollisionIdentity(2, "f".repeat(64)))));
    }
}
