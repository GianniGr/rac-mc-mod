package com.github.giannigr.racmc.presentation.client.devastator;

import static com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal;
import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal.Kind;
import com.github.giannigr.racmc.games.rac1.audio.Rac1DevastatorAudio.Cue;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class DevastatorPresentationTest {
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation OTHER = ResourceLocation.withDefaultNamespace("the_nether");
    private static final UUID OWNER = new UUID(0, 1), VIEWER = new UUID(0, 2),
            EQUIP = new UUID(0, 3), MISSILE = new UUID(0, 4);
    private static final Vec3 ORIGIN = new Vec3(-2, 64, 32);
    private static final Vec3 HEADING = new Vec3(0, 0, 1);
    private static final Vec3 NORMAL = new Vec3(0, 1, 0);

    @Test void onlyAcceptedAudibleRolesHaveCues() {
        assertNull(DevastatorClient.cue(EQUIP_START));
        assertNull(DevastatorClient.cue(UNEQUIP));
        assertEquals(Cue.EQUIP_FIRST, DevastatorClient.cue(EQUIP_FIRST));
        assertEquals(Cue.EQUIP_SECOND, DevastatorClient.cue(EQUIP_SECOND));
        assertEquals(Cue.DRY, DevastatorClient.cue(DRY));
        assertEquals(Cue.LAUNCH, DevastatorClient.cue(LAUNCH));
        assertEquals(Cue.BLAST, DevastatorClient.cue(BLAST));
    }

    @Test void wirePreservesTheAcceptedIdentityAndRejectsTrailingData() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var event : new DevastatorPresentationSignal[]{
                    held(EQUIP_START, 100), held(EQUIP_FIRST, 101), held(EQUIP_SECOND, 106),
                    held(DRY, 108), held(UNEQUIP, 122), missile(LAUNCH, 108, null),
                    missile(BLAST, 109, null), missile(BLAST, 109, NORMAL)}) {
                DevastatorPresentationSignal.CODEC.encode(buffer, event);
                assertEquals(event, DevastatorPresentationSignal.CODEC.decode(buffer));
                buffer.clear();
            }
            DevastatorPresentationSignal.CODEC.encode(buffer, held(EQUIP_START, 100));
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> DevastatorPresentationSignal.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test void rejectsInvalidRoleTimingsAndNonunitVectors() {
        assertThrows(IllegalArgumentException.class, () -> held(EQUIP_FIRST, 100));
        assertThrows(IllegalArgumentException.class, () -> held(EQUIP_SECOND, 108));
        assertThrows(IllegalArgumentException.class, () -> held(DRY, 107));
        assertThrows(IllegalArgumentException.class, () -> missile(LAUNCH, 108, NORMAL));
        assertThrows(IllegalArgumentException.class, () -> missile(BLAST, 109, NORMAL.scale(2)));
        assertThrows(IllegalArgumentException.class, () -> new DevastatorPresentationSignal(
                LAUNCH, WORLD, OWNER, EQUIP, 100, 110, MISSILE, ORIGIN, new Vec3(Double.NaN, 0, 0), null));
    }

    @Test void gatesOwnerOnlyEdgesAndRejectsReplayForeignWorldAndClosedEquip() {
        var gate = new DevastatorPresentationGate();
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), WORLD, VIEWER, 101));
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), OTHER, OWNER, 101));
        assertTrue(gate.accept(held(EQUIP_FIRST, 101), WORLD, OWNER, 101));
        assertFalse(gate.accept(held(EQUIP_FIRST, 101), WORLD, OWNER, 101));
        assertFalse(gate.accept(held(EQUIP_SECOND, 106), WORLD, OWNER, 102));
        assertTrue(gate.accept(held(UNEQUIP, 106), WORLD, VIEWER, 106));
        assertFalse(gate.accept(held(EQUIP_SECOND, 106), WORLD, OWNER, 106));
        assertFalse(gate.accept(held(DRY, 108), WORLD, OWNER, 110));
        gate.reset(110);
        assertFalse(gate.accept(missile(BLAST, 110, NORMAL), WORLD, VIEWER, 111));
    }

    @Test void repeatedDryEdgesHaveMonotonicTicksAndTerminalCannotResurrectFlight() {
        var gate = new DevastatorPresentationGate();
        assertTrue(gate.accept(held(DRY, 108), WORLD, OWNER, 109));
        assertTrue(gate.accept(held(DRY, 120), WORLD, OWNER, 121));
        assertFalse(gate.accept(held(DRY, 120), WORLD, OWNER, 121));
        assertTrue(gate.accept(missile(BLAST, 122, NORMAL), WORLD, VIEWER, 123));
        assertFalse(gate.accept(missile(BLAST, 122, NORMAL), WORLD, VIEWER, 123));
        assertTrue(gate.ended(MISSILE));
        assertFalse(gate.accept(missile(LAUNCH, 121, null), WORLD, VIEWER, 123));
        assertFalse(gate.accept(missile(LAUNCH, 119, null), WORLD, VIEWER, 130));
    }

    @Test void distinctGoldBlastsContinueFlightUntilTheTerminalBlast() {
        var gate = new DevastatorPresentationGate();
        for (int blast = 1; blast <= 3; blast++) {
            long tick = 108 + blast;
            var signal = new DevastatorPresentationSignal(BLAST, WORLD, OWNER, EQUIP, 100, tick,
                    MISSILE, ORIGIN, HEADING, NORMAL, true, blast, blast < 3);
            assertTrue(gate.accept(signal, WORLD, VIEWER, tick));
            assertFalse(gate.accept(signal, WORLD, VIEWER, tick));
            assertEquals(blast == 3, gate.ended(MISSILE));
        }
        assertFalse(gate.accept(missile(LAUNCH, 110, null), WORLD, VIEWER, 111));
    }

    @Test void missileRetainsItsSourceXAxisForEveryTrackedHeading() {
        for (var direction : new Vec3[]{HEADING, NORMAL, new Vec3(-1, 0, 0), new Vec3(2, 1, 3).normalize()}) {
            var nose = new Vector3f(1, 0, 0).rotate(DevastatorMissileRenderer.orientation(direction));
            assertEquals(direction.x, nose.x, 1e-5);
            assertEquals(direction.y, nose.y, 1e-5);
            assertEquals(direction.z, nose.z, 1e-5);
        }
    }

    @Test void projectedHandLipAndNativeLaunchDifferAndJoinWithoutPrediction() {
        var aim = Vec3.directionFromRotation(-22, 38).normalize();
        var eye = ORIGIN;
        var forward = new Vector3f((float) aim.x, (float) aim.y, (float) aim.z);
        var launch = eye.add(aim.scale(.55)).add(.18, -.22, .10);
        for (int hand : new int[]{-1, 1}) {
            var handProjection = new Matrix4f().perspective(.98f, 4f / 3, .05f, 128);
            var handPose = new Matrix4f().rotateX(.041f).rotateY(-.033f).rotateZ(.025f)
                    .translate(hand * .43f, -.31f, -2.35f)
                    .rotate(DevastatorPose.aimedBasis(180, 0)).rotateY(.031f);
            var lip = handPose.transformPosition(new Vector3f());
            var bore = handPose.transformDirection(new Vector3f(0, 0, 1));
            var worldClip = new Matrix4f().perspective(1.43f, 21f / 9, .05f, 128)
                    .rotateZ(-.026f).lookAlong(forward, new Vector3f(0, 1, 0));
            var socket = DevastatorMuzzleView.lift(handProjection, new Matrix4f(worldClip).invert(),
                    lip, bore, eye, aim, launch);
            assertNotNull(socket);
            assertTrue(socket.lip().distanceTo(launch) > .05);
            var screen = handProjection.transformProject(new Vector3f(lip));
            var relative = socket.lip().subtract(eye);
            var worldScreen = worldClip.transformProject(vector(relative));
            assertEquals(screen.x, worldScreen.x, 1e-5);
            assertEquals(screen.y, worldScreen.y, 1e-5);
            assertEquals(launch.subtract(eye).dot(aim), relative.dot(aim), 1e-5);
            assertTrue(socket.bore().dot(aim) > .98);

            var start = DevastatorLaunchVisual.join(launch, aim, launch, aim, socket, eye, 0,
                    (a, b) -> true, bounds -> true);
            assertNotNull(start);
            assertTrue(start.scale() < .5f);
            assertEquals(0, start.exhaust().distanceTo(socket.lip()), 1e-7);
            assertEquals(0, start.center().subtract(start.heading().scale(DevastatorLaunchVisual.TAIL * start.scale()))
                    .distanceTo(socket.lip()), 1e-7);
            double lastOffset = start.center().distanceTo(launch);
            double lastForward = start.center().subtract(eye).dot(aim);
            float lastScale = start.scale();
            for (double travel = .03; travel < 4.35; travel += .03) {
                var nativeCenter = launch.add(aim.scale(travel));
                var joined = DevastatorLaunchVisual.join(launch, aim, nativeCenter, aim, socket, eye, 1,
                        (a, b) -> true, bounds -> true);
                var center = joined == null ? nativeCenter : joined.center();
                double correction = center.distanceTo(nativeCenter);
                double depth = center.subtract(eye).dot(aim);
                assertTrue(lastOffset >= correction - 1e-8);
                assertTrue(depth > lastForward && depth - lastForward < .06, "Smooth forward-only join");
                float scale = joined == null ? 1 : joined.scale();
                assertTrue(scale >= lastScale);
                lastOffset = correction;
                lastForward = depth;
                lastScale = scale;
            }
            assertEquals(0, lastOffset, 1e-8);
            assertEquals(1, lastScale);
            assertNull(DevastatorLaunchVisual.join(launch, aim, launch, aim, socket, eye,
                    DevastatorLaunchVisual.TICKS, (a, b) -> true, bounds -> true));
            assertNull(DevastatorLaunchVisual.join(launch, aim, launch, aim, socket, eye, 0,
                    (a, b) -> !b.equals(socket.lip()), bounds -> true));
            assertNull(DevastatorLaunchVisual.join(launch, aim, launch, aim, socket, eye, 0,
                    (a, b) -> true, bounds -> false));
        }
    }

    @Test void nativeThirdPersonPalmRetainsPositionButBoreFollowsHeadForBothArms() {
        float rad = (float) Math.PI / 180;
        for (boolean left : new boolean[]{true, false}) {
            int side = left ? -1 : 1;
            for (float pitch : new float[]{-70, 0, 65}) {
                for (boolean crouch : new boolean[]{false, true}) {
                    float body = 41, relativeHead = crouch ? -44 : 0;
                    float yaw = body + relativeHead;
                    float movementRoll = crouch ? side * .14f : 0;
                    // ItemInHandLayer, ModelPart and PlayerRenderer transform order: the
                    // crouch/arm-roll cases alter the actual palm without reusing a fixed origin.
                    var palm = new Matrix4f().translation(0, crouch ? -.125f : 0, 0)
                            .rotateY((180 - body) * rad).scale(-.9375f, -.9375f, .9375f)
                            .translate(0, -1.501f, 0)
                            .translate(-side * 5f / 16, (crouch ? 5.2f : 2f) / 16, 0)
                            .rotateZYX(movementRoll, relativeHead * rad - side * .3f,
                                    pitch * rad - 90 * rad + .1f)
                            .rotateX(-90 * rad).rotateY(180 * rad).translate(side / 16f, .125f, -.625f);
                    var aim = Vec3.directionFromRotation(pitch, yaw).normalize();
                    var nativeBore = new Matrix4f(palm).rotateX(180 * rad).rotateZ(-side * 90 * rad)
                            .transformDirection(new Vector3f(0, 0, 1)).normalize();
                    if (pitch == 0 && !crouch) assertEquals(.9506, nativeBore.dot(vector(aim)), 1e-4);
                    var corrected = new Matrix4f(palm).mul(DevastatorPose.thirdPerson(palm, yaw, pitch));
                    assertEquals(palm.getTranslation(new Vector3f()), corrected.getTranslation(new Vector3f()));
                    assertTrue(corrected.determinant3x3() > 0, "Both hands keep the source mesh unmirrored");
                    assertEquals(.7998, corrected.transformDirection(new Vector3f(0, 0, 1.218761f)).length(), 1e-4);
                    var bore = DevastatorMuzzleView.vec(corrected.transformDirection(new Vector3f(0, 0, 1))).normalize();
                    assertEquals(1, bore.dot(aim), 1e-6);
                    var lip = DevastatorMuzzleView.vec(corrected.transformPosition(new Vector3f(.213378f, 0, 1.07562f)));
                    var eye = new Vec3(0, crouch ? 1.27 : 1.62, 0);
                    var sideStep = new Vec3(Math.cos(yaw * rad), 0, Math.sin(yaw * rad)).scale(-side * .26);
                    var launch = eye.add(aim.scale(.55)).add(sideStep).add(0, -.22, 0);
                    assertTrue(launch.subtract(eye).dot(aim) > 0);
                    if (pitch == -70) assertTrue(launch.add(aim.scale(-DevastatorLaunchVisual.TAIL))
                            .subtract(eye).dot(aim) < 0, "Native tail can be behind the eye plane, center stays ahead");
                    var correctedFlight = DevastatorLaunchVisual.join(launch, aim, launch, aim,
                            new DevastatorMuzzleView.Socket(lip, bore), eye, 0, (a, b) -> true, bounds -> true);
                    assertNotNull(correctedFlight, () -> "Join did not cover native palm: side=" + side
                            + ", pitch=" + pitch + ", crouch=" + crouch + ", lip distance=" + lip.distanceTo(launch));
                    assertEquals(0, correctedFlight.exhaust().distanceTo(lip), 1e-8);
                    var firstNativeStep = launch.add(aim.scale(.514));
                    var next = DevastatorLaunchVisual.join(launch, aim, firstNativeStep, aim,
                            new DevastatorMuzzleView.Socket(lip, bore), eye, 1, (a, b) -> true, bounds -> true);
                    assertNotNull(next);
                    assertTrue(next.center().subtract(correctedFlight.center()).dot(aim) > 0);
                }
            }
        }
    }

    @Test void launchClearanceIncludesTheNativeNoseAndRadialMeshBeyondItsCenter() {
        var noseWall = new AABB(-1, -1, .32, 1, 1, .48);
        var sideWall = new AABB(.15, -1, -.5, .3, 1, .5);
        var hull = DevastatorLaunchVisual.bounds(Vec3.ZERO, HEADING, 1);
        assertTrue(hull.intersects(noseWall));
        assertTrue(hull.intersects(sideWall));
        assertFalse(DevastatorLaunchVisual.bounds(Vec3.ZERO, HEADING, .25f).intersects(noseWall));
        assertFalse(DevastatorLaunchVisual.bounds(Vec3.ZERO, HEADING, .25f).intersects(sideWall));
    }

    private static Vector3f vector(Vec3 point) {
        return new Vector3f((float) point.x, (float) point.y, (float) point.z);
    }

    private static DevastatorPresentationSignal held(Kind kind, long tick) {
        return new DevastatorPresentationSignal(kind, WORLD, OWNER, EQUIP, 100, tick, null, ORIGIN, null, null);
    }

    private static DevastatorPresentationSignal missile(Kind kind, long tick, Vec3 normal) {
        return new DevastatorPresentationSignal(kind, WORLD, OWNER, EQUIP, 100, tick, MISSILE, ORIGIN, HEADING, normal);
    }
}
