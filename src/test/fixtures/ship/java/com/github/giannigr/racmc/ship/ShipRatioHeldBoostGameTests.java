package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;
import static com.github.giannigr.racmc.ship.ShipWorldGameTests.*;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_ship_ratio")
@PrefixGameTestTemplate(false)
public final class ShipRatioHeldBoostGameTests {
    @GameTest(template = "empty", timeoutTicks = 150)
    public static void ratioCeilingStopsBoostThenShipLandsWithoutDismount(GameTestHelper h) {
        var level = h.getLevel();
        var base = pad(h);
        var center = Vec3.atBottomCenterOf(base);
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 34; z++) {
            level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(base.offset(x, 11, z), Blocks.STONE.defaultBlockState());
        }
        var ship = craft(level, center);
        var pilot = player(level, center.add(0, 0, -5.70), "ratio-vertical");
        var frames = new Frames(h, ship, pilot);
        board(h, ship, pilot);
        h.runAtTickTime(29, () -> frames.send(ACTIVE));
        double[] max = {0, 0, 0};
        boolean[] stoppedAtCeiling = {false};
        for (int tick = 30; tick <= 74; tick++) {
            int flags = ACTIVE | UP | (tick >= 50 ? FORWARD : 0) | (tick == 50 ? BOOST_HELD | BOOST_PRESS : 0);
            h.runAtTickTime(tick, () -> {
                var velocity = ship.getDeltaMovement();
                max[0] = Math.max(max[0], velocity.y);
                max[2] = Math.max(max[2], velocity.horizontalDistance());
                if (Math.abs(ship.getBoundingBox().maxY - (center.y + 11)) < 1e-6 && velocity.y == 0) {
                    h.assertTrue(velocity.horizontalDistance() == 0 && ship.engineThrust() == ShipThrust.OFF,
                            "Ceiling guard kept delivering boost");
                    stoppedAtCeiling[0] = true;
                }
                frames.send(flags);
            });
        }
        boolean[] approach = {false};
        for (int tick = 75; tick <= 131; tick++) {
            int bits = ACTIVE | SNEAK | BRAKE | BOOST_HELD | (tick == 75 ? EXIT_PRESS : 0);
            h.runAtTickTime(tick, () -> {
                max[1] = Math.max(max[1], -ship.getDeltaMovement().y);
                approach[0] |= ship.engineState() == ShipEngineState.APPROACH;
                h.assertTrue(ship.getBbWidth() == 10.4F && ship.getBoundingBox().maxY <= center.y + 11.000001
                        && ship.getY() >= center.y - 1e-6 && pilot.getVehicle() == ship,
                        "Ratio hull crossed a vertical collision or ejected held Sneak");
                frames.send(bits);
            });
        }
        h.runAtTickTime(133, () -> {
            h.assertTrue(max[0] >= .179 && max[1] >= .139 && max[2] >= 1.49
                    && max[0] <= .180001 && max[1] <= .140001 && max[2] <= 1.500001 && stoppedAtCeiling[0],
                    "Ratio forward boost, normal vertical caps or ceiling stop was not witnessed");
            h.assertTrue(approach[0] && ship.engineState() == ShipEngineState.SUPPORTED
                    && Math.abs(ship.getY() - center.y) < 1e-6 && ship.engineThrust() == ShipThrust.OFF
                    && pilot.getVehicle() == ship, "Landing did not confirm while staying seated");
            clean(level, ship, pilot);
            h.succeed();
        });
    }
}
