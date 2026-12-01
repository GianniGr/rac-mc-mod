package com.github.giannigr.racmc.client;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Rac1BoltHudLayoutTest {
    @Test void pinnedArtFitsOnlyWhenFullPanelHasRoom() {
        var properties = Map.of("digitWidth", 16, "top", 10);
        assertTrue(Rac1BoltHudLayout.fits(properties, 0, 54, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, 0, 53, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, 0, 54, 20));
        assertTrue(Rac1BoltHudLayout.fits(properties, Long.MAX_VALUE, 198, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, Long.MAX_VALUE, 197, 21));
    }

    @Test void thirtyIndicesAndOriginalLanguageGrouping() {
        for (int hz : new int[]{50, 60})
            for (long time = -1_000_000_000L; time <= 3_000_000_000L; time += 100_000)
                assertTrue(Rac1BoltHudLayout.frame(time, hz) >= 0 && Rac1BoltHudLayout.frame(time, hz) < 30);
        assertTrue(Rac1BoltHudLayout.dot("de_de"));
        assertTrue(Rac1BoltHudLayout.dot("it_it"));
        for (String code : new String[]{"en_us", "fr_fr", "es_es", "ja_jp"})
            assertFalse(Rac1BoltHudLayout.dot(code));
    }
}
