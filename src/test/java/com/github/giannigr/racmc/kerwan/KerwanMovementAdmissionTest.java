package com.github.giannigr.racmc.kerwan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import org.junit.jupiter.api.Test;

class KerwanMovementAdmissionTest {
    private static final NovalisCollisionIdentity MEASURED = new NovalisCollisionIdentity(2,
            "a5f2248fd0cce7379fd52b6717e83d4e4224762b9fa59526b3570751bb276290");

    @Test
    void combinedEnrollmentRequiresTheExactKerwanLevelProfileAndDigest() {
        assertTrue(KerwanWallJumpEnrollment.matches(KerwanLevel.LEVEL, KerwanLevel.ORIGINAL_COLLISION, MEASURED));
        assertFalse(KerwanWallJumpEnrollment.matches(KerwanLevel.LEVEL, KerwanLevel.BAKED_COLLISION, MEASURED));
        assertFalse(KerwanWallJumpEnrollment.matches(NovalisLevel.LEVEL, KerwanLevel.ORIGINAL_COLLISION, MEASURED));
        assertFalse(KerwanWallJumpEnrollment.matches(
                KerwanLevel.LEVEL, KerwanLevel.ORIGINAL_COLLISION, NovalisCollisionIdentity.NATIVE));
        assertFalse(KerwanWallJumpEnrollment.matches(
                KerwanLevel.LEVEL, KerwanLevel.ORIGINAL_COLLISION, new NovalisCollisionIdentity(2, "f".repeat(64))));
    }
}
