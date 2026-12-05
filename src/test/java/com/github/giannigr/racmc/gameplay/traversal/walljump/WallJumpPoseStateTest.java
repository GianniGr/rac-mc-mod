package com.github.giannigr.racmc.gameplay.traversal.walljump;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class WallJumpPoseStateTest {
    private static final Vec3 RIGHT_WALL_INWARD = new Vec3(1, 0, 0);
    private static final Vec3 UP_AND_AWAY = new Vec3(.18, .24, 0);

    @Test
    void onePlantPerAcceptedArcFreezesBodySideAndOnlyExtendsWithTakeoff() {
        var view = new WallJumpPoseState();
        assertNull(view.pose());
        view.accept(20, 2, 3, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 0);
        assertEquals(new WallJumpClient.Pose(1, 3, false), view.pose());
        var plant = view.pose();
        view.accept(20, 2, 3, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 180);
        assertSame(plant, view.pose());
        view.accept(22, 2, 9, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 180);
        assertEquals(new WallJumpClient.Pose(1, 9, false), view.pose(), "9 is still the plant boundary");
        view.accept(23, 2, 12, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 180);
        assertEquals(new WallJumpClient.Pose(1, 12, true), view.pose());
        view.accept(26, 2, 21, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 180);
        assertNull(view.pose());
        view.accept(29, 3, 3, RIGHT_WALL_INWARD.reverse(), Vec3.ZERO, 0, 0);
        assertEquals(new WallJumpClient.Pose(-1, 3, false), view.pose());
    }

    @Test
    void blockedCeilingWrongWayAndLateFramesNeverInventASuccessfulPush() {
        for (var blocked : new Vec3[]{Vec3.ZERO, new Vec3(0, .24, 0), new Vec3(-.2, .24, 0),
                new Vec3(.18, 0, 0)}) {
            var view = new WallJumpPoseState();
            view.accept(22, 2, 9, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 0);
            view.accept(23, 2, 12, RIGHT_WALL_INWARD, blocked, .08, 0);
            assertNull(view.pose(), "Age after windup cannot prove a launch");
            view.accept(24, 2, 15, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 0);
            assertNull(view.pose(), "Failure is sticky for this arc");
        }
        var ceiling = new WallJumpPoseState();
        ceiling.accept(23, 2, 12, RIGHT_WALL_INWARD, new Vec3(.18, .003, 0), 0, 0);
        assertNull(ceiling.pose(), "A clipped final step can still have a little positive displacement");
        var late = new WallJumpPoseState();
        late.accept(24, 2, 15, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 0);
        assertNull(late.pose());
    }

    @Test
    void correctionAndHandoffSuppressOnlyTheOldArcAndHeadOnIsNeutral() {
        var view = new WallJumpPoseState();
        view.accept(20, 2, 3, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 90);
        assertEquals(new WallJumpClient.Pose(0, 3, false), view.pose());
        view.suppress();
        view.accept(21, 2, 6, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 0);
        assertNull(view.pose());
        view.accept(23, 2, 12, RIGHT_WALL_INWARD, UP_AND_AWAY, .08, 0);
        assertNull(view.pose());
        view.end();
        view.accept(29, 2, 3, RIGHT_WALL_INWARD, Vec3.ZERO, 0, 180);
        assertEquals(new WallJumpClient.Pose(-1, 3, false), view.pose());
    }
}
