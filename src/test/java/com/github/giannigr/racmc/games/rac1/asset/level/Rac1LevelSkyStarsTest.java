package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Fx;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Rgba;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Shell;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Frame;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Position;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Sprite;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

class Rac1LevelSkyStarsTest {
    private static final long SEED = 0x1122334455667788L;

    @Test
    void dispatchesOrderedTwinklesAndMoversAtEachPlanetsShellBoundary() {
        var aridia = visit(ARIDIA, SEED).frame(0);
        assertEquals(2, aridia.beforeShell()); // s0, s1, stars, s2, s3
        assertPopulation(aridia, 246, 10, ARIDIA_TWINKLE, 2);

        var rilgar = visit(RILGAR_RACE_COURSE, SEED).frame(0);
        assertEquals(1, rilgar.beforeShell()); // s0, stars, rotating s1
        assertPopulation(rilgar, 120, 8, TWINKLE, 0);
        assertEquals(0x48, Rac1LevelSkyStars.GS_ADDITIVE_ALPHA);
        assertThrows(UnsupportedOperationException.class, () -> aridia.sprites().clear());
    }

    @Test
    void rejectsIncompleteRequiredPassesWithoutInventingOptionalStars() {
        assertTrue(Rac1LevelSkyStars.required(ARIDIA));
        assertTrue(Rac1LevelSkyStars.required(RILGAR_RACE_COURSE));
        var aridia = sky(4, 4, 0, 256, 2);
        for (var level : List.of(NOVALIS, KERWAN)) {
            assertFalse(Rac1LevelSkyStars.required(level));
            assertTrue(Rac1LevelSkyStars.prepare(level, aridia, SEED).isEmpty());
        }
        assertTrue(Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 4, 0, 0, -1), SEED).isEmpty());
        assertTrue(Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 4, 0, 255, 2), SEED).isEmpty());
        assertTrue(Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 3, 0, 256, 2), SEED).isEmpty());
        assertTrue(Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 4, 1, 256, 2), SEED).isEmpty());
        assertTrue(Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 4, 0, 256, 1), SEED).isEmpty());
        assertTrue(Rac1LevelSkyStars.prepare(RILGAR_RACE_COURSE, sky(2, 1, 0, 128, 1), SEED).isEmpty());
        var extraScratch = Rac1LevelSkyStars.prepare(ARIDIA, sky(4, 4, 0, 32767, 2), SEED).orElseThrow();
        assertEquals(256, extraScratch.frame(Long.MAX_VALUE).sprites().size());
    }

    @Test
    void samplesVisitTimeWithoutConsumingNoiseOnRepeatedDrawsOrPause() {
        for (var level : List.of(ARIDIA, RILGAR_RACE_COURSE)) {
            var visit = visit(level, SEED);
            var initial = visit.frame(0);
            var resumed = visit.frame(1);
            long later = 8_000_000_000_000L;
            var atLaterFrame = visit.frame(later);
            assertEquals(initial, visit.frame(0)); // Pause or another draw uses the same elapsed frame.
            assertEquals(resumed, visit.frame(1)); // Resuming advances by one step, not by wall time.
            assertNotEquals(initial, resumed);
            assertEquals(initial, visit(level, SEED).frame(0));
            assertEquals(atLaterFrame, visit(level, SEED).frame(later));
            assertNotEquals(initial, visit(level, SEED + 1).frame(0));
            assertThrows(IllegalArgumentException.class, () -> visit.frame(-1));
        }
    }

    @Test
    void observesFirstUpdatedFrameAndLaterTintsWithThePortSeed() {
        var aridia = visit(ARIDIA, SEED);
        var rilgar = visit(RILGAR_RACE_COURSE, SEED);
        var first = aridia.frame(0).sprites();
        assertEquals(new Sprite(ARIDIA_TWINKLE, 3, new Position(-1.7043447f, 49.350662f, 16.887144f),
                65 / 256f, -1.9429501f, new Rgba(148, 144, 100, 69)), first.getFirst());
        assertEquals(new Rgba(60, 76, 160, 69), aridia.frame(1).sprites().getFirst().tint());
        assertEquals(new Sprite(MOVING, 3, new Position(-41.686535f, 12.575674f, 24.578146f),
                0.16f, 0, new Rgba(240, 32, 32, 112)), first.get(246));
        assertEquals(new Sprite(MOVING, 1, new Position(-3.5694864f, 5.3421135f, 49.585487f),
                0.16f, 0, new Rgba(240, 32, 32, 112)), rilgar.frame(23).sprites().get(120));
    }

    @Test
    void keepsDomePlacementAndPerFrameCorrelatedRgbNoiseWithConstantAlpha() {
        var visit = visit(ARIDIA, SEED);
        var initial = visit.frame(0).sprites();
        var next = visit.frame(1).sprites();
        for (int i = 0; i < 246; i++) {
            var a = initial.get(i);
            var b = next.get(i);
            var p = a.position();
            double radiusSquared = (double) p.x() * p.x() + (double) p.y() * p.y();
            assertEquals(52 - (36 * radiusSquared / 2500), p.z(), 0.00001);
            assertTrue(a.size() * 256 >= 32 && a.size() * 256 <= 79);
            assertEquals((int) (a.size() * 256), a.size() * 256);
            assertTrue(a.rotationRadians() >= -Math.PI && a.rotationRadians() < Math.PI);
            assertEquals(a.position(), b.position());
            assertEquals(a.rotationRadians(), b.rotationRadians());
            assertEquals(a.size(), b.size());
            assertEquals(a.textureSlot(), b.textureSlot());
            assertEquals(a.tint().a(), b.tint().a());
            assertTrue(a.tint().a() >= 0x30 && a.tint().a() <= 0x4f);
            assertEquals(a.tint().r() & 3, b.tint().r() & 3);
            assertEquals(a.tint().g() & 3, b.tint().g() & 3);
            assertEquals(a.tint().b() & 3, b.tint().b() & 3);
        }
        Set<Rgba> colors = new HashSet<>();
        for (int frame = 0; frame < 64; frame++) {
            colors.add(visit.frame(frame).sprites().getFirst().tint());
        }
        assertTrue(colors.size() > 32);
    }

    @Test
    void movesOnUpperHemisphereAndBlinksEightOfEverySixtyFourSteps() {
        var visit = visit(RILGAR_RACE_COURSE, SEED);
        var first = visit.frame(0).sprites().get(120);
        assertNotEquals(first.position(), visit.frame(1).sprites().get(120).position());
        assertEquals(first, visit.frame(4096).sprites().get(120));
        int lit = 0;
        int edges = 0;
        int previousAlpha = visit.frame(63).sprites().get(120).tint().a();
        for (int i = 0; i < 64; i++) {
            var sprite = visit.frame(i).sprites().get(120);
            var p = sprite.position();
            var color = sprite.tint();
            assertEquals(2500, (double) p.x() * p.x() + (double) p.y() * p.y() + (double) p.z() * p.z(), 0.0003);
            assertTrue(p.z() >= 0);
            assertEquals(new Rgba(0xf0, 0x20, 0x20, color.a()), color);
            assertTrue(color.a() == 0x70 || color.a() == 0x20);
            if (color.a() == 0x70) lit++;
            if (color.a() != previousAlpha) edges++;
            previousAlpha = color.a();
        }
        assertEquals(8, lit);
        assertEquals(2, edges);
    }

    private static void assertPopulation(Frame frame, int twinkles, int movers, Rac1LevelSkyStars.Kind kind,
                                         int firstSlot) {
        assertEquals(twinkles + movers, frame.sprites().size());
        var first = frame.sprites().subList(0, twinkles);
        var last = frame.sprites().subList(twinkles, twinkles + movers);
        assertTrue(first.stream().allMatch(sprite -> sprite.kind() == kind));
        assertEquals(Set.of(firstSlot, firstSlot + 1), new HashSet<>(first.stream().map(Sprite::textureSlot).toList()));
        assertTrue(last.stream().allMatch(sprite -> sprite.kind() == MOVING && sprite.textureSlot() == firstSlot + 1
                && sprite.size() == 0.16f && sprite.rotationRadians() == 0));
    }

    private static Rac1LevelSkyStars visit(Rac1ArtLevel level, long seed) {
        var sky = level == ARIDIA ? sky(4, 4, 0, 256, 2) : sky(2, 2, 0, 128, 1);
        return Rac1LevelSkyStars.prepare(level, sky, seed).orElseThrow();
    }

    private static Rac1LevelSky sky(int shellCount, int textureCount, int initial, int capacity, int beforeShell) {
        var texture = new Texture(32, 32, new byte[32 * 32], new int[256]);
        // The procedural texture byte is an index into the main texture-definition table.
        var fx = new Fx(List.of(0), initial, capacity,
                beforeShell < 0 ? OptionalInt.empty() : OptionalInt.of(beforeShell));
        return new Rac1LevelSky(0, false, Collections.nCopies(shellCount, new Shell(0, 0, List.of())),
                Collections.nCopies(textureCount, texture), fx);
    }
}
