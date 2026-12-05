package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.games.rac1.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.gameplay.weapons.RangedArmPose;
import java.nio.file.Path;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.minecraft.world.phys.Vec3;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RACMC_P81_IMAGE", matches = ".+")
class RealDiscVisibombViewTest {
    @Test void fitsBothHandsAtThreeFovsAndKeepsTheRenderedAndVisibleLaunchOriginTogether() throws Exception {
        var validator = new Rac1DiscValidator();
        try (var checked = validator.inspect(Path.of(System.getenv("RACMC_P81_IMAGE")))) {
            assertTrue(checked.isSupported(), "A full-image-verified retail revision is required");
            var image = checked.image();
            assertEquals(System.getenv("RACMC_P81_REVISION"), image.revision().name());
            var profile = validator.catalog().profiles().stream()
                    .filter(item -> item.revision() == image.revision()).findFirst().orElseThrow();
            var weapon = VisibombMedia.readVerified(image, profile.imageSha1()).weapon();
            var idle = VisibombHeldPose.sample(weapon, 1, 0);
            var indices = weapon.mesh().indices();
            for (float fov : new float[]{60, 70, 90}) {
                for (float aspect : new float[]{4 / 3F, 16 / 9F, 21 / 9F}) {
                    for (boolean left : new boolean[]{false, true}) {
                        var proj = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05F, 100);
                        var fit = VisibombHeldPose.firstPerson(proj, left, idle);
                        assertNotNull(fit);
                        var mouth = fit.transformPosition(new Vector3f(idle.mouth()));
                        var ndc = proj.transformProject(new Vector3f(mouth));
                        assertEquals(left ? -VisibombHeldPose.SIDE : VisibombHeldPose.SIDE, ndc.x, 1e-5);
                        assertEquals(VisibombHeldPose.LOW, ndc.y, 1e-5);
                        var screen = new Matrix4f(proj).mul(fit);
                        assertTrue(coverage(screen, idle.vertices(), indices) > .027,
                                "The distinct receiver must remain readable after viewport crop");
                        for (int seq : new int[]{0, 3}) {
                            double max = 0;
                            for (float time : weapon.animations()[seq].times()) {
                                max = Math.max(max,
                                        coverage(screen, VisibombHeldPose.sample(weapon, seq, time).vertices(), indices));
                            }
                            assertTrue(max > .024, "Visible key coverage in sequence " + seq + ": " + max);
                        }
                        var forward = new Vec3(0, 0, -1);
                        var accepted = new Vec3(left ? -.24 : .24, -.30, -.68);
                        var world = new Matrix4f().perspective((float) Math.toRadians(fov + 5), aspect, .05F, 100);
                        var lifted = VisibombHeldPose.lift(proj, new Matrix4f(world).invert(), mouth, Vec3.ZERO, forward, accepted);
                        assertNotNull(lifted);
                        var liftedNdc = world.transformProject(new Vector3f((float) lifted.x, (float) lifted.y, (float) lifted.z));
                        assertEquals(ndc.x, liftedNdc.x, 1e-5);
                        assertEquals(ndc.y, liftedNdc.y, 1e-5);
                        assertEquals(0, lifted.distanceTo(VisibombHeldPose.join(accepted, accepted, lifted)), 1e-6);
                        assertEquals(accepted.add(0, 0, -1.5), VisibombHeldPose.join(accepted.add(0, 0, -1.5), accepted, lifted));
                    }
                }
            }
            for (boolean left : new boolean[]{false, true}) {
                for (boolean slim : new boolean[]{false, true}) {
                    for (boolean crouch : new boolean[]{false, true}) {
                        for (float pitch : new float[]{-55, 0, 43}) assertPalm(idle, left, slim, crouch, pitch);
                    }
                }
            }
        }
    }

    private static double coverage(Matrix4f projection, float[] vertices, int[] indices) {
        int width = 64, height = 48;
        boolean[] covered = new boolean[width * height];
        var a = new Vector3f();
        var b = new Vector3f();
        var c = new Vector3f();
        for (int i = 0; i < indices.length; i += 3) {
            ndc(projection, vertices, indices[i], a);
            ndc(projection, vertices, indices[i + 1], b);
            ndc(projection, vertices, indices[i + 2], c);
            if (!a.isFinite() || !b.isFinite() || !c.isFinite()) continue;
            assertFalse(inside(0, 0, a, b, c), "No indexed receiver triangle may occlude the aim center");
            int x0 = Math.clamp((int) ((1 + Math.min(a.x, Math.min(b.x, c.x))) * width / 2), 0, width - 1);
            int x1 = Math.clamp((int) ((1 + Math.max(a.x, Math.max(b.x, c.x))) * width / 2), 0, width - 1);
            int y0 = Math.clamp((int) ((1 + Math.min(a.y, Math.min(b.y, c.y))) * height / 2), 0, height - 1);
            int y1 = Math.clamp((int) ((1 + Math.max(a.y, Math.max(b.y, c.y))) * height / 2), 0, height - 1);
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                if (inside(2F * (x + .5F) / width - 1, 2F * (y + .5F) / height - 1, a, b, c)) covered[y * width + x] = true;
            }
        }
        int count = 0;
        for (boolean pixel : covered) if (pixel) count++;
        return count / (double) covered.length;
    }

    private static void ndc(Matrix4f projection, float[] vertices, int index, Vector3f out) {
        int at = index * 3;
        projection.transformProject(out.set(vertices[at], vertices[at + 1], vertices[at + 2]));
    }

    private static boolean inside(float x, float y, Vector3f a, Vector3f b, Vector3f c) {
        if (Math.abs(edge(c.x, c.y, a, b)) < 1e-8) return false;
        float ab = edge(x, y, a, b), bc = edge(x, y, b, c), ca = edge(x, y, c, a);
        return ab >= 0 && bc >= 0 && ca >= 0 || ab <= 0 && bc <= 0 && ca <= 0;
    }

    private static float edge(float x, float y, Vector3f a, Vector3f b) {
        return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
    }

    private static void assertPalm(VisibombHeldPose.Sample idle, boolean left, boolean slim, boolean crouch, float pitch) {
        var arm = RangedArmPose.resolve(.21F, (float) Math.toRadians(pitch), left, false, 0, 45, crouch, slim);
        var pivot = arm.pivot();
        var rotation = arm.degrees();
        var palm = new Matrix4f().rotateY((float) Math.toRadians(143)).scale(-.9375F, -.9375F, .9375F)
                .translate(0, -1.501F, 0).translate((float) pivot.x() / 16F, (float) pivot.y() / 16F, (float) pivot.z() / 16F)
                .rotateZYX((float) Math.toRadians(rotation.z()), (float) Math.toRadians(rotation.y()), (float) Math.toRadians(rotation.x()))
                .rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI).translate(left ? -1F / 16 : 1F / 16, .125F, -.625F);
        var world = new Matrix4f(palm);
        VisibombHeldPose.alignPalm(world, 37, pitch);
        assertEquals(0, world.transformPosition(VisibombHeldPose.grip()).distance(palm.getTranslation(new Vector3f())), 1e-5);
        assertEquals(.871875, world.transformDirection(new Vector3f(0, 0, 1)).length(), 1e-5);
        assertTrue(world.transformDirection(new Vector3f(1, 0, 0)).normalize().y >= .57F);
        var mouth = VisibombHeldPose.vec(world.transformPosition(new Vector3f(idle.mouth())));
        assertEquals(0, mouth.distanceTo(VisibombHeldPose.join(mouth.add(0, 0, .4), mouth.add(0, 0, .4), mouth)), 1e-6);
    }
}
