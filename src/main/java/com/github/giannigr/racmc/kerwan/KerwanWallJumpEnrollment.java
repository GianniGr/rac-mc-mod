package com.github.giannigr.racmc.kerwan;

import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** The existing Kerwan ledge admission and opt-in lower-shaft diagnostic scope. */
public final class KerwanWallJumpEnrollment {
    private static final NovalisCollisionIdentity MEASURED = new NovalisCollisionIdentity(2,
            "a5f2248fd0cce7379fd52b6717e83d4e4224762b9fa59526b3570751bb276290");
    private static final AABB AREA = new AABB(-43.5, 65.9, -31, -40.75, 73.5, -26.65);

    private KerwanWallJumpEnrollment() {}

    public static boolean matches(ResourceKey<Level> dimension, OriginalCollisionProfile profile,
                                  NovalisCollisionIdentity identity) {
        return profile == KerwanLevel.ORIGINAL_COLLISION && dimension.equals(KerwanLevel.LEVEL)
                && MEASURED.equals(identity);
    }

    public static boolean inLowerShaft(Player player, AABB box) {
        return player.level().dimension().equals(KerwanLevel.LEVEL) && AREA.intersects(box);
    }

    public static boolean cableOwnsTravel(Player player) {
        return player instanceof ServerPlayer server ? KerwanCableTravel.ownsTravel(server)
                : KerwanCablePose.of(player) != KerwanCablePose.IDLE;
    }
}
