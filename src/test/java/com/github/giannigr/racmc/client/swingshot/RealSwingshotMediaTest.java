package com.github.giannigr.racmc.client.swingshot;

import com.github.giannigr.racmc.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.asset.SwingshotMedia;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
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
        for (boolean left : new boolean[] {false, true}) {
            var pose = new PoseStack();
            SwingshotItemRendering.firstPersonTransform(pose, left);
            var cameraJoint = pose.last().pose().transformPosition(new Vector3f(launch.joint()));
            Vec3 worldJoint = SwingshotCable.firstPersonJoint(projection, new Matrix4f(projection).invert(),
                    cameraJoint, camera, forward, serverOrigin);
            assertNotNull(worldJoint);
            assertEquals(left, worldJoint.x < camera.x);
        }
        var observerPalm = new Matrix4f().translation(.3f, -.4f, -8)
                .rotate(SwingshotItemRendering.forward(new Vec3(0, 0, -1)));
        var observerJoint = observerPalm.transformPosition(new Vector3f(launch.joint()));
        Vec3 origin = camera.add(observerJoint.x, observerJoint.y, observerJoint.z);
        Vec3 hook = origin.add(0, .6, -8);
        var strip = SwingshotCable.strip(origin, hook, camera, .1, true, area -> true);
        assertFalse(strip.isEmpty());
        assertEquals(origin, strip.getFirst().low().lerp(strip.getFirst().high(), .5));
        assertEquals(hook, strip.getLast().low().lerp(strip.getLast().high(), .5));
    }
}
