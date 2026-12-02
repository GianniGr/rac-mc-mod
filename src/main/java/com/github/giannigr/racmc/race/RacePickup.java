package com.github.giannigr.racmc.race;

import java.util.List;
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
        return (!grounded || !airborne) && touches(motions, playerHalf, 0);
    }

    boolean rivalTouches(List<RaceMotion> motions, boolean airborne) {
        return (!grounded || !airborne) && touches(motions, rivalHalf, grounded ? 0 : 0.6);
    }

    private boolean touches(List<RaceMotion> motions, Vec3 half, double height) {
        AABB box = new AABB(half.scale(-1), half);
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
