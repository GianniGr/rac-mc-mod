package com.github.giannigr.racmc.levels.rac1.kerwan;

import static com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout.*;
import static com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose.GRAB;
import static com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose.SLIDE;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableNetwork.Update;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class KerwanCableOwnerTest {
    private static final UUID ACTOR = new UUID(0, 1);
    private static final Vec3 START = new Vec3(12, 72, -3);
    private static final Vec3 DIRECTION = new Vec3(4, -1, 0).normalize();
    private static final Vec3 EXIT = new Vec3(.4, -.16, 0);

    @Test
    void guestWaitsForEntryOnlyAndRunsTheSameAcceptedSubstepsAsHostAndLegacy() {
        var legacy = ride(false, 35, 20, 35, 20);
        var guest = ride(true, 35, 20, 35, 20);
        var legacyHost = ride(false, 0, 1, 0, 1);
        var host = ride(true, 0, 1, 0, 1);

        assertEquals(List.of(150, 300, 450, 600, 750, 900), legacy.advances);
        assertEquals(List.of(150, 200, 250, 300, 350, 400), guest.advances);
        assertEquals(List.of(50, 100, 150, 200, 250, 300), host.advances);
        assertEquals(host.advances, legacyHost.advances);
        assertEquals(guest.sweptFeet, legacy.sweptFeet);
        assertEquals(host.sweptFeet, guest.sweptFeet);
        assertEquals(host.sweptFeet, legacyHost.sweptFeet);
        assertEquals(6 * SUBSTEPS, guest.sweptFeet.size());
        assertEquals(START, guest.tickFeet.get(50));
        assertEquals(START, guest.tickFeet.get(100));
        assertEquals(guest.sweptFeet.get(2), guest.tickFeet.get(150));
        assertEquals(legacy.sweptFeet.get(2), legacy.tickFeet.get(250));
        assertEquals(0, START.add(DIRECTION.scale(.30 + 3 * ACCELERATION))
                .distanceTo(guest.tickFeet.get(150)), EPSILON);
        assertTrue(guest.tickFeet.get(300).distanceTo(START) > legacy.tickFeet.get(300).distanceTo(START));
        assertEquals(400, guest.serverSlide);
        assertEquals(455, guest.ownerSlideFrame);
        assertEquals(900, legacy.serverSlide);
        assertEquals(300, host.serverSlide);
    }

    @Test
    void dispatchEitherSideOfTheTickBoundaryOnlyShiftsFirstAdvance() {
        assertEquals(List.of(100, 150, 200, 250, 300, 350), ride(true, 35, 20, 35, 9).advances);
        assertEquals(List.of(150, 200, 250, 300, 350, 400), ride(true, 35, 20, 35, 11).advances);
    }

    @Test
    void firstGoodRollbackIsAnIndependentResetFromWaitingForAConfirmedPosition() {
        var ride = new Ride();
        Vec3 firstGoodBeforePre = ride.feet.add(0, -.2, 0);
        Vec3 expectedAfterGrab = ride.feet;
        // Both traces are still pending. Native teleport alone leaves the old firstGood for the
        // listener's final absMoveTo; resetting the negotiated baseline in Pre keeps the accepted feet.
        assertFalse(TriangleMovement.reaches(firstGoodBeforePre, expectedAfterGrab));
        assertTrue(TriangleMovement.reaches(ride.feet, expectedAfterGrab));
        assertEquals(0, ride.rider.poseTicks);
    }

    @Test
    void correctionAndRetryCloseTheEpochAndOnlyANewEntryCanReopenIt() {
        var owner = new KerwanCableOwnerState();
        assertFalse(owner.accept(update(20, 1, 0, START, GRAB)));
        owner.baseline(20);
        assertTrue(owner.accept(update(20, 1, 0, START, GRAB)));
        assertTrue(owner.accept(update(20, 1, 2, START, GRAB)));
        assertFalse(owner.accept(update(20, 1, 1, START, GRAB)));
        assertFalse(owner.accept(update(20, 2, 0, START, GRAB)));
        assertFalse(owner.accept(update(20, 1, 3, new Vec3(Double.NaN, 0, 0), GRAB)));

        owner.baseline(21); // Genuine correction or native retry (>20 listener ticks): different ID.
        assertFalse(owner.active());
        assertFalse(owner.accept(update(20, 1, 3, START, GRAB)));
        assertFalse(owner.accept(update(20, 1, 0, START, GRAB)));
        assertFalse(owner.accept(update(21, 1, 0, START, GRAB)));

        owner.baseline(22);
        assertTrue(owner.accept(update(22, 2, 0, START, GRAB)));
        assertFalse(owner.accept(update(22, 1, 90, START, SLIDE)));
        assertTrue(owner.accept(update(22, 2, 1, START, GRAB)));
        var replacementPlayer = new KerwanCableOwnerState();
        assertFalse(replacementPlayer.accept(update(22, 2, 1, START, GRAB)));
        replacementPlayer.baseline(23);
        assertFalse(replacementPlayer.accept(update(22, 2, 0, START, GRAB)));
    }

    @Test
    void exitAndCollisionRefusalKeepOnlyAcceptedMotion() {
        var ride = new Ride();
        ride.rider.progress = ride.rider.route.length();
        ride.feet = ride.rider.route.railFeet(ride.rider.progress);
        Vec3 startOfExit = ride.feet;
        assertEquals(Vec3.ZERO, ride.advance(false, 0));
        assertEquals(startOfExit, ride.feet);
        assertEquals(0, ride.rider.exitStep);
        assertEquals(0, ride.clearedHeadings);

        assertEquals(Vec3.ZERO, ride.advance(true, 1));
        assertEquals(startOfExit.add(EXIT), ride.feet);
        assertEquals(1, ride.sweptFeet.size());
        assertEquals(1, ride.clearedHeadings);

        var complete = new Ride();
        complete.rider.progress = complete.rider.route.length();
        complete.feet = startOfExit;
        assertNull(complete.advance(true, SUBSTEPS));
        Vec3 velocity = complete.advance(true, SUBSTEPS);
        assertEquals(EXIT.scale(SUBSTEPS), velocity);
        assertEquals(5, complete.sweptFeet.size());
        assertEquals(1, complete.clearedHeadings);

        var client = new KerwanCableOwnerState();
        client.baseline(20);
        assertTrue(client.accept(update(20, 1, 0, START, GRAB)));
        client.baseline(21); // Bundle runs the release position handler first (including ACK + PosRot).
        var motion = new ClientboundSetEntityMotionPacket(4, velocity);
        assertEquals(velocity.x, motion.getXa(), 1.0 / 8000);
        assertEquals(velocity.y, motion.getYa(), 1.0 / 8000);
        assertFalse(client.accept(update(20, 1, 90, START, SLIDE)));
        assertFalse(client.active());
    }

    @Test
    void delayedNativeReleaseDrainsOldMovementBeforeAckAndRealPosRot() {
        var client = new KerwanCableOwnerState();
        client.baseline(30);
        assertTrue(client.accept(update(30, 7, 0, START, GRAB)));
        var old = new ServerboundMovePlayerPacket.PosRot(START.x, START.y, START.z, 42, -7, false);
        Vec3 release = START.add(EXIT);
        Vec3 steppedOff = release.add(EXIT.scale(SUBSTEPS));
        var wire = List.of(old, new ServerboundAcceptTeleportationPacket(30),
                new ServerboundAcceptTeleportationPacket(31),
                new ServerboundMovePlayerPacket.PosRot(release.x, release.y, release.z, 42, -7, false),
                new ServerboundMovePlayerPacket.PosRot(steppedOff.x, steppedOff.y, steppedOff.z, 43, -6, false));

        assertTrue(client.accept(update(30, 7, 4, release, GRAB)));
        client.baseline(31);
        assertFalse(client.accept(update(30, 7, 5, START, GRAB)));
        boolean pending = true;
        Vec3 feet = release;
        var accepted = new ArrayList<Vec3>();
        for (var packet : wire) {
            if (packet instanceof ServerboundAcceptTeleportationPacket ack && ack.getId() == 31) {
                pending = false;
                feet = release;
            } else if (packet instanceof ServerboundMovePlayerPacket movement && !pending) {
                feet = new Vec3(movement.getX(feet.x), movement.getY(feet.y), movement.getZ(feet.z));
                accepted.add(feet);
            }
        }
        assertEquals(List.of(release, steppedOff), accepted);
    }

    private static Ride ride(boolean negotiated, int outbound, int clientDispatch, int inbound, int serverDispatch) {
        var ride = new Ride();
        var owner = new KerwanCableOwnerState();
        var events = new PriorityQueue<Timed>(Comparator.comparingInt(Timed::at).thenComparingInt(Timed::order));
        int delivery = outbound + clientDispatch;
        int roundTrip = delivery + inbound + serverDispatch;
        ride.awaiting = true; // Accepted grab at t=0 creates a native position; never synthesize its ACK.
        events.add(new Timed(roundTrip, 0, () -> ride.awaiting = false));
        if (negotiated) {
            events.add(new Timed(delivery, 0, () -> owner.baseline(20)));
            events.add(new Timed(delivery, 1, () -> assertTrue(owner.accept(update(20, 1, 0, START, GRAB)))));
        }
        for (int tick = 0; tick <= 1000; tick += 50) {
            while (!events.isEmpty() && events.peek().at() <= tick) events.remove().run().run();
            if (tick != 0 && !ride.awaiting && ride.serverSlide == 0) {
                assertNull(ride.advance(true, SUBSTEPS));
                ride.advances.add(tick);
                boolean slide = ride.rider.slideNow();
                if (slide) ride.serverSlide = tick;
                if (negotiated) {
                    var update = update(20, 1, ride.advances.size(), ride.feet, slide ? SLIDE : GRAB);
                    int arrive = tick + delivery;
                    events.add(new Timed(arrive, 0, () -> {
                        assertTrue(owner.accept(update));
                        if (update.phase() == SLIDE) ride.ownerSlideFrame = arrive;
                    }));
                } else {
                    ride.awaiting = true;
                    events.add(new Timed(tick + roundTrip, 0, () -> ride.awaiting = false));
                }
            }
            ride.tickFeet.put(tick, ride.feet);
        }
        return ride;
    }

    private record Timed(int at, int order, Runnable run) {}

    private static Update update(int teleport, long epoch, long step, Vec3 feet, int phase) {
        return new Update(4, ACTOR, epoch, teleport, step, feet, Vec3.ZERO, false, phase);
    }

    private static final class Ride {
        final KerwanCableTravel.Rider rider = new KerwanCableTravel.Rider();
        final List<Vec3> sweptFeet = new ArrayList<>();
        final List<Integer> advances = new ArrayList<>();
        final Map<Integer, Vec3> tickFeet = new HashMap<>();
        Vec3 feet = START;
        int serverSlide;
        int ownerSlideFrame;
        int clearedHeadings;
        boolean awaiting;

        Ride() {
            var exit = new ExitStep(EXIT, EXIT);
            rider.route = new Route(0, START, START.add(DIRECTION.scale(40)), DIRECTION, Vec3.ZERO,
                    START, 1, START, List.of(exit, exit, exit, exit, exit), Vec3.ZERO);
            rider.speed = .10;
        }

        Vec3 advance(boolean landingReady, int availableSweeps) {
            int before = sweptFeet.size();
            return KerwanCableTravel.advance(rider, () -> feet, (requested, accepted) -> {
                if (sweptFeet.size() - before == availableSweeps) return false;
                feet = feet.add(accepted);
                sweptFeet.add(feet);
                return true;
            }, () -> landingReady, () -> clearedHeadings++);
        }
    }
}
