package com.github.giannigr.racmc.presentation.client.devastator;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.devastator.Rac1DevastatorModels;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopActorDrawing;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.gameplay.effect.EffectClock;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio.Cue;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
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
import org.joml.Quaternionf;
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
        assertEquals(1.875, extents(posedHero, ratchet.mesh().indices())[1] * DevastatorPose.HAND_CAMERA_SCALE, 1e-6);
        var third = new Matrix4f().scale(.9375f);
        third.mul(DevastatorPose.thirdPerson(third, 0, 0));
        float[] worldSize = new float[3];
        for (int axis = 0; axis < 3; axis++)
            worldSize[axis] = launcherSize[axis] * third.getColumn(axis, new org.joml.Vector4f()).length();
        assertArrayEquals(new float[]{.480116f, .374687f, .799812f}, worldSize, 1e-5f);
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
                    var oldFit = previewFit(projection, left, idle);
                    var before = new Matrix4f(projection).mul(oldFit);
                    double oldCoverage = coverage(before, idle.vertices(), model.mesh().indices());
                    double newCoverage = coverage(ndc, idle.vertices(), model.mesh().indices());
                    String diagnostics = String.format(java.util.Locale.ROOT, "%s %.0f %.3f left=%s %.5f→%.5f",
                            media.timing(), fov, aspect, left, oldCoverage, newCoverage);
                    assertTrue(newCoverage >= .033 && newCoverage >= 2.7 * oldCoverage, diagnostics);
                    float oldDepth = -oldFit.transformPosition(idle.lip()).z;
                    float newDepth = -fit.transformPosition(idle.lip()).z;
                    assertTrue(newDepth <= .75 * oldDepth, diagnostics);
                    assertFalse(coversReticle(ndc, idle.vertices(), model.mesh().indices()), diagnostics);
                    for (int age : new int[]{0, 6, 12, 19, 20}) {
                        var pose = DevastatorPose.sample(model, age, media.timing().hz());
                        assertStableDepth(fit, pose.vertices());
                    }
                    var ready = DevastatorPose.takeOut(model, idle, 8.5, .5, media.timing().hz());
                    verifyProjectedLip(projection, fit, ready, new Quaternionf());
                    verifyProjectedLip(projection, fit, idle, standing);
                    verifyProjectedLip(projection, fit, idle, running);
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

    private static Matrix4f previewFit(Matrix4f projection, boolean left, DevastatorPose.Sample idle) {
        float x = Math.min(.32f, .2f * projection.m00()) * (left ? -1 : 1);
        float y = -Math.min(.42f, .4f * projection.m11());
        var lip = idle.lip();
        var orient = DevastatorPose.aimedBasis(180, 0);
        float scale = DevastatorPose.HAND_CAMERA_SCALE;
        float depth = .75f * scale;
        for (int i = 0; i < idle.vertices().length / 3; i++) {
            var p = vertex(idle.vertices(), i).sub(lip).mul(scale).rotate(orient);
            float px = p.x * projection.m00(), py = p.y * projection.m11(), z = p.z * .86f;
            depth = Math.max(depth, Math.max((px + z) / (.86f - x), (-px + z) / (.86f + x)));
            depth = Math.max(depth, Math.max((py + z) / (.86f - y), (-py + z) / (.86f + y)));
        }
        return new Matrix4f().translation(x * depth / projection.m00(), y * depth / projection.m11(), -depth)
                .rotate(orient).scale(scale).translate(-lip.x, -lip.y, -lip.z);
    }

    private static void assertStableDepth(Matrix4f hand, float[] vertices) {
        float nearest = Float.POSITIVE_INFINITY;
        var vertex = new Vector3f();
        for (int i = 0; i < vertices.length; i += 3) {
            hand.transformPosition(vertex.set(vertices[i], vertices[i + 1], vertices[i + 2]));
            nearest = Math.min(nearest, -vertex.z);
        }
        assertTrue(nearest > .20f, () -> "Launcher approached the hand near plane: " + hand);
    }

    private static void verifyProjectedLip(Matrix4f projection, Matrix4f fit, DevastatorPose.Sample sample,
                                           Quaternionf recoil) {
        var hand = new Matrix4f().rotateX(.041f).rotateY(-.033f).rotateZ(.025f).mul(fit).rotate(recoil);
        assertStableDepth(hand, sample.vertices());
        var lip = hand.transformPosition(sample.lip());
        var bore = hand.transformDirection(new Vector3f(sample.bore())).normalize();
        var forward = new Vec3(.48, -.35, -.81).normalize();
        for (int eyeSide : new int[]{-1, 1}) {
            var handClip = new Matrix4f(projection).m20(eyeSide * .03f);
            var eye = new Vec3(-2 + eyeSide * .03, 1.27, 8);
            var launch = new Vec3(-2, 1.27, 8).add(forward.scale(.55)).add(.18, -.19, .10);
            var worldClip = new Matrix4f().perspective(1.43f, 16f / 9, .05f, 128).m20(-eyeSide * .04f)
                    .rotateZ(-.026f).lookAlong((float) forward.x, (float) forward.y, (float) forward.z, 0, 1, 0);
            var socket = DevastatorMuzzleView.lift(handClip, new Matrix4f(worldClip).invert(), lip, bore,
                    eye, forward, launch);
            assertNotNull(socket, "The animated lip must still be projectable");
            var at = socket.lip().subtract(eye);
            var worldScreen = worldClip.transformProject(new Vector3f((float) at.x, (float) at.y, (float) at.z));
            var screen = handClip.transformProject(new Vector3f(lip));
            assertEquals(screen.x, worldScreen.x, 1e-5);
            assertEquals(screen.y, worldScreen.y, 1e-5);
            var joined = DevastatorLaunchVisual.join(launch, forward, launch, forward, socket, eye, 0,
                    (a, b) -> true, bounds -> true);
            assertNotNull(joined, "Visible muzzle joins to the same accepted missile");
            assertEquals(0, socket.lip().distanceTo(joined.exhaust()), 1e-7);
            assertNull(DevastatorLaunchVisual.join(launch, forward, launch, forward, socket, eye, 0,
                    (a, b) -> false, bounds -> true));
        }
    }

    private static final int GRID = 160;

    private static double coverage(Matrix4f clip, float[] vertices, int[] indices) {
        int filled = 0;
        for (boolean pixel : silhouette(clip, vertices, indices)) if (pixel) filled++;
        return (double) filled / (GRID * GRID);
    }

    private static boolean coversReticle(Matrix4f clip, float[] vertices, int[] indices) {
        var mask = silhouette(clip, vertices, indices);
        for (int y = GRID / 2 - 3; y < GRID / 2 + 3; y++)
            for (int x = GRID / 2 - 3; x < GRID / 2 + 3; x++)
                if (mask[y * GRID + x]) return true;
        return false;
    }

    // Rasterize the union of the indexed triangles. A bounding box would count empty
    // corners; counting vertices would penalize the intentional lower-edge crop.
    private static boolean[] silhouette(Matrix4f clip, float[] vertices, int[] indices) {
        var projected = new Vector3f[vertices.length / 3];
        for (int i = 0; i < projected.length; i++)
            projected[i] = clip.transformProject(vertex(vertices, i)).add(1, 1, 0).mul(GRID * .5f);
        var mask = new boolean[GRID * GRID];
        for (int i = 0; i < indices.length; i += 3) {
            var a = projected[indices[i]];
            var b = projected[indices[i + 1]];
            var c = projected[indices[i + 2]];
            float area = edge(a, b, c.x, c.y);
            if (Math.abs(area) < 1e-4f) continue;
            int minX = Math.max(0, (int) Math.floor(Math.min(a.x, Math.min(b.x, c.x))));
            int minY = Math.max(0, (int) Math.floor(Math.min(a.y, Math.min(b.y, c.y))));
            int maxX = Math.min(GRID - 1, (int) Math.floor(Math.max(a.x, Math.max(b.x, c.x))));
            int maxY = Math.min(GRID - 1, (int) Math.floor(Math.max(a.y, Math.max(b.y, c.y))));
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    if (area * edge(a, b, x + .5f, y + .5f) >= 0
                            && area * edge(b, c, x + .5f, y + .5f) >= 0
                            && area * edge(c, a, x + .5f, y + .5f) >= 0) mask[y * GRID + x] = true;
                }
            }
        }
        return mask;
    }

    private static float edge(Vector3f a, Vector3f b, float x, float y) {
        return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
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
