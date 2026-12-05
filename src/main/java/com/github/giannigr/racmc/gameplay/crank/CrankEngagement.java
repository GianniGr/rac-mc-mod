package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.content.item.Rac1WrenchItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** Match the client preview and authority's basic approach bounds. Authority adds level permissions. */
public final class CrankEngagement {
    private static final double REACH = 1.75 * .75;

    private CrankEngagement() {}

    public static boolean onFoot(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.getAbilities().flying && !player.isFallFlying() && !player.isPassenger()
                && player.getPose() == Pose.STANDING && !player.isInWater() && !player.isInLava()
                && !player.isUsingItem() && !player.isAutoSpinAttack() && !player.onClimbable()
                && player.getMainHandItem().getItem() instanceof Rac1WrenchItem;
    }

    public static boolean canApproach(Player player, CrankPlacement placement) {
        if (!onFoot(player) || !player.onGround() || player.isShiftKeyDown()
                || player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())
                || WrenchActions.busy(player)) return false;
        Vec3 offset = player.position().subtract(placement.anchor());
        Vec3 inward = new Vec3(-offset.x, 0, -offset.z);
        Vec3 facing = Vec3.directionFromRotation(0, player.getYRot());
        if (inward.lengthSqr() >= REACH * REACH || inward.dot(facing) <= 0
                || offset.y <= .075 || offset.y >= .375) return false;
        Vec3 eye = player.getEyePosition();
        Vec3 grip = placement.anchor().add(0, .45, 0);
        var level = player.level();
        if (!level.hasChunkAt(BlockPos.containing(grip)) || !level.hasChunkAt(BlockPos.containing(eye))
                || !level.hasChunkAt(BlockPos.containing(grip.x, grip.y, eye.z))
                || !level.hasChunkAt(BlockPos.containing(eye.x, eye.y, grip.z))) return false;
        return TriangleRays.misses(TriangleRays.clip(level,
                new ClipContext(eye, grip, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)));
    }
}
