package com.github.giannigr.racmc.gameplay.weapons.taunter;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Native main-hand Use owns intent. There is no ammo or custom input packet. */
public final class TaunterItem extends Item {
    public TaunterItem(Properties properties) { super(properties); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer owner) {
            if (!TaunterUse.begin(owner, stack)) return InteractionResultHolder.fail(stack);
        } else {
            player.startUsingItem(hand);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return 72_000; }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (user instanceof ServerPlayer owner) TaunterUse.advance(owner, stack);
    }

    @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int ticksLeft) {
        if (user instanceof ServerPlayer owner) TaunterUse.release(owner, stack);
    }
}
