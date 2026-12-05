package com.github.giannigr.racmc.content.helga;

import com.github.giannigr.racmc.content.item.RacMcEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** Creative placement on supported ground, following Big Al's stationary actor placement. */
public final class HelgaSpawnEgg extends Item {
    public HelgaSpawnEgg(Properties properties) { super(properties); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.isCreative() || context.getClickedFace() != Direction.UP) {
            return InteractionResult.FAIL;
        }
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getLevel() instanceof ServerLevel level) || !(player instanceof ServerPlayer placer)) {
            return InteractionResult.FAIL;
        }
        var support = context.getClickedPos();
        if (!placer.canInteractWithBlock(support, 0) || !level.hasChunkAt(support)
                || !level.mayInteract(placer, support)
                || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) {
            return InteractionResult.FAIL;
        }
        var actor = new Helga(RacMcEntities.HELGA.get(), level);
        var feet = Vec3.atBottomCenterOf(support.above());
        actor.moveTo(feet.x, feet.y, feet.z, placer.getYRot(), 0);
        var box = actor.getBoundingBox();
        var min = BlockPos.containing(box.minX, box.minY, box.minZ);
        var max = BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ));
        if (level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(box) || !level.hasChunksAt(min, max)) {
            return InteractionResult.FAIL;
        }
        for (var pos : BlockPos.betweenClosed(min, max)) {
            if (!level.mayInteract(placer, pos)) return InteractionResult.FAIL;
        }
        if (!level.noCollision(actor, box) || level.containsAnyLiquid(box)
                || !level.getEntities(actor, box, Entity::isPickable).isEmpty()) {
            return InteractionResult.FAIL;
        }
        return level.addFreshEntity(actor) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
}
