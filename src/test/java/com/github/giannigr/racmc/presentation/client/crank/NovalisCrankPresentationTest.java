package com.github.giannigr.racmc.presentation.client.crank;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CrankRig;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.games.rac1.audio.NovalisCrankAudio;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.CameraType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisCrankPresentationTest {
    @TempDir Path temp;

    @Test
    void ntscArtCameraPoseAndAudio() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void palArtCameraPoseAndAudio() throws Exception {
        verify("RACMC_NOVALIS_LEVEL_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    @Test
    void onlyTheActuatedMobyPlacementsMatchTheCrankArt() {
        assertTrue(NovalisCrankArt.matches(placement(296, Rac1LevelArt.SceneryKind.MOBY, 280)));
        assertFalse(NovalisCrankArt.matches(placement(296, Rac1LevelArt.SceneryKind.TIE, 280)));
        assertFalse(NovalisCrankArt.matches(placement(296, Rac1LevelArt.SceneryKind.MOBY, 665)));
        assertFalse(NovalisCrankArt.matches(placement(295, Rac1LevelArt.SceneryKind.MOBY, 280)));
        assertFalse(NovalisCrankArt.matches(placement(295, Rac1LevelArt.SceneryKind.MOBY, -1)));
    }

    private static Rac1LevelArt.Instance placement(int id, Rac1LevelArt.SceneryKind kind, int sourceClass) {
        return new Rac1LevelArt.Instance(id, new Rac1LevelArt.ClassKey(kind, sourceClass), 0, 0,
                new Rac1LevelArt.Transform(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0),
                new Rac1LevelArt.Bounds(0, 0, 0, 1, 1, 1), List.of());
    }

    @Test
    void curveKeepsItsAcceptedClockAndReturnsByTheSourceRate() {
        var initial = new CrankCameraCurve.Pose(new Vec3(4, 66, 0), 0, 0, 0);
        var target = new NovalisCrankArt.Camera(165, 137, 64, -.2, .1, -1.5, 1, 0);
        var feet = new Vec3(0, 65, 0);
        var camera = new CrankCameraCurve(initial, feet, target);
        assertEquals(initial, camera.acceptedPose());
        camera.advance(1.0, feet);
        var midway = camera.acceptedPose();
        assertNotEquals(initial, midway);
        camera.advance(.9, feet);
        assertEquals(midway, camera.acceptedPose());
        camera.advance(3.0, feet);
        var goal = camera.acceptedPose();
        assertEquals(NovalisLevel.sourceToWorld(165, 137, 64), goal.eye());
        assertEquals(.1, goal.pitch(), 1e-8);
        assertEquals(1.5 - Math.PI / 2, goal.yaw(), 1e-8);
        camera.advance(5.0, feet.add(1, 0, 0));
        assertEquals(goal, camera.sample(.3));
        var returning = CrankCameraCurve.returning(goal, initial, 50.0 / 60);
        assertTrue(returning.eye().distanceTo(goal.eye().lerp(initial.eye(), .5)) < 1e-8);
        assertEquals((float) Math.toDegrees(-.2), goal.displayRoll(false), 1e-6F);
        assertEquals((float) Math.toDegrees(-.1), returning.displayRoll(false), 1e-6F);
        assertEquals(0F, goal.displayRoll(true));
        assertEquals(0F, returning.displayRoll(true));
        assertEquals((float) Math.toDegrees(-.2), goal.displayRoll(false), 1e-6F);
        assertEquals(goal, camera.sample(.3));
        assertEquals(initial, CrankCameraCurve.returning(goal, initial, 100.0 / 60));
    }

    @Test
    void cameraFallsBackWhenEitherTheSwingOrTheNearPlaneIsBlocked() {
        var desired = new CrankCameraCurve.Pose(new Vec3(4, 66, 0), 0, 0, 0);
        var actorEye = new Vec3(0, 66, 0);
        var previousEye = new Vec3(3, 66, 0);
        assertSame(desired, CrankCameraClearance.visible(desired, actorEye, previousEye, (a, b) -> true));
        assertNull(CrankCameraClearance.visible(desired, actorEye, previousEye,
                (a, b) -> !a.equals(previousEye)));
        assertNull(CrankCameraClearance.visible(desired, actorEye, previousEye, (a, b) -> b.y < 66.1));
    }

    @Test
    void onlyAnOperatorWithOriginalViewTakesAViewLeaseAndReleaseDoesNotOverrideF5() {
        var view = new AtomicReference<>(CameraType.FIRST_PERSON);
        var local = new CrankCameraLease();
        assertFalse(local.enter(false, true, view.get(), view::set));
        assertFalse(local.enter(true, false, view.get(), view::set));
        assertEquals(CameraType.FIRST_PERSON, view.get());
        assertTrue(local.enter(true, true, view.get(), view::set));
        assertTrue(local.owns(view.get()));
        local.close(view.get(), view::set);
        assertEquals(CameraType.FIRST_PERSON, view.get());
        assertFalse(local.enter(true, true, view.get(), view::set));

        view.set(CameraType.THIRD_PERSON_FRONT);
        var front = new CrankCameraLease();
        assertTrue(front.enter(true, true, view.get(), view::set));
        front.close(view.get(), view::set);
        assertEquals(CameraType.THIRD_PERSON_FRONT, view.get());

        var f5 = new CrankCameraLease();
        assertTrue(f5.enter(true, true, view.get(), view::set));
        view.set(CameraType.FIRST_PERSON);
        f5.perspectiveChanged(view.get());
        f5.close(view.get(), view::set);
        assertEquals(CameraType.FIRST_PERSON, view.get());
    }

    @Test
    void fittingTheWrenchKeepsItsJawSeatedAndDoesNotStretchTheAvatar() {
        var shoulder = new Vec3(.25, 1.4, .25);
        var jaw = new Vec3(.75, .7, .25);
        var preference = new Vec3(.4, 1.0, .45);
        var palm = CrankGrip.palm(shoulder, preference, jaw, .61, .4);
        assertNotNull(palm);
        assertEquals(.61, palm.distanceTo(shoulder), 1e-8);
        assertEquals(.4, palm.distanceTo(jaw), 1e-8);
        assertTrue(palm.z > shoulder.z);
        assertNull(CrankGrip.palm(shoulder, preference, jaw.add(3, 0, 0), .61, .4));
    }

    @Test
    void fittingTheRealNativeSocketWorksForBothHandednessAndSkinWidths() {
        var jaw = new Matrix4f().translation(.22f, .04f, .29f);
        for (boolean left : new boolean[] {false, true}) {
            for (boolean slim : new boolean[] {false, true}) {
                var arm = new WrenchSteveRig.Part(left ? 5 : -5, 2, 0, .6f, .28f, -.34f);
                var target = new Vec3(left ? .41 : -.41, .67, -.32);
                var fit = CrankGrip.fit(arm, left, slim, target, new Quaternionf().rotateY(.7f), jaw, 1.18f);
                assertNotNull(fit);
                var nativeHand = WrenchSteveRig.nativeSocket(new Matrix4f(), fit.arm(), left, slim);
                var wrench = new Matrix4f(nativeHand).mul(fit.itemAdjustment()).scale(1.18f);
                assertTrue(nativeHand.getTranslation(new Vector3f()).distance(wrench.getTranslation(new Vector3f()))
                        < 1e-5);
                var seated = wrench.mul(jaw).getTranslation(new Vector3f());
                assertTrue(seated.distance((float) target.x, (float) target.y, (float) target.z) < 1e-5,
                        () -> "Jaw at " + seated + ", expected " + target + ", left=" + left + ", slim=" + slim);
                assertEquals(arm.x(), fit.arm().x());
                assertEquals(arm.y(), fit.arm().y());
                assertEquals(arm.z(), fit.arm().z());
            }
        }
    }

    @Test
    void fallbackToolCanSeatAtTheAuthoredRingWithoutOriginalData() {
        var tool = new Matrix4f().translation(CrankActorPose.FALLBACK_JAW, 0, 0);
        for (var placement : NovalisCranks.PLACEMENTS) {
            var target = canonicalJaw(placement);
            for (boolean left : new boolean[] {false, true}) {
                var arm = new WrenchSteveRig.Part(left ? 5 : -5, 2, 0, 0, 0, 0);
                assertNotNull(CrankGrip.fit(arm, left, true, target, new Quaternionf(), tool,
                        WrenchActionGeometry.STEVE_MESH_SCALE));
            }
        }
    }

    private static Vec3 canonicalJaw(com.github.giannigr.racmc.gameplay.crank.CrankPlacement placement) {
        var feet = placement.anchor().add(placement.radial(0).scale(placement.radius())).add(0, .30, 0);
        var tangent = placement.tangent(0);
        float yaw = (float) Math.toDegrees(Math.atan2(-tangent.x, tangent.z));
        var socketFrame = WrenchSteveRig.world(feet.x, feet.y, feet.z, yaw);
        var bolt = placement.anchor().add(0, .735, 0);
        var jaw = socketFrame.invert().transformPosition(
                new Vector3f((float) bolt.x, (float) bolt.y, (float) bolt.z));
        return new Vec3(jaw.x, jaw.y, jaw.z);
    }

    @Test
    void audioUsesLiveAcceptedEdgesAndIgnoresRestoredOrRetransmittedState() {
        var plan = new CrankAudioPlan();
        assertEquals(CrankAudioPlan.QUIET, plan.accept(1, .2, true, false));
        assertEquals(CrankAudioPlan.QUIET, plan.accept(2, .4, true, false));
        assertEquals(CrankAudioPlan.QUIET, plan.accept(3, .4, false, false));
        assertTrue(plan.accept(4, .5, true, false).startTravel());
        assertEquals(CrankAudioPlan.QUIET, plan.accept(4, .5, true, false));
        var arrived = plan.accept(5, 1, true, true);
        assertTrue(arrived.stopTravel());
        assertTrue(arrived.arrive());
        assertTrue(arrived.complete());
        assertEquals(CrankAudioPlan.QUIET, plan.accept(6, 1, false, true));
        assertEquals(CrankAudioPlan.QUIET, plan.forget());
        assertEquals(CrankAudioPlan.QUIET, plan.accept(5, 1, false, true));
    }

    @Test
    void acceptedMotionChoosesLatchHoldAndHystereticNormalOrFastTurn() {
        var clock = new CrankPoseClock();
        assertEquals(Rac1CrankRig.Motion.LATCH, clock.advance(true, 1, .05f).motion());
        var hold = clock.advance(false, 0, .05f);
        assertEquals(Rac1CrankRig.Motion.HOLD, hold.motion());
        assertEquals(Rac1CrankRig.Motion.LATCH, hold.outgoing());
        assertTrue(hold.weight() > 0 && hold.weight() < 1);
        assertEquals(Rac1CrankRig.Motion.TURN, clock.advance(false, .6f, .05f).motion());
        assertEquals(Rac1CrankRig.Motion.FAST_TURN, clock.advance(false, .61f, .05f).motion());
        assertEquals(Rac1CrankRig.Motion.FAST_TURN, clock.advance(false, .4f, .05f).motion());
        assertEquals(Rac1CrankRig.Motion.TURN, clock.advance(false, .39f, .05f).motion());
        assertEquals(Rac1CrankRig.Motion.HOLD, clock.advance(false, 0, .05f).motion());
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete media validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                var art = NovalisCrankArt.read(lease);
                assertEquals(lease.generation(), art.generation());
                var triangles = Map.of(280, 454, 665, 128, 641, 672);
                assertEquals(7, art.instances().size());
                for (var instance : art.instances()) {
                    assertTrue(NovalisCrankArt.matches(instance));
                    assertEquals(triangles.get(instance.key().id()), art.meshes().get(instance.key()).faces().size());
                }
                assertEquals(0, art.cameras().get(296).endSlope());
                assertEquals(1, art.cameras().get(297).endSlope());
                var cave = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID,
                        NovalisLevel.EXTERIOR_COLLISION).mesh();
                for (int id : art.cameras().keySet()) {
                    var target = art.cameras().get(id);
                    var eye = NovalisLevel.sourceToWorld(target.x(), target.y(), target.z());
                    assertFalse(cave.overlaps(new AABB(eye, eye).inflate(.15)), "Authored eye in wall: " + id);
                    var crank = art.instances().stream().filter(i -> i.id() == id).findFirst().orElseThrow().transform();
                    var anchor = NovalisLevel.sourceToWorld(crank.x(), crank.y(), crank.z());
                    var pose = new CrankCameraCurve.Pose(eye, 0, 0, 0);
                    boolean visible = false;
                    boolean safeSwing = false;
                    for (int i = 0; i < 24; i++) {
                        double bearing = Math.PI * i / 12;
                        var standingEye = anchor.add(.7875 * Math.cos(bearing), 1.94, .7875 * Math.sin(bearing));
                        if (CrankCameraClearance.visible(pose, standingEye, eye,
                                (a, b) -> cave.clip(a, b).isEmpty()) != null) {
                            visible = true;
                            var inward = anchor.subtract(standingEye);
                            var initial = new CrankCameraCurve.Pose(standingEye,
                                    Math.atan2(-inward.x, inward.z), .35, 0);
                            var feet = standingEye.add(0, -1.62, 0);
                            var swing = new CrankCameraCurve(initial, feet, target);
                            Vec3 previous = standingEye;
                            safeSwing = true;
                            for (int tick = 1; tick <= 60; tick++) {
                                swing.advance(tick / 20.0, feet);
                                var sample = swing.acceptedPose();
                                if (CrankCameraClearance.visible(sample, standingEye, previous,
                                        (a, b) -> a.distanceToSqr(b) < 1e-10 || cave.clip(a, b).isEmpty()) == null) {
                                    safeSwing = false;
                                    break;
                                }
                                previous = sample.eye();
                            }
                            if (safeSwing) break;
                        }
                    }
                    assertTrue(visible, "No clear standing-eye witness to authored camera " + id);
                    assertTrue(safeSwing, "No complete clear original swing from a standing witness " + id);
                }
                for (var motion : Rac1CrankRig.Motion.values()) {
                    var frame = art.rig().sample(motion, art.rig().sourceSeconds(motion, 2),
                            art.rig().sourceWrenchSeconds(2));
                    assertTrue(frame.hand().isFinite());
                    assertTrue(frame.jawInWrench().isFinite());
                    var later = art.rig().sample(motion, art.rig().sourceSeconds(motion, 6),
                            art.rig().sourceWrenchSeconds(6));
                    assertTrue(later.hand().isFinite());
                    if (motion != Rac1CrankRig.Motion.HOLD) assertNotEquals(frame.hand(), later.hand());
                }
                var rig = art.rig();
                var source = rig.sample(Rac1CrankRig.Motion.HOLD, 0, rig.sourceWrenchSeconds(2));
                for (var placement : NovalisCranks.PLACEMENTS) {
                    var jaw = canonicalJaw(placement);
                    var fit = CrankGrip.fit(new WrenchSteveRig.Part(-5, 2, 0, 0, 0, 0), false, false,
                            jaw, new Quaternionf(), source.jawInWrench(),
                            WrenchActionGeometry.STEVE_MESH_SCALE);
                    assertNotNull(fit, () -> "Canonical native reach: jaw " + jaw + ", wrench " + source.jawInWrench()
                            .getTranslation(new Vector3f()).length());
                }
                var audio = NovalisCrankAudio.read(lease);
                assertEquals(156, audio.completion().cueId());
                assertEquals(215, audio.travel().cueId());
                assertEquals(215, audio.arrival().cueId());
                assertTrue(audio.travel().repeat());
                assertFalse(audio.arrival().repeat());
                assertFalse(audio.completion().repeat());
                assertTrue(audio.travel().pcm().length > 0);
                lease.checkValid();
            }
        }
    }
}
