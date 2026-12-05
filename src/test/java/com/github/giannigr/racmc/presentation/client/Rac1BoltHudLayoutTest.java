package com.github.giannigr.racmc.presentation.client;

import java.util.Map;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Rac1BoltHudLayoutTest {
    @Test void confirmedZeroAndFullLongHaveLocaleAwareDigits() {
        assertNull(Rac1BoltHudLayout.importedGoldDigits(OptionalLong.empty()));
        assertNull(Rac1BoltHudLayout.importedGoldDigits(OptionalLong.of(-1)));
        assertEquals("0", Rac1BoltHudLayout.importedGoldDigits(OptionalLong.of(0)));
        assertEquals("9223372036854775807", Rac1BoltHudLayout.importedGoldDigits(OptionalLong.of(Long.MAX_VALUE)));
        assertTrue(Rac1BoltHudLayout.goldDigits(OptionalLong.empty(), "en_us").isEmpty());
        assertTrue(Rac1BoltHudLayout.goldDigits(OptionalLong.of(-1), "en_us").isEmpty());
        assertEquals("0", Rac1BoltHudLayout.goldDigits(OptionalLong.of(0), "en_us").orElseThrow());
        assertEquals("9,223,372,036,854,775,807",
                Rac1BoltHudLayout.goldDigits(OptionalLong.of(Long.MAX_VALUE), "en_us").orElseThrow());
        assertEquals("9.223.372.036.854.775.807",
                Rac1BoltHudLayout.goldDigits(OptionalLong.of(Long.MAX_VALUE), "de_de").orElseThrow());
    }

    @Test void retailCompanionMatchesScaleAndRightEdgeAndOnlyShrinksWithinItsOwnSlot() {
        for (int top : new int[]{10, 18}) {
            var regular = Rac1BoltHudLayout.importedRow(320, top, 13);
            var gold = Rac1BoltHudLayout.importedCompanion(320, 42, top, 13, "0", 1);
            assertNotNull(gold);
            assertEquals(regular.right(), gold.right());
            assertEquals(regular.bottom() + 1, gold.top());
            assertEquals(.5F, gold.scale());
            assertEquals(13, gold.slide());
            assertTrue(gold.top() + 32 * gold.scale() <= 42);
            assertNull(Rac1BoltHudLayout.importedCompanion(320, (int) gold.top(), top, 13, "0", 1));

            var digits = Long.toString(Long.MAX_VALUE);
            var cramped = Rac1BoltHudLayout.importedCompanion(110, 30, top, 13, digits, 1);
            var opening = Rac1BoltHudLayout.importedCompanion(110, 30, top, 13, digits, .25F);
            assertNotNull(cramped);
            assertTrue(cramped.scale() < .5F);
            assertEquals(cramped.scale(), opening.scale());
            assertEquals(104, cramped.right());
            assertEquals(13 * digits.length(), cramped.slide());
            assertTrue(cramped.right() - (80 + cramped.slide()) * cramped.scale() >= -.001F);
            assertTrue(cramped.top() + 32 * cramped.scale() <= 30.001F);
        }
    }

    @Test void importedRowsUseActualRegionalBottomAndRightEdgeAtEverySlide() {
        for (int panelTop : new int[]{10, 18}) {
            for (int slide : new int[]{0, 8, 16, 304}) {
                var normal = Rac1BoltHudLayout.importedRow(200, panelTop, slide);
                assertEquals(154 - slide * .5F, normal.left());
                assertEquals(194, normal.right());
                var gold = Rac1BoltHudLayout.below(normal, new Rac1BoltHudLayout.Row(0, 0, 200, 36),
                        true, 220, 9);
                assertNotNull(gold);
                assertEquals((panelTop + 32) * .5F + 1, gold.y());
                assertEquals(normal.right(), gold.x() + 221 * gold.scale(), .001);
                assertTrue(gold.x() >= 0);
                assertTrue(gold.y() + 10 * gold.scale() <= 36);
            }
        }
    }

    @Test void crampedNativeFallbackFitsBothFullLabelsWithoutTouchingTheScene() {
        var fallback = Rac1BoltHudLayout.nativeWallet(72, 16, 4, 137, 9);
        assertNotNull(fallback);
        var gold = Rac1BoltHudLayout.below(fallback.row(), fallback.bounds(), true, 198, 9);
        assertNotNull(gold);
        assertEquals(fallback.row().bottom() + 1, gold.y());
        assertEquals(fallback.row().right(), gold.x() + 199 * gold.scale(), .001);
        assertTrue(gold.x() >= fallback.bounds().left());
        assertTrue(gold.y() + 10 * gold.scale() <= fallback.bounds().bottom());
        assertNull(Rac1BoltHudLayout.nativeWallet(72, 1, 0, 137, 9));
    }

    @Test void nativePdaCompanionIsLeftAlignedAndEndsBeforeAmmoAndPrice() {
        var normal = new Rac1BoltHudLayout.Row(10, 44, 80, 54);
        var gold = Rac1BoltHudLayout.below(normal, new Rac1BoltHudLayout.Row(10, 0, 80, 66), false, 210, 9);
        assertNotNull(gold);
        assertEquals(10, gold.x());
        assertEquals(55, gold.y());
        assertTrue(gold.x() + 211 * gold.scale() <= 80);
        assertTrue(gold.y() + 10 * gold.scale() <= 66);
        assertNull(Rac1BoltHudLayout.below(normal, new Rac1BoltHudLayout.Row(10, 0, 80, 55), false, 210, 9));
    }

    @Test void walletSceneAndFooterDoNotIntersectAndMouseUsesThePresentedViewport() {
        for (int sourceHeight : new int[]{416, 448}) {
            for (int width : new int[]{72, 320, 1000}) {
                for (int footerTop : new int[]{16, 99, 500}) {
                    int walletBottom = Rac1BoltHudLayout.commerceTop(footerTop, 9);
                    var scene = Rac1BoltHudLayout.commerceViewport(width, walletBottom, footerTop, sourceHeight);
                    assertTrue(scene.y() >= walletBottom);
                    assertTrue(scene.y() + scene.height() <= footerTop);
                    assertTrue(scene.x() >= 0 && scene.x() + scene.width() <= width);
                    assertEquals(118, scene.sourceX(scene.x() + 118 * scene.scale()), .00001);
                    assertEquals(101, scene.sourceY(scene.y() + 101 * scene.scale()), .00001);
                }
            }
        }
        assertEquals(Rac1BoltHudLayout.commerceViewport(72, 0, 500, 416),
                Rac1BoltHudLayout.commerceViewport(72, 42, 500, 416));
    }

    @Test void pinnedArtFitsOnlyWhenFullPanelHasRoom() {
        var properties = Map.of("digitWidth", 16, "top", 10);
        assertTrue(Rac1BoltHudLayout.fits(properties, 0, 54, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, 0, 53, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, 0, 54, 20));
        assertTrue(Rac1BoltHudLayout.fits(properties, Long.MAX_VALUE, 198, 21));
        assertFalse(Rac1BoltHudLayout.fits(properties, Long.MAX_VALUE, 197, 21));
        assertTrue(Rac1BoltHudLayout.fitsPair(properties, Long.MAX_VALUE, 198, 32, 9));
        assertFalse(Rac1BoltHudLayout.fitsPair(properties, Long.MAX_VALUE, 198, 31, 9));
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
