package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.novalis.mechanism.NovalisMechanismCollision;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** One Minecraft tick of contact and consequent movement, common to authority and prediction. */
final class NovalisWallJumpActor {
    private static final int SOURCE_STEPS_PER_TICK = 3;

    private NovalisWallJumpActor() {}

    static boolean step(Player player, NovalisWallJump controller, List<NovalisWallContact.Surface> route,
                        boolean jump, boolean traversalOwned) {
        return step(player, controller, route, jump, traversalOwned, null);
    }

    static boolean step(Player player, NovalisWallJump controller, List<NovalisWallContact.Surface> route,
                        boolean jump, boolean traversalOwned, @Nullable KerwanWallJumpTrace.Sample trace) {
        var level = player.level();
        var box = player.getBoundingBox();
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        boolean compatible = mesh != null && !traversalOwned && loaded(player, box)
                && !player.noPhysics && player.hurtTime == 0 && Rac1ClankNativeCollision.compatible(player);
        var contact = compatible && !player.onGround() ? contact(player, mesh, box, route, trace) : null;
        boolean grounded = player.onGround() || compatible && (contact != null || controller.active())
                && supported(player, mesh, box);
        boolean kicked = controller.input(contact, jump, grounded, compatible);
        if (trace != null) trace.contact(compatible, grounded, contact, kicked);
        if (!controller.active()) return false;
        var velocity = Vec3.ZERO;
        boolean moved = false;
        for (int step = 0; step < SOURCE_STEPS_PER_TICK && controller.active(); step++) {
            var delta = controller.step();
            if (!loaded(player, player.getBoundingBox().expandTowards(delta))) {
                controller.input(null, jump, false, false);
                break;
            }
            var before = player.position();
            player.move(MoverType.SELF, delta);
            moved = true;
            if (player.level() != level || !player.isAlive() || player.isRemoved()) break;
            var actual = player.position().subtract(before);
            if (player instanceof ServerPlayer server) {
                server.doCheckFallDamage(actual.x, actual.y, actual.z, server.onGround());
            }
            if (player.level() != level || !player.isAlive() || player.isRemoved()) break;
            controller.resolved(delta, actual, player.onGround());
            velocity = actual.scale(SOURCE_STEPS_PER_TICK);
        }
        if (moved && player.level() == level && player.isAlive() && !player.isRemoved()) {
            player.setDeltaMovement(velocity);
        }
        return moved;
    }

    static boolean hasEligibleContact(Player player, WallJumpRoutes.Route route) {
        var box = player.getBoundingBox();
        return route.area().intersects(box) && !route.competing().test(player)
                && !player.onGround() && !player.noPhysics && player.hurtTime == 0 && loaded(player, box)
                && Rac1ClankNativeCollision.compatible(player)
                && contact(player, route.mesh(), box, route.surfaces(), null) != null && !supported(player, route.mesh(), box);
    }

    private static @Nullable NovalisWallJump.Face contact(Player player, TriangleMesh mesh,
                                                          AABB box, List<NovalisWallContact.Surface> route,
                                                          @Nullable KerwanWallJumpTrace.Sample trace) {
        var level = player.level();
        return NovalisWallContact.find(mesh, box, route, probe -> loaded(player, probe) && level.noCollision(player, probe)
                && NovalisMechanismCollision.pieces(level, probe).stream().noneMatch(piece -> piece.overlaps(probe)),
                trace == null ? null : trace::probe);
    }

    private static boolean supported(Player player, TriangleMesh mesh, AABB box) {
        return TriangleMovement.supported(mesh, box) || TriangleMovement.supportedByVanilla(player, box)
                || TriangleMovement.supportedByReceiver(player, box);
    }

    static boolean loaded(Player player, AABB area) {
        return player.level().hasChunksAt(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ));
    }
}
