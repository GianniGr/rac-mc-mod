package com.github.giannigr.racmc.kerwan;

import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.traversal.WallJumpRoutes;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Level-owned enrollment of the measured lower shaft; shared movement has no Kerwan coordinates. */
public final class KerwanWallJumpEnrollment {
    private static final NovalisCollisionIdentity MEASURED = new NovalisCollisionIdentity(2,
            "a5f2248fd0cce7379fd52b6717e83d4e4224762b9fa59526b3570751bb276290");
    private static final AABB AREA = new AABB(-43.5, 65.9, -31, -40.75, 73.5, -26.65);
    private static final List<WallJumpRoutes.Face> LOWER = List.of(
            new WallJumpRoutes.Face(0, new Vec3(0, 0, 1), Set.of(35425, 35426)),
            new WallJumpRoutes.Face(1, new Vec3(0, 0, -1), Set.of(28737, 28738, 28782)));

    private KerwanWallJumpEnrollment() {}

    public static boolean matches(ResourceKey<Level> dimension, OriginalCollisionProfile profile,
                                  NovalisCollisionIdentity identity) {
        return profile == KerwanLevel.ORIGINAL_COLLISION && dimension.equals(KerwanLevel.LEVEL)
                && MEASURED.equals(identity);
    }

    public static boolean inLowerShaft(Player player, AABB box) {
        return player.level().dimension().equals(KerwanLevel.LEVEL) && AREA.intersects(box);
    }

    public static void attach(Level level, OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                              TriangleMesh mesh) {
        if (matches(level.dimension(), profile, identity)) {
            WallJumpRoutes.attach(level, mesh, KerwanLevel.SOURCE_LEVEL_ID, AREA, LOWER,
                    player -> player instanceof ServerPlayer server ? KerwanCableTravel.ownsTravel(server)
                            : KerwanCablePose.of(player) != KerwanCablePose.IDLE);
        }
    }
}
