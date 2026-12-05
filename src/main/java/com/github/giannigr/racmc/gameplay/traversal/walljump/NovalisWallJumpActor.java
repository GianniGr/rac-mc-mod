package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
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

    static boolean step(Player player, NovalisWallJump controller, WallJumpRoutes.Route route,
                        boolean jump, boolean traversalOwned) {
        return step(player, controller, route, jump, traversalOwned, null);
    }

    static boolean step(Player player, NovalisWallJump controller, WallJumpRoutes.Route route,
                        boolean jump, boolean traversalOwned, @Nullable KerwanWallJumpTrace.Sample trace) {
        var level = player.level();
        var box = player.getBoundingBox();
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        boolean compatible = mesh != null && !player.onGround() && !traversalOwned && compatible(player, box);
        var contact = compatible ? contact(player, mesh, box, route, controller.chained(), trace) : null;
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

    static boolean hasEligibleContact(Player player, WallJumpRoutes.Route route, boolean chained) {
        var box = player.getBoundingBox();
        var mesh = LevelTriangleMeshes.get(player.level()).orElse(null);
        return mesh != null && !route.competing().test(player) && !player.onGround() && compatible(player, box)
                && contact(player, mesh, box, route, chained, null) != null && !supported(player, mesh, box);
    }

    static boolean canContinue(Player player, WallJumpRoutes.Route route) {
        var body = player.getBoundingBox();
        var mesh = LevelTriangleMeshes.get(player.level()).orElse(null);
        return mesh != null && !route.competing().test(player) && !player.onGround()
                && compatible(player, body) && !supported(player, mesh, body);
    }

    private static boolean compatible(Player player, AABB box) {
        return !player.noPhysics && player.hurtTime == 0 && loaded(player, box)
                && Rac1ClankNativeCollision.compatible(player);
    }

    private static @Nullable NovalisWallJump.Face contact(Player player, TriangleMesh mesh, AABB box,
            WallJumpRoutes.Route route, boolean chained, @Nullable KerwanWallJumpTrace.Sample trace) {
        var level = player.level();
        double scale = route.collision().blocksPerSourceUnit();
        double yaw = Math.toRadians(player.getYRot());
        var facing = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        var moving = MovingTriangleViews.candidates(level, NovalisWallContact.probeBounds(box, facing, chained, scale));
        if (moving.stream().anyMatch(surface -> surface.mesh() == null)) return null;
        var down = new Vec3(0, -.4 * scale, 0);
        if (player.getDeltaMovement().y < -scale
                || mesh.sweep(box, down).contact().isPresent()
                || moving.stream().anyMatch(wall -> wall.mesh().sweep(box, down).contact()
                        .filter(hit -> hit.normal().y > .7).isPresent())) return null;
        return NovalisWallContact.find(route, mesh, box, facing, chained,
                probe -> loaded(player, probe) && level.noCollision(player, probe)
                        && NovalisMechanismCollision.pieces(level, probe).stream().noneMatch(piece -> piece.overlaps(probe)),
                moving, trace == null ? null : trace::probe);
    }

    private static boolean supported(Player player, TriangleMesh mesh, AABB box) {
        var composed = MovingTriangleViews.movement(player.level(), box.expandTowards(0, -.0025, 0)).mesh();
        return TriangleMovement.supported(composed == null ? mesh : composed, box)
                || TriangleMovement.supportedByVanilla(player, box)
                || TriangleMovement.supportedByReceiver(player, box);
    }

    static boolean loaded(Player player, AABB area) {
        return player.level().hasChunksAt(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ));
    }
}
