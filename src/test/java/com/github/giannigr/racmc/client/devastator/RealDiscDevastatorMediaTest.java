package com.github.giannigr.racmc.client.devastator;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.asset.MobyClassReader;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.devastator.Rac1DevastatorModels;
import com.github.giannigr.racmc.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.client.shop.Rac1ShopActorDrawing;
import com.github.giannigr.racmc.disc.Rac1DiscTables;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.disc.Rac1LevelData;
import com.github.giannigr.racmc.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.effect.EffectClock;
import com.github.giannigr.racmc.effect.EffectRuntime;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.sound.Rac1DevastatorAudio;
import com.github.giannigr.racmc.sound.Rac1DevastatorAudio.Cue;
import com.github.giannigr.racmc.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Opt-in verified fixtures supplied in place via pointers. No media or image paths are emitted. */
class RealDiscDevastatorMediaTest {
    @Test void ntsc() throws Exception { verify(false); }
    @Test void pal() throws Exception { verify(true); }

    private static void verify(boolean pal) throws Exception {
        var source = fixture(pal);
        assertTrue(Files.isRegularFile(source), "The configured Devastator fixture must be present");
        var validator = new Rac1DiscValidator();
        var revision = pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00;
        var profile = validator.catalog().profiles().stream().filter(entry -> entry.revision() == revision)
                .findFirst().orElseThrow();
        // A regular file as the prospective parent makes select session-only; the test does not
        // persist a path, nor does it change the pointer or open an unverified ISO through the adapter.
        var noConfig = Path.of(System.getProperty("racmc.projectDir"), "build.gradle", "unused.properties");
        try (var manager = new Rac1MediaManager(validator, noConfig)) {
            assertThrows(java.io.IOException.class, () -> manager.lease(source, Rac1DiscIdentity.key(revision, profile)));
            manager.select(source);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            while (manager.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(manager.isReady(), "Fixture did not validate as a whole image");
            assertThrows(java.io.IOException.class, () -> manager.lease(source, "wrong disc key"));
            try (var lease = manager.lease(source, Rac1DiscIdentity.key(revision, profile))) {
                assertEquals(revision, lease.revision());
                var media = DevastatorMedia.read(lease);
                assertEquals(pal ? EffectClock.Profile.PAL : EffectClock.Profile.NTSC, media.timing());
                var level = Rac1LevelAssets.load(lease, 1);
                var header = Rac1LevelHeader.read(lease, Rac1DiscTables.read(lease).levelSector(1));
                var container = Rac1LevelData.read(lease, header);
                if (media.clips().isEmpty()) Rac1DevastatorAudio.read(lease, container, level);
                verifyOneShots(media);
                verifyModels(media, level);
                verifyEffects(media);

                var ranges = ByteBuffer.wrap(lease.readBytes(container.base(), Rac1LevelData.HEADER_SIZE))
                        .order(ByteOrder.LITTLE_ENDIAN);
                int size = ranges.getInt(4);
                assertTrue(size > 0 && size <= 4 * 1024 * 1024);
                byte[] overlay = lease.readBytes(container.base() + ranges.getInt(0), size);
                if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
                verifyShop(level, overlay, pal);
                manager.invalidateLeases();
                assertThrows(java.io.IOException.class, () -> DevastatorMedia.read(lease));
            }
        }
    }

    private static void verifyOneShots(DevastatorMedia media) {
        var expected = Map.of(Cue.LAUNCH, new int[]{93, 16_912}, Cue.DRY, new int[]{94, 8_708},
                Cue.EQUIP_FIRST, new int[]{95, 10_192}, Cue.EQUIP_SECOND, new int[]{96, 13_328},
                Cue.BLAST, new int[]{91, 36_400});
        assertEquals(expected.keySet(), media.clips().keySet());
        expected.forEach((role, values) -> {
            var clip = media.clips().get(role);
            assertEquals(values[0], clip.cueId(), role::name);
            assertEquals(values[1], clip.loopEnd(), role::name);
            assertEquals(values[1] * 2, clip.pcm().length, role::name);
            assertEquals(-1, clip.loopStart(), role::name);
            assertFalse(clip.repeat(), role::name);
            assertTrue(clip.gain() > 0, role::name);
        });
        assertEquals(22_050, media.clips().get(Cue.LAUNCH).rate());
        assertTrue(media.clips().get(Cue.EQUIP_FIRST).rate() < media.clips().get(Cue.LAUNCH).rate());
    }

    private static void verifyModels(DevastatorMedia media, Rac1LevelAssets level) throws Exception {
        var models = media.models();
        assertNotNull(models);
        assertEquals(153, models.missile().classNumber());
        assertEquals(204, models.pickup().classNumber());
        assertNotEquals(models.missile().textures()[0], models.pickup().textures()[0]);
        var model = models.launcher();
        assertEquals(157, model.classNumber());
        var idle = DevastatorPose.sample(model, 20, media.timing().hz());
        assertEquals(.213378, idle.muzzle().x, 1e-5);
        assertEquals(.000053, idle.muzzle().y, 1e-5);
        assertEquals(.968142, idle.muzzle().z, 1e-5);
        assertTrue(idle.bore().dot(0, 0, 1) > .99999f);
        var launcherSize = extents(idle.vertices(), model.mesh().indices());
        assertArrayEquals(new float[]{.731606f, .570952f, 1.218761f}, launcherSize, 1e-5f);
        int lipVertices = 0;
        for (int vertex : model.mesh().indices()) {
            var p = vertex(idle.vertices(), vertex);
            float radius = (float) Math.hypot(p.x - idle.muzzle().x, p.y - idle.muzzle().y);
            if (radius < .16f && Math.abs(p.z - idle.lip().z) < .00002f) lipVertices++;
        }
        assertTrue(lipVertices >= 20, "Indexed front ring is beyond joint 21 in the +Z bore direction");
        assertFalse(java.util.Arrays.equals(idle.vertices(), DevastatorPose.sample(model, 0, 60).vertices()));
        assertSame(idle, DevastatorPose.takeOut(model, idle, 10, 2, media.timing().hz()));
        assertNotSame(idle, DevastatorPose.takeOut(model, idle, 8.5, .5, media.timing().hz()));
        var ratchet = Rac1AssetExtractor.readAnimatedAsset(level, 0);
        assertEquals(56, ratchet.attachmentChain(0)[ratchet.attachmentChain(0).length - 1]);
        var neutral = java.util.Arrays.stream(ratchet.animations())
                .filter(clip -> clip.name().equals("ratchet_sequence_0")).findFirst().orElseThrow();
        var posedHero = new float[ratchet.mesh().positions().length];
        Rac1AnimationEvaluator.pose(ratchet.mesh(), Rac1AnimationEvaluator.evaluate(ratchet.skeleton(), neutral, 0, 1),
                posedHero, new float[posedHero.length]);
        assertEquals(1.875, extents(posedHero, ratchet.mesh().indices())[1] * DevastatorPose.HELD_SCALE, 1e-6);
        var firing = java.util.Arrays.stream(ratchet.animations())
                .filter(clip -> clip.name().equals("ratchet_sequence_54")).findFirst().orElseThrow();
        var hand = new Matrix4f().set(Rac1AnimationEvaluator.evaluateChain(ratchet.skeleton(), firing, 0), 56 * 16);
        assertTrue(hand.m01() > .99f, "Source hand sends launcher +X up");
        assertTrue(hand.m20() > .99f, "Source hand sends launcher +Z forward");
        var standing = DevastatorPose.recoil(ratchet, 56, 4, false);
        var running = DevastatorPose.recoil(ratchet, 56, 4, true);
        assertTrue(standing.isFinite() && running.isFinite());
        assertNotEquals(standing, running);
        assertEquals(2, DevastatorMissileRenderer.SPAWN_SCALE);
        var rocket = models.missile().mesh();
        double rear = 0, front = 0, radial = 0;
        for (int vertex : rocket.indices()) {
            var p = vertex(rocket.positions(), vertex).mul(DevastatorMissileRenderer.SPAWN_SCALE);
            rear = Math.min(rear, p.x);
            front = Math.max(front, p.x);
            radial = Math.max(radial, Math.hypot(p.y, p.z));
        }
        assertEquals(-DevastatorLaunchVisual.TAIL, rear, 1e-6);
        assertEquals(DevastatorLaunchVisual.NOSE, front, 1e-6);
        assertEquals(DevastatorLaunchVisual.RADIUS, radial, 1e-6);
        for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
            for (float fov : new float[]{60, 70, 90}) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 100);
                for (boolean left : new boolean[]{false, true}) {
                    var fit = DevastatorPose.firstPerson(projection, left, idle);
                    var ndc = new Matrix4f(projection).mul(fit);
                    var muzzle = ndc.transformProject(idle.lip());
                    var tangent = ndc.transformProject(idle.lip().fma(.3f, idle.bore()));
                    assertTrue(left ? muzzle.x < 0 : muzzle.x > 0);
                    assertTrue(muzzle.y < 0);
                    assertTrue(Math.hypot(tangent.x, tangent.y) < Math.hypot(muzzle.x, muzzle.y));
                    var bore = fit.transformDirection(new Vector3f(idle.bore())).normalize();
                    assertTrue(bore.dot(0, 0, -1) > .99999f);
                    for (int age : new int[]{0, 6, 12, 19, 20}) {
                        var vertices = DevastatorPose.sample(model, age, media.timing().hz()).vertices();
                        assertTrue(inFrame(ndc, vertices), () -> "Launcher projection clips: left=" + left
                                + ", FOV=" + fov + ", aspect=" + aspect + ", equip age=" + age);
                    }
                }
            }
        }
    }

    private static float[] extents(float[] vertices, int[] indices) {
        float[] low = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        float[] high = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (int index : indices) {
            for (int axis = 0; axis < 3; axis++) {
                float component = vertices[index * 3 + axis];
                low[axis] = Math.min(low[axis], component);
                high[axis] = Math.max(high[axis], component);
            }
        }
        return new float[]{high[0] - low[0], high[1] - low[1], high[2] - low[2]};
    }

    private static Vector3f vertex(float[] vertices, int index) {
        int i = index * 3;
        return new Vector3f(vertices[i], vertices[i + 1], vertices[i + 2]);
    }

    private static boolean inFrame(Matrix4f projection, float[] vertices) {
        var vertex = new Vector3f();
        for (int i = 0; i < vertices.length; i += 3) {
            projection.transformProject(vertex.set(vertices[i], vertices[i + 1], vertices[i + 2]));
            if (Math.abs(vertex.x) > 1 || Math.abs(vertex.y) > 1 || Math.abs(vertex.z) > 1) return false;
        }
        return true;
    }

    private static void verifyEffects(DevastatorMedia media) {
        var source = media.fx();
        assertNotNull(source);
        assertEquals(112, source.flash().source().sourceId());
        assertEquals(12, source.textures().size());
        assertEquals(6, source.blastStart().size());
        assertEquals(6, source.blastEnd().size());
        var fx = new DevastatorFx(source, media.timing());
        var id = new UUID(0, 9);
        var camera = Vec3.ZERO;
        var p = new Vec3(0, 1, -8);
        var forward = new Vec3(0, 0, -1);
        assertTrue(fx.frame(0, false, List.of(new DevastatorFx.Flight(id, p, forward, false)),
                        camera, (a, b) -> true).isEmpty(),
                "Late tracking does not replay a launch");
        var trail = fx.frame(.05, false, List.of(new DevastatorFx.Flight(id, p.add(forward), forward, false)),
                camera, (a, b) -> true);
        assertFalse(trail.isEmpty());
        assertTrue(trail.stream().noneMatch(draw -> draw.geometry() == EffectRuntime.Geometry.MESH));
        var quiet = fx.frame(.10, false, List.of(), camera, (a, b) -> true);
        assertTrue(quiet.stream().noneMatch(draw -> draw.geometry() == EffectRuntime.Geometry.MESH),
                "Untrack cannot generate a blast");
        fx.blast(p, forward, new Vec3(0, 1, 0), p.length(), 4);
        assertTrue(fx.frame(.10, false, List.of(), camera, (a, b) -> true).stream()
                .anyMatch(draw -> draw.geometry() == EffectRuntime.Geometry.MESH && draw.position().z() == p.z));
        var close = new Vec3(.22, -.12, -.55);
        var launch = new DevastatorFx(source, media.timing());
        launch.frame(0, false, List.of(), camera, (a, b) -> true);
        launch.muzzle(close, forward, 10, true);
        var launchDraws = launch.frame(.02, false, List.of(new DevastatorFx.Flight(id, close, forward, true)),
                camera, (a, b) -> true);
        assertTrue(launchDraws.size() >= 6);
        assertTrue(launchDraws.stream().allMatch(draw -> draw.near() == .05 && draw.position().z() == close.z));
        assertTrue(launch.frame(.06, false, List.of(), camera, (a, b) -> false).isEmpty(),
                "Corrected muzzle particles cannot drift through a blocked segment");
    }

    private static void verifyShop(Rac1LevelAssets level, byte[] overlay, boolean pal) throws Exception {
        var art = Rac1DevastatorShopArt.read(level, overlay, pal);
        assertEquals(20045, art.nameId());
        assertEquals(Rac1DevastatorModels.LAUNCHER, art.launcher().id());
        assertEquals(Rac1DevastatorModels.AMMO_PICKUP, art.ammo().id());
        assertEquals(1, Rac1ShopActorDrawing.initial(art.launcher()));
        assertNull(art.ammo().animated());
        assertEquals(1526, Rac1ShopActorDrawing.pose(art.launcher(), 1, 0).triangles().size());
        assertEquals(164, Rac1ShopActorDrawing.pose(art.ammo(), 0, 0).triangles().size());
        assertEquals(.12, art.panel()[7], 1e-6);
        assertEquals(-Math.PI / 2, art.weaponHolo()[5], 1e-6);
        assertEquals(-.2, art.ammoHolo()[6], 1e-6);
        var metal = MobyClassReader.of(level.gadgetClass(157)).readMetalPackets().getFirst();
        assertEquals(84, metal.vertices().size());
        assertEquals(88, metal.corners().size());
    }

    private static Path fixture(boolean pal) throws Exception {
        String pointer = System.getenv(pal ? "RACMC_DEVASTATOR_PAL_POINTER" : "RACMC_DEVASTATOR_NTSC_POINTER");
        assumeTrue(pointer != null, "Original Devastator check needs an authorized regional fixture pointer");
        if (!pal) {
            var config = Rac1MediaConfig.read(Path.of(pointer));
            assertNotNull(config, "The NTSC fixture pointer must be a media configuration");
            return config.path();
        }
        try (var reader = Files.newBufferedReader(Path.of(pointer))) {
            var line = reader.readLine();
            assertNotNull(line, "Missing first line of the PAL fixture pointer");
            var match = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b").matcher(line);
            assertTrue(match.find(), "The PAL fixture pointer must name an image");
            var path = Path.of(match.group());
            assertFalse(match.find(), "The PAL fixture pointer must name exactly one image");
            return path;
        }
    }
}
