package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;
import static com.github.giannigr.racmc.ship.ShipFlight.MouseTurn.NONE;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ShipThrustTest {
    @Test
    void cruiseAndBoostUseTheResolvedBowAxisInsteadOfCoastingOrLateralMotion() {
        var forward = new Vec3(0, 0, .3);
        for (int flags : new int[]{ACTIVE, ACTIVE | BOOST_SELECTED}) {
            var drive = step(flags, NONE, 0, 0, Vec3.ZERO, false, true, true);
            assertTrue(drive.deliveredForward(forward));
            assertFalse(drive.deliveredForward(new Vec3(.3, .1, 0)));
            assertFalse(drive.deliveredForward(forward.reverse()));
            assertFalse(step(flags | BRAKE, NONE, 0, 0, forward, false, true, true).deliveredForward(forward));
            assertFalse(step(flags, NONE, 0, 0, forward, false, true, false).deliveredForward(forward));
            assertFalse(step(flags, NONE, 0, 0, forward, true, false, true).deliveredForward(forward));
            assertTrue(step(flags, NONE, 90, 0, Vec3.ZERO, false, true, true).deliveredForward(new Vec3(-.3, 0, 0)));
        }
    }
}
