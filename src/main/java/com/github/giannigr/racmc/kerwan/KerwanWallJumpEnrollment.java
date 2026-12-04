package com.github.giannigr.racmc.kerwan;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/** Kerwan cable ownership and opt-in lower-shaft diagnostic scope. */
public final class KerwanWallJumpEnrollment {
    private static final AABB AREA = new AABB(-43.5, 65.9, -31, -40.75, 73.5, -26.65);

    private KerwanWallJumpEnrollment() {}

    public static boolean inLowerShaft(Player player, AABB box) {
        return player.level().dimension().equals(KerwanLevel.LEVEL) && AREA.intersects(box);
    }

    public static boolean cableOwnsTravel(Player player) {
        return player instanceof ServerPlayer server ? KerwanCableTravel.ownsTravel(server)
                : KerwanCablePose.of(player) != KerwanCablePose.IDLE;
    }
}
