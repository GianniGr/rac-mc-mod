package com.github.giannigr.racmc.presentation.client.shiptravel;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Camera;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CaptionText;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec4;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Transform;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec3;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ShipTravelPlaybackTest {
    private static final long SECOND = 1_000_000_000L;
    private static final int[] END = {238, 278, 218, 238, 148};

    @Test void ordinaryFlightUsesTwoDistinctSharedShotsAndOneApproach() {
        Random random = new Random(531);
        for (int i = 0; i < 32; i++) {
            int[] order = ShipTravelClock.ordinary(random);
            assertNotEquals(order[0], order[1]);
            assertTrue(order[0] >= 0 && order[0] < 4);
            assertTrue(order[1] >= 0 && order[1] < 4);
            assertEquals(4, order[2]);
        }
        assertThrows(IllegalArgumentException.class, () -> new ShipTravelClock(60, END, new int[]{3, 3, 4}));

        assertSequence(60, new int[]{3, 1, 4});
        assertSequence(50, new int[]{2, 0, 4});
    }

    @Test void everyAcceptedRouteSelectsItsOwnApproachArtwork() {
        assertEquals(Rac1ArtLevel.NOVALIS, ShipTravelScreen.arrivalArtLevel(ShipTravelNetwork.NOVALIS));
        assertEquals(Rac1ArtLevel.ARIDIA, ShipTravelScreen.arrivalArtLevel(ShipTravelNetwork.ARIDIA));
        assertEquals(Rac1ArtLevel.KERWAN, ShipTravelScreen.arrivalArtLevel(ShipTravelNetwork.KERWAN));
        assertEquals(Rac1ArtLevel.RILGAR_RACE_COURSE, ShipTravelScreen.arrivalArtLevel(ShipTravelNetwork.RILGAR));
        assertThrows(IllegalArgumentException.class,
                () -> ShipTravelScreen.arrivalArtLevel(ResourceLocation.withDefaultNamespace("kerwan")));
    }

    @Test void aridiaFallbackUsesTheSelectedLanguageEvenWithoutAResourceOverride() {
        assertNull(ShipTravelScene.localizedCaption(CaptionText.NONE));
        assertEquals("Planet Aridia", ShipTravelScene.localizedCaption(CaptionText.ARIDIA_GERMAN).getString());
        assertEquals("Planeta Aridia", ShipTravelScene.localizedCaption(CaptionText.ARIDIA_SPANISH).getString());
        assertEquals(3, ShipTravelScreen.gameLanguage("de_DE"));
        assertEquals(4, ShipTravelScreen.gameLanguage("es_mx"));
        assertEquals(0, ShipTravelScreen.gameLanguage("pt_br"));
    }

    @Test void isolatedApproachHasOnlyCueFourAndKeepsTheLastAuthoredFrameDuringFade() {
        assertSequence(50, new int[]{4});
        assertSequence(60, new int[]{4});
        var clock = new ShipTravelClock(50, END, new int[]{4});
        ShipTravelClock.TickListener ignore = (variant, tick) -> {};
        assertEquals(new ShipTravelClock.Frame(4, 0, 0, 1), clock.advance(0, ignore));
        assertFalse(clock.finished(), "The initial black frame cannot acknowledge completion");
        long boundary = 0;
        for (int i = 1; i < 148; i++) {
            boundary += SECOND / 50;
            assertEquals(i, clock.advance(boundary, ignore).tick());
        }
        var fade = clock.advance(boundary + 50_000_000L, ignore);
        assertEquals(147, fade.tick());
        assertEquals(0, fade.fraction());
        assertEquals(.375f, fade.black(), 1e-6f);
        assertFalse(clock.finished());
        assertEquals(new ShipTravelClock.Frame(4, 147, 0, 1),
                clock.advance(boundary + 120_000_000L, ignore));
        assertTrue(clock.finished());
        assertNull(clock.advance(boundary + 140_000_000L, ignore));
    }

    private static void assertSequence(int hz, int[] order) {
        var clock = new ShipTravelClock(hz, END, order);
        List<Integer> cues = new ArrayList<>();
        List<Integer> visited = new ArrayList<>();
        ShipTravelClock.TickListener entered = (variant, tick) -> {
            visited.add(variant * 1000 + tick);
            if (tick == 1) cues.add(variant);
        };
        assertNotNull(clock.advance(0, entered));
        for (int i = 1; i <= 700 && clock.advance(i * 35_000_000L, entered) != null; i++) {
            // Deliberately skip source ticks at render time; the clock still visits each once.
        }
        List<Integer> expected = new ArrayList<>();
        for (int variant : order) {
            for (int tick = 0; tick < END[variant]; tick++) expected.add(variant * 1000 + tick);
        }
        assertEquals(expected, visited);
        assertEquals(java.util.Arrays.stream(order).boxed().toList(), cues);
    }

    @Test void nextCutHoldsEyeOrientationAndFovUntilTheNewTick() {
        var before = camera(new Vec3(0, 0, 0), new Vec3(0, 0, 0), .35f, .35f, false);
        var cut = camera(new Vec3(10, 0, 0), new Vec3(0, .3f, 0), .62f, .62f, true);
        var held = ShipTravelCamera.sample(before, cut, .99f);
        assertEquals(0, held.eye().length());
        assertEquals(.35f, held.horizontalTan());
        assertEquals(ShipTravelCamera.sample(before, before, 0).view(), held.view());
        var after = ShipTravelCamera.sample(cut, cut, 0);
        assertEquals(10, after.eye().x);
        assertEquals(.62f, after.horizontalTan());
        assertNotEquals(after.view(), held.view());
    }

    @Test void regionalProjectionUsesHorizontalTangentApproachFloorAndSeparateSkyFloor() {
        Vec3 eye = new Vec3(-203.891647f, 316.178802f, 102.627502f);
        Vec3 angles = new Vec3(1.692969f, 0, 3.127327f);
        var key = camera(eye, angles, .3192f, .63f, false);
        var approach = ShipTravelCamera.sample(key, key, 0);
        assertEquals(.63f, approach.horizontalTan());
        assertEquals(64.42, Math.toDegrees(2 * Math.atan(approach.horizontalTan())), .02);
        assertEquals(0, approach.view().transformPosition(approach.eye(), new Vector3f()).length(), .0001f);
        Vector3f projected = approach.project(ShipTravelCamera.projectionAspect(60), false)
                .transformProject(new Vector3f(-199.351624f, 36.530159f, 130.863998f));
        assertTrue(Math.abs(projected.x) < .1 && Math.abs(projected.y) < .1, projected.toString());

        var sharedKey = camera(eye, angles, .3192f, .3192f, false);
        var shared = ShipTravelCamera.sample(sharedKey, sharedKey, 0);
        for (int hz : new int[]{50, 60}) {
            float aspect = ShipTravelCamera.projectionAspect(hz);
            assertEquals(hz == 50 ? .756f : .775f, 1 / aspect, .00001);
            assertEquals(.3192f / aspect, Math.tan(ShipTravelCamera.verticalFov(.3192f, aspect) / 2),
                    .00001);
            assertNotEquals(shared.project(aspect, false), shared.project(aspect, true));
            assertEquals(approach.project(aspect, false), approach.project(aspect, true));
        }
        assertEquals(new ShipTravelGraphics.Viewport(240, 0, 1440, 1080),
                ShipTravelGraphics.Viewport.fit(0, 0, 1920, 1080));
        assertEquals(new ShipTravelGraphics.Viewport(0, 150, 800, 600),
                ShipTravelGraphics.Viewport.fit(0, 0, 800, 900));
    }

    private static Camera camera(Vec3 eye, Vec3 euler, float storedTan, float effectiveTan, boolean cut) {
        return new Camera(eye, euler, new Vec3(0, 0, -1), new Vec3(0, 1, 0), storedTan,
                effectiveTan, .63f, cut);
    }

    @Test void posedSocketTransformKeepsProducerColumnsAndTranslation() {
        var source = new Transform(new Vec3(10, 20, 30), new Vec3(0, 0, 2),
                new Vec3(0, 2, 0), new Vec3(-2, 0, 0));
        var transform = ShipTravelScene.matrix(source);
        assertEquals(new Vector3f(4, 24, 32), transform.transformPosition(new Vector3f(1, 2, 3)));
        assertEquals(new Vector3f(0, 0, 2), transform.transformDirection(new Vector3f(1, 0, 0)));
        assertEquals(new Vector3f(5, 10, 17), ShipTravelEffects.attached(transform, new Vec4(1, 0, 0, .5f)));
        assertEquals(new Vector3f(0, 0, 2), ShipTravelEffects.attached(transform, new Vec4(1, 0, 0, 0)));
    }

    @Test void selectionLocaleAndSignedMonoEncodingAreDeterministic() {
        assertEquals(0, ShipTravelScreen.gameLanguage("en_us"));
        assertEquals(0, ShipTravelScreen.gameLanguage("pt_br"));
        assertEquals(2, ShipTravelScreen.gameLanguage("fr_ca"));
        assertEquals(3, ShipTravelScreen.gameLanguage("de-DE"));
        assertEquals(4, ShipTravelScreen.gameLanguage("es_ES"));
        assertEquals(5, ShipTravelScreen.gameLanguage("it_it"));
        assertArrayEquals(new byte[]{0x34, 0x12, (byte) 0xfe, (byte) 0xff, 0, (byte) 0x80},
                ShipTravelScreen.pcm16le(new short[]{0x1234, -2, Short.MIN_VALUE}));
    }

    @Test void previewPackagesOnlyTheTwoSceneShaders() throws Exception {
        String vertex = ShipTravelGraphics.shaderSource("scene.vsh");
        String fragment = ShipTravelGraphics.shaderSource("scene.fsh");
        assertTrue(vertex.startsWith("#version 150"));
        assertTrue(vertex.contains("Transform * vec4(Position, 1.0)"));
        assertTrue(fragment.startsWith("#version 150"));
        assertTrue(fragment.contains("texture(Picture, uv)"));
        assertTrue(fragment.contains("AlphaTest"));
    }
}
