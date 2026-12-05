package com.github.giannigr.racmc.gameplay.mechanism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class MechanismTrackTest {
    private static final MechanismTrack.Pose REST = new MechanismTrack.Pose(Vec3.ZERO,
            new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1), 1);

    @Test
    void verticalTrackUsesTheSameNormalizedPoseForMultipleOccupiedPieces() {
        var track = new MechanismTrack(REST, new Vec3(0, 4, 0), 0,
                List.of(new AABB(-2, 0, 0, -1, 1, 1), new AABB(1, 0, 0, 2, 1, 1)));
        double progress = .75 / 1.5;
        var obstruction = new AABB(1.25, 2.25, .25, 1.75, 2.75, .75);
        assertEquals(new Vec3(0, 2, 0), track.sample(progress).pivot());
        assertFalse(track.pieces(progress).getFirst().overlaps(obstruction));
        assertTrue(track.pieces(progress).getLast().overlaps(obstruction));
        assertTrue(track.sweep(0, 1).getLast().intersects(obstruction));
        assertTrue(track.sweep(1, 0).getLast().intersects(obstruction));
        assertTrue(track.sweep(0, 1).stream().noneMatch(
                piece -> piece.intersects(new AABB(-.3, 0, .3, .3, 5, .7))));
        assertThrows(IllegalArgumentException.class, () -> track.sample(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> track.sweep(0, 1.01));
    }

    @Test
    void rotatingArmSweepsThroughABlockerMissedAtBothEndpoints() {
        var track = new MechanismTrack(REST, Vec3.ZERO, Math.PI / 2,
                List.of(new AABB(-.1, 0, -.06, .1, 4, .06)));
        var obstruction = new AABB(-.05, 2, 2, .05, 2.1, 2.1);
        assertFalse(track.pieces(0).getFirst().overlaps(obstruction));
        assertFalse(track.pieces(1).getFirst().overlaps(obstruction));
        assertTrue(track.sweep(0, 1).stream().anyMatch(piece -> piece.intersects(obstruction)));
        assertTrue(track.sweep(1, 0).stream().anyMatch(piece -> piece.intersects(obstruction)));
        var besideAxis = obstruction.move(.2, 0, 0);
        assertTrue(track.sweep(1, 0).stream().noneMatch(piece -> piece.intersects(besideAxis)));
    }

    @Test
    void contactAllowsTangentialAndRetreatingMovement() {
        var piece = new MechanismTrack(REST, Vec3.ZERO, 0,
                List.of(new AABB(0, 0, 0, 1, 1, 1))).pieces(0).getFirst();
        var body = new AABB(1, .2, .2, 1.6, .8, .8);
        assertEquals(1, piece.sweep(body, new Vec3(0, .2, 0)));
        assertEquals(1, piece.sweep(body, new Vec3(.2, 0, 0)));
        assertEquals(0, piece.sweep(body, new Vec3(-.2, 0, 0)));
        assertEquals(.5, piece.sweep(body.move(1, 0, 0), new Vec3(-2, 0, 0)), 1e-10);
        assertEquals(.5, piece.clip(new Vec3(2, .5, .5), new Vec3(0, .5, .5)));
        assertEquals(Double.POSITIVE_INFINITY, piece.clip(new Vec3(2, 2, .5), new Vec3(0, 2, .5)));
    }

    @Test
    void embeddedBodyCanMoveTowardItsExitWithoutAllowingMotionDeeper() {
        var piece = new MechanismTrack(REST, Vec3.ZERO, 0,
                List.of(new AABB(0, 0, 0, .4, 3, 3))).pieces(0).getFirst();
        var body = new AABB(.25, 1, 1, .85, 2.8, 1.6);
        assertTrue(piece.overlaps(body));
        assertTrue(piece.retreats(body, new Vec3(.05, 0, 0)));
        assertFalse(piece.retreats(body, new Vec3(-.05, 0, 0)));
        assertFalse(piece.retreats(body, new Vec3(0, 0, .05)));
        assertEquals(0, piece.sweep(body, new Vec3(.05, 0, 0)), "Receiver motion still sees occupied volume");
    }
}
