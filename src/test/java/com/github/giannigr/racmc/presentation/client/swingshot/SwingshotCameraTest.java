package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame.Phase;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.presentation.client.crank.CrankCameraCurve;
import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static net.minecraft.client.CameraType.FIRST_PERSON;
import static net.minecraft.client.CameraType.THIRD_PERSON_BACK;
import static net.minecraft.client.CameraType.THIRD_PERSON_FRONT;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotCameraTest {
    private static final UUID OWNER = new UUID(0, 7);
    private static final double EYE_HEIGHT = 1.53;
    private static final Vec3 REAR = new Vec3(0, 0, -4);
    private static final Vec3 FRONT = REAR.reverse();

    @Test void ownerReceiptDiscontinuityBecomesAUniformCameraOnlyStepAtSteadyCadence() {
        double[] nativeX = {.5, .5, .7, .8, .9, 1, 1, 1.2};
        double[] candidateX = {.3, .4, .5, .6, .7, .8, .9, 1};
        for (CameraType type : CameraType.values()) {
            var client = timeline(type);
            for (int time = 0; time <= 120; time += 10) {
                if (time == 20) client.receive(frame(101, .5), time);
                if (time == 70) client.receive(frame(102, 1), time);
                if (time == 120) client.receive(frame(103, 1.5), time);
                // Vanilla drains checkpoint tasks before any due ticks, then renders.
                if (time % 50 == 0) client.tick();
                if (time < 50) continue;
                int index = (time - 50) / 10;
                Vec3 stock = client.stock(time);
                Vec3 pivot = client.pivot(time, area -> true);
                assertEquals(nativeX[index], stock.x, 1e-7);
                assertEquals(candidateX[index], pivot.x, 1e-10);
                assertEquals(EYE_HEIGHT, pivot.y, 1e-10);
                assertEquals(client.latest.feet(), client.feet);
                assertEquals(client.latest.velocity(), client.velocity);
                assertFalse(client.grounded);
            }
        }
    }

    @Test void missedOrBatchedReceiptsStayStockWithoutBackfilling() {
        for (boolean burst : new boolean[]{false, true}) {
            var client = timeline(FIRST_PERSON);
            client.tick();
            client.receive(frame(101, .5), 20);
            client.tick();
            for (int time = 70; time < 120; time += 10) {
                if (time % 50 == 0) client.tick();
                assertEquals(.5, client.pivot(time, area -> true).x, 1e-10);
            }
            if (burst) client.receive(frame(102, 1), 120);
            client.receive(frame(103, 1.5), 120);
            assertEquals(.9, client.stock(120).x, 1e-7);
            assertEquals(client.stock(120), client.pivot(120, area -> fail("Unproven pair")));
        }
    }

    @Test void rejectedStaleAndDuplicateFramesNeverReplaceCameraHistory() {
        var client = warmed(FIRST_PERSON);
        assertFalse(client.receive(frame(100, 8), 23));
        assertFalse(client.receive(frame(101, 9), 26));
        assertEquals(.4, client.pivot(60, area -> true).x, 1e-10);
        assertEquals(.5, client.feet.x, 1e-10);
    }

    @Test void anEarlyReceiptContinuesTheInFlightBlendWithoutAStockPulse() {
        for (CameraType type : CameraType.values()) {
            var client = warmed(type);
            assertEquals(.5, client.stock(60).x, 1e-10);
            assertEquals(.4, client.pivot(60, area -> true).x, 1e-10);
            client.receive(frame(102, 1), 65);
            assertEquals(.65, client.stock(65).x, 1e-7);
            assertEquals(.45, client.pivot(65, area -> true).x, 1e-10);
            assertEquals(.505, client.pivot(70, area -> true).x, 1e-10);
        }
    }

    @Test void steadyAndAlternatingReceiptsKeepAContinuousBoundedPivotAcrossTickPhases() {
        for (int cadence = 45; cadence <= 65; cadence++) verifyCadence(cadence);
        verifyCadence(45, 50, 45, 65, 46, 55, 49, 45);
    }

    private static void verifyCadence(int... intervals) {
        for (CameraType type : CameraType.values()) {
            for (int firstReceipt = 0; firstReceipt < 50; firstReceipt += 5) {
                var client = new Timeline(type);
                double previous = 0;
                int nextReceipt = firstReceipt;
                int sequence = 0;
                for (int time = 0; time <= 1000; time++) {
                    if (time == nextReceipt) {
                        client.receive(frame(100 + sequence, sequence * .5), time);
                        nextReceipt += intervals[sequence % intervals.length];
                        sequence++;
                    }
                    if (time % 50 == 0) client.tick();
                    if (time % 5 != 0) continue;
                    double camera = client.pivot(time, area -> true).x;
                    String at = type + " phase " + firstReceipt + " at " + time + " ms";
                    assertTrue(camera >= previous - 1e-8, at);
                    assertTrue(camera - previous <= .056, at);
                    assertTrue(client.feet.x - camera <= .556, at);
                    previous = camera;
                }
            }
        }
    }

    @Test void carriedBlendIsRecheckedForClearanceAtTheEarlyReceipt() {
        var client = warmed(THIRD_PERSON_BACK);
        assertEquals(.4, client.pivot(60, area -> true).x, 1e-10);
        client.receive(frame(102, 1), 65);
        var wall = new AABB(.36, 1.4, -2, .37, 1.7, -1.9);
        assertEquals(client.stock(65), client.pivot(65, area -> !area.intersects(wall)));
        assertEquals(client.stock(70), client.pivot(70, area -> fail("Blocked continued span was reused")));
    }

    @Test void aWallBetweenTheOlderAndLatestEyesRetiresTheOffsetInEveryPerspective() {
        var wall = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                new Vec3(.25, 0, -1), new Vec3(.25, 4, -1), new Vec3(.25, 2, 1))));
        for (CameraType type : CameraType.values()) {
            var client = warmed(type);
            assertEquals(client.stock(55), client.pivot(55, area -> !wall.overlaps(area)));
            // Even if it reopens before the next render, an old buffered offset cannot return.
            assertEquals(client.stock(60), client.pivot(60, area -> fail("Unsafe history was reused")));
        }
    }

    @Test void obstructionEnvelopeFollowsTheActualBoomAndUnavailableClearanceUsesStock() {
        var rearObstacle = new AABB(.2, 1.4, -3, .4, 1.7, -2.95);
        Predicate<AABB> clear = area -> !area.intersects(rearObstacle);
        assertEquals(.4, warmed(FIRST_PERSON).pivot(60, clear).x, 1e-10);
        var rear = warmed(THIRD_PERSON_BACK);
        assertEquals(rear.stock(60), rear.pivot(60, clear));
        assertEquals(.4, warmed(THIRD_PERSON_FRONT).pivot(60, clear).x, 1e-10);
        var unavailable = warmed(THIRD_PERSON_FRONT);
        assertEquals(unavailable.stock(60), unavailable.pivot(60, area -> false));
        assertEquals(unavailable.stock(65), unavailable.pivot(65, area -> fail("Unavailable history was reused")));
    }

    @Test void switchedPerspectiveReseedsAndUnrelatedNativeOldPositionDropsHistory() {
        var client = warmed(FIRST_PERSON);
        client.type = THIRD_PERSON_FRONT;
        client.receive(frame(102, 1), 70);
        assertEquals(client.stock(75), client.pivot(75, area -> fail("Old perspective was reused")));
        client.tick();
        client.receive(frame(103, 1.5), 120);
        assertEquals(1.1, client.pivot(130, area -> true).x, 1e-10);
        client.oldFeet = new Vec3(12, 0, 0);
        assertEquals(client.stock(130), client.pivot(130, area -> fail("Unrelated old position")));
    }

    @Test void abruptCorrectionPhaseAndSerialChangesUseStock() {
        var abrupt = frame(102, 1.2); // Bounded by distance, but not explained by either accepted velocity.
        var pull = frame(102, 1, 1, Phase.PULL, Kind.PULL, true, false, false);
        var nextSerial = frame(102, 1, 2, Phase.SWING, Kind.SWING, true, false, false);
        for (var incoming : List.of(abrupt, pull, nextSerial)) {
            var history = new SwingshotCamera.History();
            history.accept(frame(101, .5), FIRST_PERSON, ns(20));
            history.accept(incoming, FIRST_PERSON, ns(70));
            Vec3 stock = new Vec3(.6, EYE_HEIGHT, 0);
            assertSame(stock, history.pivot(stock, new Vec3(.5, 0, 0), .4f, ns(70), Vec3.ZERO, .101,
                    area -> fail("Discontinuous motion")));
        }
    }

    @Test void terminalFramesClearImmediatelyAndNativeHandoffStillSuppliesAllMotion() {
        for (Phase phase : List.of(Phase.RETRACT, Phase.RESET)) {
            var client = warmed(THIRD_PERSON_BACK);
            var terminal = frame(102, .82, 1, phase, Kind.SWING, false, true, true);
            assertTrue(client.receive(terminal, 68));
            assertEquals(terminal.feet(), client.feet);
            assertEquals(terminal.velocity(), client.velocity);
            assertTrue(client.grounded);
            assertEquals(client.stock(69), client.pivot(69, area -> fail("Retired frame")));
        }
        var client = warmed(FIRST_PERSON);
        client.history.clear(); // Camera reset, logout and native position correction all call this reset.
        assertEquals(client.stock(60), client.pivot(60, area -> fail("Reset frame")));
    }

    @Test void pinnedMixinTargetsBracketTheUnchangedStockCameraAndCheckpointCalls() throws Exception {
        var setup = calls(Camera.class, "setup",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V");
        assertOrdered(setup, "setRotation(FFF)V", "setPosition(DDD)V", "setRotation(FFF)V", "getDetachedCameraDistance"
                        + "(Lnet/minecraft/client/Camera;ZFF)F", "getMaxZoom(F)F", "move(FFF)V");
        assertEquals(1, setup.stream().filter("setPosition(DDD)V"::equals).count());
        assertEquals(1, setup.stream().filter("getMaxZoom(F)F"::equals).count());
        calls(Camera.class, "reset", "()V");
        var accept = method(SwingshotView.class, "accept",
                "(Lcom/github/giannigr/racmc/gameplay/swingshot/SwingshotFrame;)V");
        assertOrdered(calls(accept), "setPos(Lnet/minecraft/world/phys/Vec3;)V",
                "setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V", "setOnGround(Z)V");
        assertEquals(1, calls(accept).stream().filter("setPos(Lnet/minecraft/world/phys/Vec3;)V"::equals).count());
        for (var instruction : accept.instructions) {
            if (instruction instanceof MethodInsnNode call && call.name.equals("setPos")) {
                assertEquals("net/minecraft/world/entity/player/Player", call.owner);
            }
        }
        assertOrdered(calls(ClientPacketListener.class, "handleMovePlayer",
                "(Lnet/minecraft/network/protocol/game/ClientboundPlayerPositionPacket;)V"),
                "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;"
                        + "Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
                "setPos(DDD)V");
        var returning = CrankOperatingCamera.class.getDeclaredField("returning");
        assertEquals(CrankCameraCurve.Pose.class, returning.getType());
        assertTrue(java.lang.reflect.Modifier.isStatic(returning.getModifiers()));
    }

    @Test void pinnedListenerSnapshotsTheCameraOutsideTheRenderFrame() throws Exception {
        assertOrdered(calls(Minecraft.class, "runTick", "(Z)V"),
                "updateSource(Lnet/minecraft/client/Camera;)V",
                "fireRenderFramePre(Lnet/minecraft/client/DeltaTracker;)V",
                "render(Lnet/minecraft/client/DeltaTracker;Z)V",
                "fireRenderFramePost(Lnet/minecraft/client/DeltaTracker;)V");
        assertOrdered(calls(SoundEngine.class, "updateSource", "(Lnet/minecraft/client/Camera;)V"),
                "getPosition()Lnet/minecraft/world/phys/Vec3;", "getLookVector()Lorg/joml/Vector3f;",
                "getUpVector()Lorg/joml/Vector3f;", "execute(Ljava/lang/Runnable;)V");
    }

    private static List<String> calls(Class<?> type, String name, String descriptor) throws Exception {
        return calls(method(type, name, descriptor));
    }

    private static MethodNode method(Class<?> type, String name, String descriptor) throws Exception {
        var node = new ClassNode();
        try (var bytes = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            assertNotNull(bytes);
            new ClassReader(bytes).accept(node, 0);
        }
        return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor))
                .findFirst().orElseThrow();
    }

    private static List<String> calls(MethodNode method) {
        var calls = new ArrayList<String>();
        int lastOpcode = -1;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) calls.add(call.name + call.desc);
            if (instruction.getOpcode() >= 0) lastOpcode = instruction.getOpcode();
        }
        assertEquals(Opcodes.RETURN, lastOpcode);
        return calls;
    }

    private static void assertOrdered(List<String> calls, String... sequence) {
        int index = 0;
        for (String call : calls) {
            if (index < sequence.length && call.equals(sequence[index])) index++;
        }
        assertEquals(sequence.length, index, calls.toString());
    }

    private static Timeline timeline(CameraType type) {
        var client = new Timeline(type);
        client.receive(frame(100, 0), -30);
        return client;
    }

    private static Timeline warmed(CameraType type) {
        var client = timeline(type);
        client.tick();
        client.receive(frame(101, .5), 20);
        client.tick();
        return client;
    }

    private static SwingshotFrame frame(long tick, double x) {
        return frame(tick, x, 1, Phase.SWING, Kind.SWING, true, false, false);
    }

    private static SwingshotFrame frame(long tick, double x, long serial, Phase phase, Kind kind, boolean controlsTravel,
                                        boolean handoff, boolean grounded) {
        return new SwingshotFrame(OWNER, 7, ResourceLocation.withDefaultNamespace("overworld"), serial,
                100, tick, InteractionHand.MAIN_HAND, phase, kind, false, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO,
                controlsTravel, handoff, new Vec3(x, 0, 0), new Vec3(handoff ? .27 : .5, 0, 0), grounded);
    }

    private static long ns(int ms) {
        return ms * 1_000_000L;
    }

    /** Source-backed vanilla timing model, without a Minecraft client or world. */
    private static final class Timeline {
        final SwingshotCamera.History history = new SwingshotCamera.History();
        CameraType type;
        SwingshotFrame latest;
        Vec3 feet = Vec3.ZERO;
        Vec3 oldFeet = Vec3.ZERO;
        Vec3 velocity = Vec3.ZERO;
        boolean grounded;

        Timeline(CameraType type) {
            this.type = type;
        }

        boolean receive(SwingshotFrame frame, int ms) {
            if (latest != null && !SwingshotView.advances(latest, frame)) return false;
            if (frame.controlsTravel() || frame.handoff()
                    && latest != null && latest.serial() == frame.serial() && latest.controlsTravel()) {
                feet = frame.feet();
                velocity = frame.velocity();
                grounded = frame.grounded();
            }
            latest = frame;
            history.accept(frame, type, ns(ms));
            return true;
        }

        void tick() {
            oldFeet = feet;
        }

        Vec3 stock(int ms) {
            return oldFeet.lerp(feet, partial(ms)).add(0, EYE_HEIGHT, 0);
        }

        Vec3 pivot(int ms, Predicate<AABB> clear) {
            Vec3 boom = switch (type) {
                case FIRST_PERSON -> Vec3.ZERO;
                case THIRD_PERSON_BACK -> REAR;
                case THIRD_PERSON_FRONT -> FRONT;
            };
            return history.pivot(stock(ms), oldFeet, partial(ms), ns(ms), boom, .101, clear);
        }

        private float partial(int ms) {
            return ms % 50 / 50f;
        }
    }
}
