package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class PlayerTriangleMovementMixin {
    @ModifyExpressionValue(method = "canFallAtLeast", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean racmc$meshSneakSupport(boolean vanillaEmpty, double x, double z, float distance) {
        Player player = (Player) (Object) this;
        if (!vanillaEmpty || distance <= 0) {
            return vanillaEmpty;
        }
        AABB body = player.getBoundingBox().move(x, 0, z);
        var collision = MovingTriangleViews.movement(player.level(), body.inflate(0, 2 * distance, 0).inflate(1e-4));
        if (!collision.ready()) return true;
        TriangleMesh mesh = collision.mesh();
        if (TriangleMovement.supportedByReceiver(player, body, distance)) {
            return false;
        }
        if (mesh == null) {
            return true;
        }
        if (TriangleMovement.supported(mesh, body, distance)) {
            return false;
        }
        // Testing only at the old foot Y would make sneak-walking uphill see a ledge.
        return !mesh.overlaps(body) || !TriangleMovement.supported(mesh, body.move(0, distance, 0), 2 * distance);
    }

    @ModifyExpressionValue(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean racmc$meshPoseClearance(boolean vanillaClear, Pose pose) {
        Player player = (Player) (Object) this;
        return vanillaClear && racmc$meshFits(player, pose);
    }

    @WrapOperation(method = "updatePlayerPose", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/player/Player;setPose(Lnet/minecraft/world/entity/Pose;)V"))
    private void racmc$forcedPoseClearance(Player player, Pose pose, Operation<Void> original) {
        if (player.noPhysics || player.isPassenger() || racmc$meshFits(player, pose)) {
            original.call(player, pose);
        }
    }

    private static boolean racmc$meshFits(Player player, Pose pose) {
        AABB box = player.getDimensions(pose).makeBoundingBox(player.position());
        if (!TriangleMovement.hasVolume(box)) {
            return true;
        }
        var collision = MovingTriangleViews.movement(player.level(), box.inflate(1e-4));
        if (!collision.ready() || collision.mesh() != null && collision.mesh().overlaps(box)) return false;
        if (contains(player.getBoundingBox(), box)) return true;
        return NovalisMechanismCollision.pieces(player.level(), box).stream().noneMatch(piece -> piece.overlaps(box))
                && WaterworksStones.nativeTops(player.level(), box).stream().noneMatch(top -> top.overlaps(box));
    }

    private static boolean contains(AABB outer, AABB inner) {
        return outer.minX <= inner.minX && outer.minY <= inner.minY && outer.minZ <= inner.minZ
                && outer.maxX >= inner.maxX && outer.maxY >= inner.maxY && outer.maxZ >= inner.maxZ;
    }
}
