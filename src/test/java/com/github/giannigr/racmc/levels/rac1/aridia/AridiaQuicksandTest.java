package com.github.giannigr.racmc.levels.rac1.aridia;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AridiaQuicksandTest {
    @Test
    void allowsOneEarlyJumpAndSinksWithTimeOrDepth() {
        var sinking = new AridiaQuicksand.Exposure(400, -1);
        assertTrue(sinking.canJump(414));
        assertFalse(sinking.canJump(415));
        assertFalse(new AridiaQuicksand.Exposure(400, 401).canJump(402));
        assertFalse(sinking.sunk(430, 1.99));
        assertTrue(sinking.sunk(431, 1.99));
        assertTrue(sinking.sunk(402, 2.01));
    }
}
