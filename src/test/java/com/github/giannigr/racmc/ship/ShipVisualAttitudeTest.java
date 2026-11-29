package com.github.giannigr.racmc.ship;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ShipVisualAttitudeTest {
    @Test
    void hullPoseAndInverseCameraFrameAgreeOnPitchAndBankAroundTheCockpit() {
        var pivot = new Vec3(0, 2.1, 2.12);
        var pose = new ShipVisualAttitude(pivot, -7, 5);
        var hullPoint = new Vec3(2.6, .8, 4.5);
        var renderer = pose.rotation().transform(hullPoint.subtract(pivot).toVector3f());
        var yawLocal = new Vec3(renderer).add(pivot);
        assertEquals(0, pose.toYawLocal(hullPoint).distanceTo(yawLocal), .002);
        assertEquals(0, pose.toHullLocal(yawLocal).distanceTo(hullPoint), .002);
        assertEquals(pivot, pose.toYawLocal(pivot));
        assertTrue(pose.toYawLocal(pivot.add(0, 0, 2)).y > pivot.y);
        assertTrue(new ShipVisualAttitude(pivot, 7, 5).toYawLocal(pivot.add(0, 0, 2)).y < pivot.y);
    }
}
