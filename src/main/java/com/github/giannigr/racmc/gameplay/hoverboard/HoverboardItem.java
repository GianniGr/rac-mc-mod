package com.github.giannigr.racmc.gameplay.hoverboard;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/** Places a persistent free-ride board on the top of a dry support block. */
public final class HoverboardItem extends Item {
    public HoverboardItem(Properties properties) { super(properties); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.isCreative() || !player.isAlive() || player.isPassenger()
                || context.getClickedFace() != Direction.UP) return InteractionResult.FAIL;
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        return player instanceof ServerPlayer placer && Rac1Hoverboard.placeForFreeRide(placer, context.getClickedPos())
                ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
}
