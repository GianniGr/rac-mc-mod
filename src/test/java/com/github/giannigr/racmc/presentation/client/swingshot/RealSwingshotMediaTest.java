package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotAttachmentReference;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import net.minecraft.world.phys.Vec3;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealSwingshotMediaTest {
    @TempDir Path temp;

    @Test void ntsc() throws Exception {
        verify("RACMC_SWINGSHOT_NTSC_ISO", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void pal() throws Exception {
        verify("RACMC_SWINGSHOT_PAL_ISO", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), variable + " not supplied");
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        Path unused = temp.resolve("unused-media.properties");
        try (var media = new Rac1MediaManager(validator, unused)) {
            // Same verified-handle admission as start(), without persisting the selection.
            var begin = Rac1MediaManager.class.getDeclaredMethod("begin", Path.class, boolean.class);
            begin.setAccessible(true);
            begin.invoke(media, Path.of(selection).toAbsolutePath().normalize(), false);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() - deadline < 0) Thread.sleep(25);
            assertTrue(media.isReady(), "Full retail admission failed");
            assertEquals(media.bytesTotal(), media.bytesRead());
            String key = revision.label() + "|" + profile.productCode() + "|" + profile.imageSha1();
            try (var lease = media.lease(media.configuredPath().orElseThrow(), key)) {
                var art = SwingshotMedia.read(lease);
                assertTrue(art.unavailable().isEmpty(), () -> art.unavailable().toString());
                var idle = SwingshotPose.item(art.item(), false, Float.POSITIVE_INFINITY);
                var cuff = SwingshotAttachmentReference.verify(lease, art.item(), idle.points());
                assertEquals(cuff.centerX(), SwingshotWrist.CUFF_X, .00003f);
                assertEquals(cuff.centerY(), SwingshotWrist.CUFF_Y, .00003f);
                assertEquals(cuff.halfWidth(), SwingshotWrist.CUFF_HALF_WIDTH, .00003f);
                assertEquals(cuff.halfDepth(), SwingshotWrist.CUFF_HALF_DEPTH, .00003f);
                assertEquals(208, art.item().classNumber());
                assertEquals(209, art.hook().classNumber());
                assertEquals(758, art.pullTarget().classNumber());
                assertEquals(803, art.swingTarget().classNumber());
                assertNotNull(art.cable());
                assertEquals(3, art.cues().size());
                assertEquals(144, art.cues().get(0).cueId());
                assertEquals(145, art.cues().get(1).cueId());
                assertEquals(146, art.cues().get(2).cueId());
                for (var cue : art.cues()) {
                    assertEquals(22050f, cue.rate());
                    assertFalse(cue.repeat());
                    assertTrue(cue.gain() > 0);
                }
                float[] joint = Rac1AttachmentSampler.sample(art.item(), "sequence_1", 0, 0).orElseThrow();
                for (float channel : joint) assertTrue(Float.isFinite(channel));
                assertTrue(joint[12] * joint[12] + joint[13] * joint[13] + joint[14] * joint[14] < 1);
                // The original dock is above the cuff (+Y), past the wrist toward the palm (+Z).
                assertEquals(.20672f, joint[13], .00003f);
                assertEquals(.24881f, joint[14], .00003f);
                verifyPoses(art);
                System.out.printf("%s held chain joint0=%s at [%.5f %.5f %.5f], cable %dx%d%n",
                        revision.label(), Arrays.toString(art.item().attachmentChain(0)),
                        joint[12], joint[13], joint[14], art.cable().width(), art.cable().height());
                media.invalidateLeases();
                assertThrows(IOException.class, () -> SwingshotMedia.read(lease));
            }
        }
        assertFalse(Files.exists(unused));
    }

    private static void verifyPoses(SwingshotMedia art) throws Exception {
        var item = art.item();
        var launch = SwingshotPose.item(item, true, .08f);
        assertFalse(Arrays.equals(SwingshotPose.item(item, false, Float.POSITIVE_INFINITY).points(), launch.points()));
        assertFalse(Arrays.equals(SwingshotPose.hook(art.hook(), true, false, .06f).points(),
                SwingshotPose.sample(art.hook(), 7, 0, false).points()));
        var projection = new Matrix4f().perspective(1.3f, 16f / 9, .05f, 100);
        Vec3 camera = new Vec3(4, 5, 6);
        Vec3 forward = new Vec3(0, 0, -1);
        Vec3 serverOrigin = camera.add(.2, -.2, -.4);
        for (boolean slim : new boolean[] {false, true}) {
            var idle = SwingshotWrist.worn(SwingshotPose.item(item, false, Float.POSITIVE_INFINITY), slim);
            for (boolean left : new boolean[] {false, true}) {
                var first = SwingshotWrist.inFirstPerson(left, slim);
                var wrist = first.getTranslation(new Vector3f());
                var dock = new Matrix4f(first).translate(idle.joint()).getTranslation(new Vector3f());
                var barrel = first.transformDirection(new Vector3f(0, 0, 1)).normalize();
                var aboveWrist = new Vector3f(dock).sub(wrist);
                aboveWrist.fma(-aboveWrist.dot(barrel), barrel);
                System.out.printf("First-person %s %s dock height across forearm: %.6f%n",
                        slim ? "Alex" : "Steve", left ? "left" : "right", aboveWrist.y);
                assertTrue(aboveWrist.y > 0, "Docked hook is below the first-person wrist");
                assertEquals(first.transformPosition(new Vector3f(idle.joint())), dock);
            }
            for (int seq : new int[] {0, 1, 3, 4}) {
                var source = SwingshotPose.sample(item, seq, .08f, true);
                var worn = SwingshotWrist.worn(source, slim);
                assertNotSame(source.points(), worn.points());
                for (float channel : worn.normals()) assertTrue(Float.isFinite(channel));
                for (boolean left : new boolean[] {false, true}) {
                    var first = SwingshotWrist.inFirstPerson(left, slim);
                    Vector3f original = source.joint();
                    var cableJoint = first.transformPosition(SwingshotWrist.fitPoint(original.x, original.y, original.z,
                            slim, new Vector3f()));
                    assertEquals(first.transformPosition(new Vector3f(worn.joint())), cableJoint);
                    Vec3 worldJoint = SwingshotCable.firstPersonJoint(projection, new Matrix4f(projection).invert(),
                            cableJoint, camera, forward, serverOrigin);
                    assertNotNull(worldJoint);
                    assertEquals(left, worldJoint.x < camera.x);
                }
            }
        }
        var observerPalm = new Matrix4f().translation(.3f, -.4f, -8).rotateX(-1.1f)
                .mul(SwingshotWrist.inArm(false, false));
        var observerJoint = observerPalm.transformPosition(SwingshotWrist.worn(launch, false).joint());
        Vec3 origin = camera.add(observerJoint.x, observerJoint.y, observerJoint.z);
        Vec3 hook = origin.add(0, .6, -8);
        var strip = SwingshotCable.strip(origin, hook, camera, .1, true, area -> true);
        assertFalse(strip.isEmpty());
        assertEquals(origin, strip.getFirst().low().lerp(strip.getFirst().high(), .5));
        assertEquals(hook, strip.getLast().low().lerp(strip.getLast().high(), .5));
        verifyRotatedWristSockets(art);
        verifyItemPreviews(art);
    }

    private static void verifyRotatedWristSockets(SwingshotMedia art) {
        var checks = new ArrayList<Executable>();
        for (boolean slim : new boolean[] {false, true}) {
            var model = SwingshotWristTest.rotatedPlayerModel(slim);
            for (boolean left : new boolean[] {false, true}) {
                var arm = left ? model.leftArm : model.rightArm;
                var rawArm = new PoseStack();
                arm.translateAndRotate(rawArm);
                var expected = new Matrix4f(rawArm.last().pose()).mul(SwingshotWrist.inArm(left, slim));
                var held = SwingshotWristTest.nativeGrip(model, left)
                        .mul(SwingshotWrist.inThirdPerson(left, slim, slim ? arm : null));
                var offset = held.getTranslation(new Vector3f()).sub(expected.getTranslation(new Vector3f()));
                String hand = (slim ? "Alex " : "Steve ") + (left ? "left" : "right");
                System.out.printf("%s wrist offset: (%.6f, %.6f, %.6f) blocks, length %.6f%n",
                        hand, offset.x, offset.y, offset.z, offset.length());
                checks.add(() -> assertTrue(offset.length() < 1e-6f, hand + " wrist offset: " + offset));
                for (int seq : new int[] {0, 1, 3, 4}) {
                    for (float seconds : new float[] {0, .08f, .22f}) {
                        var source = SwingshotPose.sample(art.item(), seq, seconds, true);
                        var joint = SwingshotWrist.worn(source, slim).joint();
                        var socket = held.transformPosition(new Vector3f(joint));
                        var intended = expected.transformPosition(new Vector3f(joint));
                        checks.add(() -> assertTrue(socket.distance(intended) < 1e-6f, hand + " socket"));
                    }
                }
            }
        }
        assertAll("Rotated native wrists and shared cable/dock sockets", checks);
    }

    private static void verifyItemPreviews(SwingshotMedia art) {
        Object[] originals = {art.item(), art.pullTarget(), art.swingTarget()};
        int[] triangles = {964, 264, 528};
        for (var role : SwingshotItemRendering.Role.values()) {
            var preview = SwingshotItemPreview.read(art, role);
            assertSame(originals[role.ordinal()], preview.body().asset());
            assertEquals(triangles[role.ordinal()], preview.body().mesh().triangleCount());
            assertTrue(preview.body().textures().length > 0);
            var pose = new PoseStack();
            pose.translate(8, 8, 150);
            pose.scale(16, -16, 16);
            pose.translate(-.5, -.5, -.5);
            var before = new Matrix4f(pose.last().pose());
            var draw = new GuiVertices();
            Set<RenderType> expectedTypes = new HashSet<>();
            preview.draw(ItemDisplayContext.GUI, pose, draw::buffer, 0, piece -> {
                var ids = new ResourceLocation[piece.textures().length];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = ResourceLocation.fromNamespaceAndPath("racmc", "gui_test/"
                            + (piece == preview.hook() ? "hook" : role.inventory.id().getPath()) + "/" + i);
                }
                for (var run : Rac1MeshRenderer.materialRuns(piece.mesh().indices(), piece.mesh().materials(), ids.length)) {
                    assertTrue(run.slot() >= 0, "Original mesh has an unresolved material");
                    expectedTypes.add(RenderType.entityCutoutNoCull(ids[run.slot()]));
                }
                return ids;
            });
            assertEquals(before, pose.last().pose());
            assertEquals(expectedTypes, draw.types);
            int hookTriangles = 0;
            if (role == SwingshotItemRendering.Role.GADGET) {
                assertSame(art.hook(), preview.hook().asset());
                assertEquals(470, preview.hook().mesh().triangleCount());
                assertEquals(6, Arrays.stream(preview.hook().mesh().materials()).filter(slot -> slot == 1).count());
                assertEquals(0xffffffff, preview.hook().textures()[1].pixel(0, 0));
                hookTriangles = 470;
            } else {
                assertNull(preview.hook());
            }
            assertEquals(4 * (triangles[role.ordinal()] + hookTriangles), draw.vertices);
            assertEquals(draw.vertices, draw.litVertices);
        }
    }

    private static final class GuiVertices implements VertexConsumer {
        final Set<RenderType> types = new HashSet<>();
        int vertices;
        int litVertices;

        VertexConsumer buffer(RenderType type) {
            types.add(type);
            return this;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            assertTrue(new Vector3f(x - 8, y - 8, z - 150).length() <= 6.42f, "Mesh exceeds the GUI slot fit");
            vertices++;
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) {
            assertEquals(Rac1MeshRenderer.FULL_LIGHT, u | (v << 16));
            litVertices++;
            return this;
        }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
