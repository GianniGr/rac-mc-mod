package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import java.util.List;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Course-authored pickup volume. Its yaw and extents are in the same frame as the native board. */
record RacePickup(Vec3 center, float yaw, Vec3 playerHalf, Vec3 rivalHalf, boolean grounded,
                  int playerBoostTicks, int rivalBoostTicks, int cooldownTicks) {
    RacePickup {
        if (!RaceGate.finite(center) || !Float.isFinite(yaw)
                || !validHalf(playerHalf) || !validHalf(rivalHalf)
                || playerBoostTicks <= 0 || rivalBoostTicks <= 0 || cooldownTicks <= 0) {
            throw new IllegalArgumentException("Invalid race pickup");
        }
    }

    boolean playerTouches(List<RaceMotion> motions, boolean airborne) {
        if (grounded) return !airborne && touches(motions, box(playerHalf), 0);
        var pickup = box(playerHalf);
        var rider = EntityType.PLAYER.getDimensions();
        return touches(motions, bodyContact(pickup, Rac1Hoverboard.BOARD_WIDTH, Rac1Hoverboard.BOARD_HEIGHT, 0), 0)
                || touches(motions, bodyContact(pickup, rider.width(), rider.height(), Rac1Hoverboard.DECK_HEIGHT), 0);
    }

    boolean rivalTouches(List<RaceMotion> motions, boolean airborne) {
        return (!grounded || !airborne) && touches(motions, box(rivalHalf), grounded ? 0 : 0.6);
    }

    private AABB bodyContact(AABB pickup, double width, double height, double bottom) {
        double angle = Math.toRadians(yaw);
        double side = width * .5 * (Math.abs(Math.cos(angle)) + Math.abs(Math.sin(angle)));
        // Test the swept board anchor against the pickup expanded by the upright body in hoop axes.
        return new AABB(pickup.minX - side, pickup.minY - bottom - height, pickup.minZ - side,
                pickup.maxX + side, pickup.maxY - bottom, pickup.maxZ + side);
    }

    private static AABB box(Vec3 half) {
        return new AABB(half.scale(-1), half);
    }

    private boolean touches(List<RaceMotion> motions, AABB box, double height) {
        float angle = (float) Math.toRadians(yaw);
        for (RaceMotion motion : motions) {
            Vec3 from = motion.from().subtract(center).add(0, height, 0).yRot(angle);
            Vec3 to = motion.to().subtract(center).add(0, height, 0).yRot(angle);
            if (box.contains(from) || box.contains(to) || box.clip(from, to).isPresent()) return true;
        }
        return false;
    }

    private static boolean validHalf(Vec3 half) {
        return RaceGate.finite(half) && half.x > 0 && half.y > 0 && half.z > 0;
    }
}
