package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Input;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Lift;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Phase;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Route;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RilgarLiftMotionTest {
    static final Route PLAZA = new Route(Lift.PLAZA, 295, 260, 78.3000031f, 100,
            (float) Math.PI / 2, -(float) Math.PI / 2);
    private static final Input EMPTY = new Input(Vec3.ZERO, 0, false, false);

    @Test
    void halfTurnUsesRetailSignAndRotatesTheLocalAnchor() {
        assertEquals(-(float) Math.PI, PLAZA.signedTurn());
        var pose = PLAZA.pose(.5f);
        assertEquals(0, pose.yaw());
        var local = new Vec3(.25, .75, .125);
        assertEquals(0, pose.localPoint(pose.worldPoint(local)).distanceTo(local), 1e-12);
        assertEquals(16.27499771118164, PLAZA.pose(1).pivot().y - PLAZA.pose(0).pivot().y, 1e-12);
    }

    @Test
    void callsRequireGroundedOppositeHeightAndAnnulusWhileRideRequiresCentreSupport() {
        State bottom = idleBottom(PLAZA);
        Vec3 upper = PLAZA.pose(1).pivot();
        assertEquals(bottom, RilgarLiftMotion.advance(PLAZA, bottom, new Input(upper, 3.75, true, false)));
        assertEquals(bottom, RilgarLiftMotion.advance(PLAZA, bottom, new Input(upper, 24, true, false)));
        assertEquals(bottom, RilgarLiftMotion.advance(PLAZA, bottom, new Input(upper, 6, false, false)));
        assertEquals(bottom, RilgarLiftMotion.advance(PLAZA, bottom, new Input(upper.add(0, 1.5, 0), 6, true, false)));
        var call = RilgarLiftMotion.advance(PLAZA, bottom, new Input(upper, 6, true, false));
        assertEquals(Phase.MOVING, call.phase());
        assertFalse(call.cutaway());
        assertEquals(.004166667, tick(PLAZA, call, EMPTY, 5).progress(), 1e-8);

        var fading = RilgarLiftMotion.advance(PLAZA, bottom, centre(PLAZA, 0));
        assertEquals(Phase.FADING, fading.phase());
        assertEquals(Phase.FADING, tick(PLAZA, fading, EMPTY, 7).phase());
        assertEquals(Phase.MOVING, tick(PLAZA, fading, EMPTY, 8).phase());
        var ride = tick(PLAZA, fading, EMPTY, 8);
        assertEquals(.004224272, tick(PLAZA, ride, EMPTY, 10).progress(), 1e-8);
        assertEquals(.324885190, tick(PLAZA, ride, EMPTY, 100).progress(), 1e-8);
    }

    @Test
    void allThreeTravelBothWaysWithTheSourceArrivalWindowAndAllowAlighting() {
        var district = new Route(Lift.DISTRICT, 408.429993f, 332.269989f, 62.0999985f, 70,
                -2.064939f, 1.04976892f);
        var sewer = new Route(Lift.SEWER, 252.929993f, 237.449997f, 45, 100.300003f, .798972f,
                -(float) Math.PI / 2);
        State sewerRide = tick(sewer, RilgarLiftMotion.advance(sewer, idleBottom(sewer), centre(sewer, 0)), EMPTY, 8);
        assertEquals(Phase.MOVING, tick(sewer, sewerRide, EMPTY, 586).phase());
        var sewerArrival = tick(sewer, sewerRide, EMPTY, 587);
        assertEquals(Phase.ALIGHT, sewerArrival.phase());
        assertEquals(.990210950, sewerArrival.progress(), 1e-8);
        for (Route route : List.of(district, PLAZA, sewer)) {
            State fading = RilgarLiftMotion.advance(route, idleBottom(route), centre(route, 0));
            State top = arrive(route, tick(route, fading, EMPTY, 8));
            assertEquals(Phase.ALIGHT, top.phase());
            assertTrue(top.progress() > .99f && top.progress() <= 1);
            assertEquals(120, top.timer());
            assertEquals(30, tick(route, top, centre(route, top.progress()), 140).timer());
            State topIdle = RilgarLiftMotion.advance(route, top, EMPTY);
            assertEquals(Phase.IDLE, topIdle.phase());
            State down = RilgarLiftMotion.advance(route, topIdle, centre(route, topIdle.progress()));
            State bottom = arrive(route, tick(route, down, EMPTY, 8));
            assertEquals(Phase.ALIGHT, bottom.phase());
            assertTrue(bottom.progress() < .01f && bottom.progress() >= 0);
        }
    }

    private static Input centre(Route route, float progress) {
        return new Input(route.pose(progress).pivot(), 0, true, true);
    }

    private static State idleBottom(Route route) {
        return tick(route, State.initial(0, 0), EMPTY, 2);
    }

    private static State tick(Route route, State state, Input input, int ticks) {
        for (int i = 0; i < ticks; i++) state = RilgarLiftMotion.advance(route, state, input);
        return state;
    }

    private static State arrive(Route route, State state) {
        for (int i = 0; state.phase() == Phase.MOVING && i < 700; i++) {
            state = RilgarLiftMotion.advance(route, state, EMPTY);
        }
        return state;
    }
}
