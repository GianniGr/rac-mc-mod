package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Native main-hand use carries held intent; only the server admits and samples flame. */
public final class PyrocitorItem extends Item {
    public PyrocitorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer server && server.level() == level) {
            PyrocitorServer.press(server, stack);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (entity instanceof ServerPlayer player && player.level() == level) {
            PyrocitorServer.hold(player, stack);
        }
    }

    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) PyrocitorServer.release(player, stack);
    }
}
