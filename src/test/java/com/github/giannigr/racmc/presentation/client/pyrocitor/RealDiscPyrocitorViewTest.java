package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RACMC_P66_IMAGE", matches = ".+")
class RealDiscPyrocitorViewTest {
    @Test void measuresSourceGripNozzleAndFlames() throws Exception {
        var validator = new Rac1DiscValidator();
        try (var checked = validator.inspect(Path.of(System.getenv("RACMC_P66_IMAGE")))) {
            assertTrue(checked.isSupported(), "Expected an exact verified retail revision");
            var image = checked.image();
            assertEquals(System.getenv("RACMC_P66_REVISION"), image.revision().name());
            var profile = validator.catalog().profiles().stream()
                    .filter(candidate -> candidate.revision() == image.revision()).findFirst().orElseThrow();
            var media = PyrocitorMedia.load(image, profile.imageSha1());
            var weapon = media.weapon();
            var idle = PyrocitorPose.idle(weapon);
            var nozzle = Rac1AttachmentSampler.sample(weapon, "sequence_1", 0, 0).orElseThrow();
            assertArrayEquals(new float[]{.19602437f, .00000996f, 1.1200494f},
                    Arrays.copyOfRange(nozzle, 12, 15), 1e-6f);
            var bounds = Rac1ImportedItemPose.bounds(idle.vertices());
            assertArrayEquals(new float[]{-.2947998f, -.41299453f, -.077718094f, .4864502f, .16785668f, 1.2213135f},
                    bounds, 1e-6f);
            var stance = Rac1AssetExtractor.readAnimatedAsset(Rac1LevelAssets.load(image, 1), 0);
            var clip = Arrays.stream(stance.animations())
                    .filter(animation -> animation.name().equals("ratchet_sequence_51")).findFirst().orElseThrow();
            float[] hand = Rac1AnimationEvaluator.evaluateChain(stance.skeleton(), clip, 0);
            assertEquals(56, stance.attachmentChain(0)[stance.attachmentChain(0).length - 1]);
            var grip = new Matrix4f().set(hand, 56 * 16);
            assertTrue(grip.transformDirection(new Vector3f(1, 0, 0)).normalize().y > .99f);
            assertTrue(grip.transformDirection(idle.bore()).normalize().x > .999f);
            double zMaxNearBore = Double.NEGATIVE_INFINITY;
            for (int index : weapon.mesh().indices()) {
                int at = index * 3;
                var p = idle.vertices();
                if (Math.hypot(p[at] - nozzle[12], p[at + 1] - nozzle[13]) < .19) {
                    zMaxNearBore = Math.max(zMaxNearBore, p[at + 2]);
                }
            }
            assertEquals(1.2213135, zMaxNearBore, 1e-6);
            assertEquals(zMaxNearBore, idle.lip().z, 1e-6);
            for (var sprite : media.flame()) {
                var p = sprite.texture().pixels();
                int peak = 0, count = 0;
                for (int i = 0; i < p.length; i += 4) {
                    peak = Math.max(peak, p[i] & 255);
                    if ((p[i] & 255) >= 96) count++;
                }
                assertEquals(255, peak);
                assertTrue(count >= 561 && count <= 683);
            }
            assertEquals(32, media.glow().id());
            assertHandFit(idle, weapon.mesh().indices());
            assertPalms(idle, bounds);
        }
    }

    private static void assertHandFit(PyrocitorPose.Model model, int[] indices) {
        double low = 1, high = 0;
        for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
            for (int fov : new int[]{60, 70, 90}) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 100);
                for (boolean left : new boolean[]{true, false}) {
                    var fit = PyrocitorPose.firstPerson(projection, left, model);
                    var screen = new Matrix4f(projection).mul(fit);
                    var lip = screen.transformProject(model.lip());
                    assertEquals(left ? -.41 : .41, lip.x, 1e-5);
                    assertEquals(-.44, lip.y, 1e-5);
                    assertTrue(fit.transformDirection(model.bore()).normalize().z < -.99999f);
                    assertTrue(fit.transformDirection(new Vector3f(1, 0, 0)).normalize().y > .99999f);
                    var worldProjection = new Matrix4f().perspective((float) Math.toRadians(fov + 10), aspect, .05f, 160);
                    var direction = new Vec3(0, 0, -1);
                    var from = new Vec3(left ? -.24 : .24, -.32, -.65);
                    var end = from.add(direction.scale(6));
                    var socket = PyrocitorView.lift(projection, new Matrix4f(worldProjection).invert(),
                            fit.transformPosition(model.lip()), fit.transformDirection(model.bore()).normalize(),
                            Vec3.ZERO, direction, from);
                    assertNotNull(socket);
                    var jet = PyrocitorJet.fit(from, end, socket, (a, b) -> null);
                    assertNotNull(jet);
                    assertTrue(socket.lip().distanceTo(jet.at(0)) < 1e-6);
                    assertTrue(jet.at(jet.length() / 2).distanceTo(socket.lip().lerp(end, .5)) < 1e-6);
                    assertTrue(end.distanceTo(jet.at(jet.length())) < 1e-6);
                    var vertices = model.vertices();
                    var projected = new Vector3f[vertices.length / 3];
                    float nearest = Float.POSITIVE_INFINITY;
                    for (int i = 0; i < projected.length; i++) {
                        var vertex = new Vector3f(vertices[3 * i], vertices[3 * i + 1], vertices[3 * i + 2]);
                        nearest = Math.min(nearest, -fit.transformPosition(new Vector3f(vertex)).z);
                        projected[i] = screen.transformProject(vertex);
                    }
                    assertTrue(nearest > .30f);
                    double coverage = coverage(projected, indices);
                    assertTrue(coverage > .025, "Held model must remain readable after viewport crop");
                    low = Math.min(low, coverage);
                    high = Math.max(high, coverage);
                    if (fov == 70 && aspect == 16f / 9) {
                        System.out.printf("FP 70deg 16:9 %s lip depth %.4f, viewport %.2f%%%n",
                                left ? "left" : "right", -fit.transformPosition(model.lip()).z, 100 * coverage);
                    }
                }
            }
        }
        System.out.printf("FP cropped viewport across tested projections %.2f–%.2f%%%n", low * 100, high * 100);
    }

    private static double coverage(Vector3f[] points, int[] indices) {
        int width = 128, height = 80;
        boolean[] occupied = new boolean[width * height];
        for (int i = 0; i < indices.length; i += 3) {
            var a = points[indices[i]];
            var b = points[indices[i + 1]];
            var c = points[indices[i + 2]];
            int x0 = Math.max(0, (int) Math.floor((Math.min(a.x, Math.min(b.x, c.x)) + 1) * width / 2));
            int x1 = Math.min(width - 1, (int) Math.ceil((Math.max(a.x, Math.max(b.x, c.x)) + 1) * width / 2));
            int y0 = Math.max(0, (int) Math.floor((Math.min(a.y, Math.min(b.y, c.y)) + 1) * height / 2));
            int y1 = Math.min(height - 1, (int) Math.ceil((Math.max(a.y, Math.max(b.y, c.y)) + 1) * height / 2));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    float px = 2 * (x + .5f) / width - 1, py = 2 * (y + .5f) / height - 1;
                    float ab = edge(a, b, px, py), bc = edge(b, c, px, py), ca = edge(c, a, px, py);
                    if (ab > 0 && bc > 0 && ca > 0 || ab < 0 && bc < 0 && ca < 0) occupied[y * width + x] = true;
                }
            }
        }
        assertFalse(occupied[height / 2 * width + width / 2], "Aim center must remain open");
        int visible = 0;
        for (boolean covered : occupied) if (covered) visible++;
        return (double) visible / occupied.length;
    }

    private static float edge(Vector3f a, Vector3f b, float x, float y) {
        return (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x);
    }

    private static void assertPalms(PyrocitorPose.Model idle, float[] bounds) {
        for (int arm : new int[]{-1, 1}) {
            for (boolean slim : new boolean[]{true, false}) {
                for (float pitch : new float[]{-35, 0, 35}) {
                    // Standing vanilla player origin, dominant arm in CROSSBOW_HOLD,
                    // then ItemInHandLayer's wrist transform, with body yaw 37.
                    float yaw = (float) Math.toRadians(37);
                    float tilt = (float) Math.toRadians(pitch);
                    var palm = new Matrix4f().rotateY((float) Math.PI - yaw).scale(-.9375f, -.9375f, .9375f)
                            .translate(0, -1.501f, 0).translate(-arm * (slim ? 4.5f : 5) / 16, (slim ? 2.5f : 2) / 16, 0)
                            .rotateY(-arm * .30f).rotateX(-(float) Math.PI / 2 + tilt + .1f)
                            .rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI).translate(arm / 16f, .125f, -.625f);
                    var world = new Matrix4f(palm).mul(PyrocitorPose.thirdPerson(palm, 37, pitch));
                    assertEquals(palm.getTranslation(new Vector3f()), world.getTranslation(new Vector3f()));
                    var bore = world.transformDirection(idle.bore()).normalize();
                    var expected = new Vector3f(0, 0, 1).rotateX(tilt).rotateY(-yaw);
                    assertTrue(bore.dot(expected) > .99999f);
                    assertTrue(world.transformDirection(new Vector3f(1, 0, 0)).normalize().y > .80f);
                    assertEquals(.804, (bounds[5] - bounds[2]) * world.transformDirection(idle.bore()).length(), .001);

                    var direction = new Vec3(expected.x, expected.y, expected.z).normalize();
                    var from = new Vec3(-Math.cos(yaw) * .24 * arm, 1.62 - .32, -Math.sin(yaw) * .24 * arm)
                            .add(direction.scale(.65));
                    var end = from.add(direction.scale(6));
                    var tip = world.transformPosition(idle.lip());
                    var lip = new Vec3(tip.x, tip.y, tip.z);
                    var jet = PyrocitorJet.fit(from, end, new PyrocitorJet.Socket(lip, direction), (a, b) -> null);
                    assertNotNull(jet);
                    assertTrue(lip.distanceTo(jet.at(0)) < 1e-6,
                            "Visible world lip must join the accepted open span");
                    assertTrue(jet.at(jet.length() / 2).distanceTo(lip.lerp(end, .5)) < 1e-6);
                    assertTrue(jet.at(jet.length()).distanceTo(end) < 1e-6);
                }
            }
        }
    }
}
