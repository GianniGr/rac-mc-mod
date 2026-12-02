package com.github.giannigr.racmc.shifty;

import com.github.giannigr.racmc.item.RacMcEntities;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** Creative placement tool, with no dispenser, Survival placement, recipe or drop path. */
public final class ShiftyPlacementItem extends Item {
    public ShiftyPlacementItem(Properties properties) { super(properties); }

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
        var feet = support.above();
        if (!placer.canInteractWithBlock(support, 0) || !level.hasChunkAt(feet)
                || level.isOutsideBuildHeight(feet.above()) || !level.mayInteract(placer, support)
                || !level.mayInteract(placer, feet) || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) {
            return InteractionResult.FAIL;
        }

        var actor = new ShiftySalesman(RacMcEntities.SHIFTY_SALESMAN.get(), level);
        var position = Vec3.atBottomCenterOf(feet);
        actor.moveTo(position.x, position.y, position.z, placer.getYRot() + 180, 0);
        var box = actor.getBoundingBox();
        if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(actor, box)
                || level.containsAnyLiquid(box) || !level.getEntities(actor, box, Entity::isPickable).isEmpty()) {
            return InteractionResult.FAIL;
        }
        return level.addFreshEntity(actor) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
}
