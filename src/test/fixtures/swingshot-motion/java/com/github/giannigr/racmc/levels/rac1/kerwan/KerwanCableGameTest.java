package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.content.item.RacMcItems;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Real player inventory, pose and movement on a disposable laboratory line. */
public final class KerwanCableGameTest {
    private static final double SCALE = KerwanLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final int CARRIED_SLOT = 17;

    private KerwanCableGameTest() {}

    public static void verify(GameTestHelper h, ServerPlayer player, Vec3 start, GameType mode) {
        player.setGameMode(mode);
        Vec3 end = start.add(KerwanLevel.sourceToWorldDirection(24, 0, -4).scale(SCALE));
        var line = new KerwanCableFixture.Line(start, end);
        Vec3 direction = end.subtract(start).normalize();
        Vec3 contact = start.add(direction.scale(SCALE));
        var empty = ItemStack.EMPTY;
        var other = new ItemStack(Items.STONE_AXE);
        var wrench = new ItemStack(RacMcItems.OMNIWRENCH.get());
        var inventory = player.getInventory();
        inventory.selected = 0;
        inventory.setItem(0, empty);
        positionHand(player, contact);
        h.assertTrue(!new KerwanCableFixture(player).tryGrab(line, false),
                "Empty inventory attached without a wrench");
        inventory.setItem(CARRIED_SLOT, new ItemStack(Items.IRON_PICKAXE));
        h.assertTrue(!new KerwanCableFixture(player).tryGrab(line, true),
                "A different tool was accepted as an OmniWrench");

        inventory.offhand.set(0, wrench);
        player.setDeltaMovement(0, -.15, 0);
        h.assertTrue(new KerwanCableFixture(player).tryGrab(line, false),
                "A falling player with the real offhand wrench could not attach");
        inventory.offhand.set(0, empty);
        inventory.setItem(CARRIED_SLOT, wrench);
        positionHand(player, contact);
        h.assertTrue(new KerwanCableFixture(player).tryGrab(line, false)
                        && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty(),
                "Unselected inventory OmniWrench was denied with empty hands");
        inventory.setItem(0, other);
        positionHand(player, contact.add(0, -.95 * SCALE, 0));
        var reach = new KerwanCableFixture(player);
        h.assertTrue(!reach.tryGrab(line, false), "Normal reach attached below the grab window");
        h.assertTrue(reach.tryGrab(line, true), "Fresh attack did not extend hand reach");
        var held = new KerwanCableFixture(player);
        positionHand(player, contact.add(0, -1.6 * SCALE, 0));
        h.assertTrue(!held.tryGrab(line, true), "Extended reach attached too far below the cable");
        positionHand(player, contact.add(0, -.95 * SCALE, 0));
        h.assertTrue(!held.tryGrab(line, true), "Held attack extended reach a second time");
        h.assertTrue(!held.tryGrab(line, false) && held.tryGrab(line, true),
                "Releasing and pressing attack did not renew extended reach");

        positionHand(player, contact);
        var boat = new Boat(player.level(), player.getX(), player.getY(), player.getZ());
        h.assertTrue(player.level().addFreshEntity(boat) && player.startRiding(boat, true),
                "Could not set up a real boat passenger");
        h.assertTrue(!new KerwanCableFixture(player).tryGrab(line, true), "Boat passenger acquired the cable");
        player.stopRiding();
        boat.discard();

        positionHand(player, contact);
        var ride = new KerwanCableFixture(player);
        h.assertTrue(ride.tryGrab(line, false) && ride.sourceSequence() == 0x73,
                "Ordinary grab did not select the original grab pose");
        verifyMotion(h, player, ride, line, direction, contact);
        h.assertTrue(inventory.selected == 0 && player.getMainHandItem() == other
                        && player.getOffhandItem().isEmpty() && inventory.getItem(CARRIED_SLOT) == wrench
                        && wrench.getCount() == 1 && wrench.getDamageValue() == 0,
                "Cable changed the selected item or consumed/damaged the carried wrench");
        System.out.printf("P173_CABLE_FIXTURE_PASS mode=%s grab=0x73 slide=0x66 exit=5 lockout=8%n", mode);
    }

    private static void verifyMotion(GameTestHelper h, ServerPlayer player, KerwanCableFixture ride,
                                     KerwanCableFixture.Line line, Vec3 direction, Vec3 contact) {
        Vec3 end = line.end();
        double along = 0;
        double stepAtCruise = 14 * SCALE / 60;
        double acceleration = 9 * SCALE / (60 * 60);
        double maximum = 0;
        int exitSteps = 0;
        var initialFeet = player.position();
        Vec3 tickMovement = Vec3.ZERO;
        boolean transferred = false;
        for (int step = 0; step < 300; step++) {
            h.assertTrue(!ride.tryGrab(line, step % 2 == 0), "Midline input restarted the cable");
            var motion = ride.step(step == 11);
            if (step < 11) h.assertTrue(ride.sourceSequence() == 0x73, "Grab pose ended early");
            if (step == 11) h.assertTrue(ride.sourceSequence() == 0x66, "Grab did not change to slide");
            if (step < 11) {
                h.assertTrue(Math.abs(motion.movement().dot(direction) - acceleration * step) < 1e-8,
                        "Cable did not accelerate at the authored rate");
            }
            if (along < contact.distanceTo(end) - 1e-8) {
                along += motion.movement().dot(direction);
                maximum = Math.max(maximum, motion.movement().length());
                h.assertTrue(along <= contact.distanceTo(end) + 1e-8, "Line travel overshot its endpoint");
            } else {
                exitSteps++;
                h.assertTrue(Math.abs(motion.movement().x - direction.x * stepAtCruise) < 1e-8
                                && Math.abs(motion.movement().y - direction.y * stepAtCruise
                                + exitSteps * 24 * SCALE / (60 * 60)) < 1e-8,
                        "Endpoint did not preserve forward momentum and apply exit gravity");
            }
            tickMovement = tickMovement.add(motion.movement());
            if (step % 3 == 2 || motion.nativeVelocity() != null) {
                Vec3 feet = player.position();
                player.move(MoverType.SELF, tickMovement);
                h.assertTrue(player.position().distanceToSqr(feet.add(tickMovement)) < 1e-8,
                        "Native movement did not resolve the laboratory cable displacement");
                tickMovement = Vec3.ZERO;
            }
            if (motion.nativeVelocity() != null) {
                h.assertTrue(exitSteps == 5 && ride.sourceSequence() == -1
                                && motion.nativeVelocity().distanceToSqr(motion.movement().scale(3)) < 1e-10,
                        "Native handoff lost exit velocity or timing");
                h.assertTrue(player.position().x > initialFeet.x + end.x - contact.x,
                        "Native movement did not pass the end of the line");
                player.setDeltaMovement(motion.nativeVelocity());
                transferred = true;
                break;
            }
        }
        h.assertTrue(transferred && Math.abs(maximum - stepAtCruise) < 1e-8, "Cable never cruised and handed off");
        var otherLine = new KerwanCableFixture.Line(line.start(), line.start().lerp(end, .75));
        positionHand(player, contact);
        for (int step = 0; step < 8; step++) {
            h.assertTrue(!ride.tryGrab(line, false) && !ride.tryGrab(otherLine, false),
                    "Early regrab bypassed the rider's source-clock lockout");
            ride.step(false);
        }
        h.assertTrue(ride.tryGrab(otherLine, false), "Rider stayed locked after eight source steps");
    }

    private static void positionHand(ServerPlayer player, Vec3 hand) {
        player.moveTo(hand.x - .3 * SCALE, hand.y - 1.34 * SCALE, hand.z, -90, 0);
        player.setOnGround(false);
        player.setDeltaMovement(0, .15, 0);
    }
}
