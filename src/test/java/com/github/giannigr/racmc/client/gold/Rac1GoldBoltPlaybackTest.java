package com.github.giannigr.racmc.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class Rac1GoldBoltPlaybackTest {
    @Test
    void duplicateTokensAndLateEndsDoNotReplayTheScene() {
        var client = new Rac1GoldBoltPlayback();
        assertFalse(client.acceptStage(0));
        assertTrue(client.acceptStage(24));
        assertFalse(client.acceptStage(24));
        client.endStage(23);
        assertFalse(client.acceptStage(23));
        client.endStage(25);
        assertFalse(client.acceptStage(25));
        assertTrue(client.acceptStage(26));
        assertFalse(client.banner(0));
    }

    @Test
    void contextChangeClearsBannerButOnlyReconnectResetsTheReplayWatermark() {
        var client = new Rac1GoldBoltPlayback();
        assertTrue(client.acceptStage(Long.MAX_VALUE));
        client.showBanner(14);
        client.clearBanner();
        assertFalse(client.banner(14));
        assertFalse(client.acceptStage(Long.MAX_VALUE));
        client.disconnect();
        assertFalse(client.banner(14));
        assertTrue(client.acceptStage(1));
    }

    @Test
    void fallbackAcknowledgementHasBoundedLifetime() {
        var client = new Rac1GoldBoltPlayback();
        client.showBanner(100);
        assertFalse(client.banner(99));
        assertTrue(client.banner(100));
        assertTrue(client.banner(2_000_000_099L));
        assertFalse(client.banner(2_000_000_100L));
        client.showBanner(5_000_000_100L);
        client.clearBanner();
        assertFalse(client.banner(5_000_000_100L));
    }

    @Test
    void lateReceiptSeeksAndTickCorrectionsCannotReplayOrExtendAuthoredTime() {
        assertEquals(26, Rac1GoldBoltStageClock.ageAtReceipt(100, 126));
        assertEquals(0, Rac1GoldBoltStageClock.ageAtReceipt(100, 98));
        assertEquals(132, Rac1GoldBoltStageClock.ageAtReceipt(100, 232));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(100, 233));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(0, Long.MAX_VALUE));
        assertEquals(133, Rac1GoldBoltStageClock.ageAtReceipt(-1, 200));
        var clock = new Rac1GoldBoltStageClock(100, 26);
        assertEquals(26.5f, clock.age(126, .5f));
        assertEquals(26.5f, clock.age(122, .9f));
        assertEquals(30, clock.age(130, Float.NaN));
        assertEquals(133, clock.age(233, 0));
        assertEquals(133, clock.age(210, 0));
    }
}
