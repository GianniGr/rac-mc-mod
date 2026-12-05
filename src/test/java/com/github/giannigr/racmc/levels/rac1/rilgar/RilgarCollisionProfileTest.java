package com.github.giannigr.racmc.levels.rac1.rilgar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class RilgarCollisionProfileTest {
    @Test
    void oldOriginalAdmissionDoesNotPrepareLifts() throws Exception {
        var old = RilgarCollisionProfile.ORIGINAL;
        var district = RilgarCollisionProfile.DISTRICT;
        assertEquals(old.level(), district.level());
        assertEquals(old.digests(), district.digests());
        assertEquals(old.footprint(), district.footprint());
        assertNotEquals(old.version(), district.version());
        assertTrue(RilgarCollisionProfile.prepareLifts(old, null, null).isEmpty());
    }
}
