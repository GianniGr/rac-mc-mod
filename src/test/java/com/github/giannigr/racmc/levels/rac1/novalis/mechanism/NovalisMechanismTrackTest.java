package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class NovalisMechanismTrackTest {
    @Test
    void exactPlacementsRetainHeightAndScaleWithOnlyTheAuthoredDegreeOfFreedom() {
        assertEquals(List.of(683, 684, 685, 686, 672), NovalisMechanismTracks.RECEIVERS.stream()
                .map(NovalisMechanismTracks.Receiver::placement).toList());
        for (var receiver : NovalisMechanismTracks.RECEIVERS) {
            MechanismTrack.Pose rest = receiver.track().sample(0);
            MechanismTrack.Pose middle = receiver.track().sample(.5);
            MechanismTrack.Pose opened = receiver.track().sample(1);
            assertEquals(rest.axisX(), opened.axisX());
            assertEquals(rest.scale(), opened.scale());
            if (receiver.sourceClass() == 665) {
                assertEquals(rest.axisY(), opened.axisY());
                assertEquals(rest.axisZ(), opened.axisZ());
                assertEquals(rest.pivot().y, opened.pivot().y);
                assertTrue(rest.pivot().lerp(opened.pivot(), .5).distanceToSqr(middle.pivot()) < 1e-12);
            } else {
                assertEquals(297, receiver.crankPlacement());
                assertEquals(rest.pivot(), opened.pivot());
                assertEquals(-6.021484, opened.pivot().x, 1e-6);
                assertEquals(0.795108, opened.pivot().z, 1e-6);
                assertEquals(Math.toRadians(75.745003), Math.acos(rest.axisZ().dot(opened.axisZ())), 1e-8);
                assertTrue(opened.axisZ().dot(rest.axisY()) < 0);
            }
        }
    }

    @Test
    void bothDoorwaysAndRemoteGateOpenInBothApproachDirections() {
        for (Passage passage : PASSAGES) {
            Vec3 delta = passage.to.subtract(passage.from);
            assertTrue(blocked(passage.targetIds, body(passage.from), delta, 0), passage.toString());
            assertTrue(blocked(passage.targetIds, body(passage.to), delta.reverse(), 0), passage.toString());
            assertFalse(blocked(passage.targetIds, body(passage.from), delta, 1), passage.toString());
            assertFalse(blocked(passage.targetIds, body(passage.to), delta.reverse(), 1), passage.toString());
        }
    }

    static final List<Passage> PASSAGES = List.of(
            new Passage(List.of(683, 684), new Vec3(10.02005, 66.81250, 39.03064),
                    new Vec3(8.12724, 66.81250, 36.32744)),
            new Passage(List.of(685, 686), new Vec3(-35.47825, 62.75, 25.31180),
                    new Vec3(-36.33236, 62.75, 28.49935)),
            new Passage(List.of(672), new Vec3(-8.12623, 65.875, 1.37448),
                    new Vec3(-5.01852, 65.875, -1.14389)));

    record Passage(List<Integer> targetIds, Vec3 from, Vec3 to) {}

    static boolean blocked(List<Integer> targetIds, AABB body, Vec3 delta, double progress) {
        return NovalisMechanismTracks.RECEIVERS.stream().filter(receiver -> targetIds.contains(receiver.placement()))
                .flatMap(receiver -> receiver.track().pieces(progress).stream())
                .anyMatch(piece -> piece.sweep(body, delta) < 1);
    }

    static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }
}
