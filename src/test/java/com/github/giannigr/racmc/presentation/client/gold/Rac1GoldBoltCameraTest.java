package com.github.giannigr.racmc.presentation.client.gold;

import static net.minecraft.client.CameraType.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltCameraTest {
    @Test
    void firstPersonWaitsForAVisibleViewAndRestoresOnlyAnOwnedSwitch() {
        var lease = new Rac1GoldBoltCamera.Lease(FIRST_PERSON);
        var writes = new ArrayList<CameraType>();
        lease.enter(FIRST_PERSON, false, writes::add);
        assertTrue(writes.isEmpty());
        lease.enter(FIRST_PERSON, true, next -> {
            lease.changed(FIRST_PERSON, next); // native setter sees the temporary switch
            writes.add(next);
        });
        assertTrue(lease.owns(THIRD_PERSON_FRONT));
        lease.enter(THIRD_PERSON_FRONT, true, writes::add);
        lease.release(THIRD_PERSON_FRONT, writes::add);
        lease.release(FIRST_PERSON, writes::add);
        assertEquals(List.of(THIRD_PERSON_FRONT, FIRST_PERSON), writes);
    }

    @Test
    void existingThirdPersonAndManualCyclesNeverRestoreOrReacquire() {
        for (var initial : List.of(THIRD_PERSON_BACK, THIRD_PERSON_FRONT)) {
            var existing = new Rac1GoldBoltCamera.Lease(initial);
            existing.enter(initial, true, type -> fail("overrode an existing third-person view"));
            existing.release(initial, type -> fail("restored a perspective it did not set"));
        }
        var manual = new Rac1GoldBoltCamera.Lease(FIRST_PERSON);
        manual.enter(FIRST_PERSON, true, type -> {});
        manual.changed(THIRD_PERSON_FRONT, FIRST_PERSON);
        manual.changed(FIRST_PERSON, THIRD_PERSON_BACK);
        manual.changed(THIRD_PERSON_BACK, THIRD_PERSON_FRONT);
        assertFalse(manual.owns(THIRD_PERSON_FRONT));
        manual.enter(FIRST_PERSON, true, type -> fail("reacquired after a manual switch"));
        manual.release(THIRD_PERSON_FRONT, type -> fail("reverted a manual switch"));
    }

    @Test
    void nativeFlippedLookIsInFrontOfTheStagedBodyForCardinalsAndDiagonals() throws Exception {
        var setRotation = Camera.class.getDeclaredMethod("setRotation", float.class, float.class, float.class);
        setRotation.setAccessible(true);
        Vec3 feet = new Vec3(.5, 65, .5);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                var pickup = new BlockPos(x, 65, z);
                var scene = new Rac1GoldBoltScene(pickup, null, false, feet, Vec3.atCenterOf(pickup),
                        Rac1GoldBoltScene.facing(Vec3.atCenterOf(pickup), feet, 27), null, null, null);
                var forward = new Vec3(x, 0, z).normalize();
                float yaw = Rac1GoldBoltCamera.frontYaw(scene.bodyYaw(), angle -> 4);
                var camera = new Camera();
                setRotation.invoke(camera, yaw + 180, 8, 0); // Camera.setup's FRONT branch
                assertTrue(new Vec3(camera.getLookVector()).reverse().normalize().dot(forward) > .98);
            }
        }
        var coincident = new BlockPos(0, 65, 0);
        assertEquals(27, new Rac1GoldBoltScene(coincident, null, false, feet, Vec3.atCenterOf(coincident),
                Rac1GoldBoltScene.facing(Vec3.atCenterOf(coincident), feet, 27), null, null, null).bodyYaw(), 1e-4);
    }

    @Test
    void wallCanSelectABetterFrontDiagonalButNeverTheRear() {
        assertEquals(0, Rac1GoldBoltCamera.frontYaw(0, angle -> angle == 0 ? 2 : 4));
        assertEquals(-38, Rac1GoldBoltCamera.frontYaw(0, angle -> angle < 0 ? 3 : .5));
        assertEquals(38, Rac1GoldBoltCamera.frontYaw(0, angle -> angle > 0 ? 3 : .5));
        assertEquals(0, Rac1GoldBoltCamera.frontYaw(0, angle -> .5));
    }
}
