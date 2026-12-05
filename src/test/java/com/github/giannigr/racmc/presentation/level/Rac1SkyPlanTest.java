package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.*;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Frame;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Kind;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Position;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSkyStars.Sprite;
import com.github.giannigr.racmc.games.rac1.asset.level.SyntheticSkyTexture;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager.LeaseEpoch;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class Rac1SkyPlanTest {
    private static final Fx NO_FX = new Fx(List.of(), 0, 0, OptionalInt.empty());
    private static final int BACKDROP = 0x124986;
    private static final long SEED = 1234;
    private static final Sphere SPHERE = new Sphere(0, 0, 0, 20);
    private static final List<Vertex> VERTICES = List.of(new Vertex((short) 4, (short) 8, (short) -2, (short) -128),
            new Vertex((short) 2, (short) 13, (short) 4, (short) 128),
            new Vertex((short) 19, (short) 3, (short) 4, (short) 64));
    private static final List<Texture> TEXTURES = List.of(SyntheticSkyTexture.pixel(0x8023469a),
            SyntheticSkyTexture.pixel(0x7f85acde));

    @Test
    void preservesRunsClustersFaceWindingAndRawDirections() {
        var first = textured(List.of(new Face(1, 2, 0, 1)));
        var second = textured(List.of(new Face(0, 2, 1, 1), new Face(2, 1, 0, 0), new Face(1, 0, 2, 1)));
        var sky = new Rac1LevelSky(BACKDROP, false, List.of(gouraud(64), new Shell(0, 131072, List.of(first, second))),
                TEXTURES, NO_FX);
        var plan = Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS, sky, SEED);
        assertNull(plan.stars());
        assertEquals(List.of(new Rac1SkyPlan.Run(0, 0, -1, 0, 3), new Rac1SkyPlan.Run(1, 131072, 1, 3, 6),
                new Rac1SkyPlan.Run(1, 131072, 0, 9, 3), new Rac1SkyPlan.Run(1, 131072, 1, 12, 3)), plan.passes());
        assertArrayEquals(new byte[]{0x23, 0x46, (byte) 0x9a, (byte) 0x80}, plan.textures().get(0).rgba());
        var data = ByteBuffer.wrap(plan.vertices()).order(ByteOrder.nativeOrder());
        assertEquals(255, Byte.toUnsignedInt(data.get(20)));
        assertEquals(64, Byte.toUnsignedInt(data.get(23)));
        int firstVertex = 3 * Rac1SkyPlan.VERTEX_BYTES;
        assertEquals(2f, data.getFloat(firstVertex));
        assertEquals(4f, data.getFloat(firstVertex + 4));
        assertEquals(-13f, data.getFloat(firstVertex + 8));
        assertEquals(1.25f, data.getFloat(firstVertex + 12));
        assertEquals(0.5f, data.getFloat(firstVertex + 16));
        assertEquals(128, Byte.toUnsignedInt(data.get(firstVertex + 23)));
        assertEquals(128, Byte.toUnsignedInt(data.get(firstVertex + 2 * Rac1SkyPlan.VERTEX_BYTES + 23)));
    }

    @Test
    void usesFrameProjectionAndRotationOnlyWithSourceUpAxis() {
        var rotation = new Matrix4f().rotateX(0.32f).rotateY(0.28f);
        var translated = new Matrix4f(rotation).setTranslation(1000, -250, 380);
        var projection = new Matrix4f().perspective(0.92f, 1.8f, 0.05f, 144)
                .translate(0.13f, -0.07f, 0.06f).rotateX(0.07f);
        assertTrue(Rac1SkyRender.supportedProjection(projection));
        assertFalse(Rac1SkyRender.supportedProjection(new Matrix4f()));
        assertFalse(Rac1SkyRender.supportedProjection(new Matrix4f(projection).m00(Float.NaN)));
        var direction = new Vector4f(4, -2, -8, 1);
        var worldRotated = new Vector4f(-8, -2, -4, 1); // Source (4,8,-2) rotated +90° about +Z.
        var expected = projection.transform(rotation.transform(worldRotated));
        var actual = Rac1SkyPlan.viewProjection(translated, projection, Math.PI / 2).transform(new Vector4f(direction));
        assertTrue(actual.equals(expected, 1e-5f));
        assertFalse(actual.equals(Rac1SkyPlan.viewProjection(translated, new Matrix4f(projection).scale(0.9f),
                Math.PI / 2).transform(direction), 1e-5f));
        assertEquals(1000f, translated.m30());
    }

    @Test
    void retainsAuthoredPeriodsAndStartsAtOnePerVisit() {
        var level = new Object();
        var epoch = new LeaseEpoch(85, 85);
        var visit = new Rac1SkyVisit(level, epoch);
        assertEquals(1, visit.counter(0, false));
        visit.tick(true);
        assertEquals(6, visit.counter(0.8f, false));
        visit.tick(false);
        assertEquals(6, visit.counter(0, true));
        visit.tick(true);
        assertEquals(7, visit.counter(0, false));
        for (int period : new int[]{65536, 131072, 262144, 50000}) {
            var run = new Rac1SkyPlan.Run(1, period, 0, 0, 3);
            assertEquals(-Math.PI, run.angle(period), 1e-12);
            assertEquals(0, run.angle(period / 2), 1e-12);
            assertEquals(Math.PI / 2, run.angle(period + 3L * period / 4), 1e-12);
        }
        assertEquals(1, new Rac1SkyVisit(new Object(), epoch).counter(0, false));
    }

    @Test
    void preflightsRequiredStarsInStoredOrderAndKeepsTheRilgarBackdrop() {
        var tex = new Shell(0, 50000, List.of(textured(List.of(new Face(0, 1, 2, 0)))));
        var rilgarStars = new Fx(List.of(1), 0, 128, OptionalInt.of(1));
        var rilgar = Rac1SkyPlan.prepare(Rac1ArtLevel.RILGAR_RACE_COURSE,
                new Rac1LevelSky(BACKDROP, true, List.of(tex, tex), TEXTURES, rilgarStars), SEED);
        assertEquals(BACKDROP, rilgar.backdropRgb());
        assertTrue(rilgar.backdrop(false));
        assertEquals(128, rilgar.stars().capacity());
        assertEquals(List.of(new Rac1SkyPlan.Run(0, 50000, 0, 0, 3), rilgar.stars(),
                new Rac1SkyPlan.Run(1, 50000, 0, 3, 3)), rilgar.passes());
        var aridiaStars = new Fx(List.of(1), 0, 256, OptionalInt.of(2));
        var aridiaTextures = List.of(TEXTURES.get(0), TEXTURES.get(1), TEXTURES.get(0), TEXTURES.get(1));
        var aridia = Rac1SkyPlan.prepare(Rac1ArtLevel.ARIDIA,
                new Rac1LevelSky(BACKDROP, false, List.of(gouraud(64), tex), aridiaTextures, aridiaStars), SEED);
        assertEquals(256, aridia.stars().capacity());
        assertSame(aridia.stars(), aridia.passes().getLast());
        assertTrue(aridia.textures().keySet().containsAll(List.of(0, 2, 3)));
        assertTrue(aridia.backdrop(true));
        assertFalse(aridia.backdrop(false));
        assertNull(Rac1SkyPlan.prepare(Rac1ArtLevel.ARIDIA,
                new Rac1LevelSky(BACKDROP, false, List.of(tex), TEXTURES, aridiaStars), SEED));
        assertNull(Rac1SkyPlan.prepare(Rac1ArtLevel.ARIDIA,
                new Rac1LevelSky(BACKDROP, false, List.of(tex), aridiaTextures, NO_FX), SEED));
    }

    @Test
    void rejectsUnsupportedGsWeightAndEmptySky() {
        assertNull(Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS, new Rac1LevelSky(BACKDROP, false,
                List.of(gouraud(129)), List.of(), NO_FX), SEED));
        var tex = new Shell(0, 0, List.of(textured(List.of(new Face(0, 1, 2, 0)))));
        assertNull(Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS, new Rac1LevelSky(BACKDROP, false, List.of(tex),
                List.of(SyntheticSkyTexture.pixel(0xae012345)), NO_FX), SEED));
        assertNull(Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS, new Rac1LevelSky(BACKDROP, false,
                List.of(), List.of(), NO_FX), SEED));
    }

    @Test
    void exactScopeAndResourceEpochKeepStaleAndFailedResultsOut() {
        var level = new Object();
        var visit = new Rac1SkyVisit(level, new LeaseEpoch(12, 12));
        assertTrue(visit.matches(level, 12));
        assertFalse(visit.matches(new Object(), 12));
        assertFalse(visit.matches(level, 13));
        assertNull(visit.resident());
        var stale = visit.preparation();
        long seed = visit.seed();
        visit.tick(true);
        visit.reload();
        var plan = Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS, new Rac1LevelSky(BACKDROP, false,
                List.of(gouraud(128)), List.of(), NO_FX), seed);
        stale.complete(plan);
        assertNull(visit.resident(), "a late result from before reload cannot publish");
        assertEquals(4, visit.counter(0, false));
        assertEquals(seed, visit.seed());
        visit.preparation().complete(plan);
        var resident = visit.resident();
        assertNotNull(resident);
        assertSame(resident, visit.resident());
        assertTrue(visit.firstFrame());
        visit.drawn();
        assertFalse(visit.firstFrame());
        visit.gpuFailed();
        assertNull(visit.resident());
        visit.reload();
        assertTrue(visit.firstFrame());
        visit.preparation().complete(plan);
        assertNotSame(resident, visit.resident());
        visit.close();
        assertFalse(visit.matches(level, 12));
        assertNull(visit.resident());
        assertNull(new Rac1SkyVisit(level, new LeaseEpoch(13, 13)).resident());
    }

    @Test
    void resourceReloadRenewsSkyWorkWithoutResettingTheVisitInEitherListenerOrder(@TempDir Path temp) {
        for (boolean mediaListenerFirst : new boolean[]{true, false}) {
            try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused.properties"))) {
                var level = new Object();
                var before = media.leaseEpoch();
                try (var visit = new Rac1SkyVisit(level, before)) {
                    var seed = visit.seed();
                    var old = visit.preparation();
                    visit.tick(true);
                    assertEquals(6, visit.counter(0.8f, false));
                    if (mediaListenerFirst) media.invalidateResourceLeases();
                    visit.reload();
                    if (!mediaListenerFirst) media.invalidateResourceLeases();

                    var after = media.leaseEpoch();
                    assertFalse(visit.matches(level, after.generation()), "old lease cannot draw");
                    assertTrue(visit.sameVisit(level, after), "a render before the next tick retains the visit");
                    assertTrue(visit.renew(level, after));
                    assertTrue(visit.matches(level, after.generation()));
                    assertEquals(seed, visit.seed());
                    assertEquals(6, visit.counter(0, true));
                    assertNotSame(old, visit.preparation());
                    var latePlan = Rac1SkyPlan.prepare(Rac1ArtLevel.NOVALIS,
                            new Rac1LevelSky(BACKDROP, false, List.of(gouraud(128)), List.of(), NO_FX), seed);
                    old.complete(latePlan);
                    assertNull(visit.resident(), "a late old-lease completion cannot draw");
                    assertFalse(visit.renew(new Object(), after));
                    media.invalidateLeases();
                    media.invalidateResourceLeases();
                    assertFalse(visit.renew(level, media.leaseEpoch()), "reload cannot mask a visit invalidation");
                }
            }
        }
    }

    @Test
    void projectsStarDiagonalSizeHeightScaleAndConsecutiveTextureRuns() {
        var tint = new Rgba(19, 40, 240, 112);
        var front = new Position(0, 20, 0);
        var behind = new Position(0, -20, 0);
        var offscreen = new Position(100, 20, 0);
        var frame = new Frame(1, List.of(new Sprite(Kind.MOVING, 1, front, 0.25f, 0, tint),
                new Sprite(Kind.TWINKLE, 0, behind, 0.5f, 0, tint),
                new Sprite(Kind.TWINKLE, 0, offscreen, 0.5f, 0, tint),
                new Sprite(Kind.TWINKLE, 0, front, 0.25f, 0, tint),
                new Sprite(Kind.TWINKLE, 1, front, 0.25f, 0, tint)));
        var view = new Matrix4f().translation(10, -70, 90);
        var projection = new Matrix4f().perspective(0.9f, 512f / 416f, 0.1f, 100);
        var out = ByteBuffer.allocate(4 * 6 * Rac1SkyPlan.VERTEX_BYTES).order(ByteOrder.nativeOrder());
        assertEquals(List.of(new Rac1SkyBillboards.Run(1, 0, 6), new Rac1SkyBillboards.Run(0, 6, 6),
                new Rac1SkyBillboards.Run(1, 12, 6)),
                Rac1SkyBillboards.write(frame, view, projection, 512, 416, out));
        float pixels = 0.25f * 832 / 20;
        assertEquals(pixels * 2 / 512, out.getFloat(0), 1e-6);
        assertEquals(0, out.getFloat(4), 1e-6);
        assertEquals(1, out.getFloat(Rac1SkyPlan.VERTEX_BYTES + 12), 1e-6);
        assertEquals(-pixels * 2 / 416 * Rac1LevelSkyStars.BILLBOARD_Y_SCALE,
                out.getFloat(Rac1SkyPlan.VERTEX_BYTES + 4), 1e-6);
        assertEquals(112, Byte.toUnsignedInt(out.get(23)));
        Rac1SkyBillboards.write(frame, new Matrix4f().rotateY((float) Math.PI), projection, 512, 416, out);
        assertEquals(6 * Rac1SkyPlan.VERTEX_BYTES, out.remaining(), "only the former behind-camera sprite survives");
    }

    @Test
    void onlyFullPositiveViewportIsSupported() {
        assertTrue(Rac1SkyRender.fullViewport(1920, 1080, 1920, 1080));
        assertFalse(Rac1SkyRender.fullViewport(1920, 1080, 960, 540));
        assertFalse(Rac1SkyRender.fullViewport(0, 1080, 0, 1080));
        assertFalse(Rac1SkyRender.fullViewport(1920, 0, 1920, 0));
    }

    private static Shell gouraud(int alpha) {
        var color = new Rgba(255, 25, 173, alpha);
        var cluster = new Cluster(SPHERE, VERTICES, new GouraudColors(List.of(color, color, color)),
                List.of(new Face(0, 1, 2, 90)));
        return new Shell(1, 0, List.of(cluster));
    }

    private static Cluster textured(List<Face> faces) {
        var st = new TextureCoordinates(List.of(new ST(1024, 4096), new ST(5120, 2048), new ST(2048, 8192)));
        return new Cluster(SPHERE, VERTICES, st, faces);
    }
}
