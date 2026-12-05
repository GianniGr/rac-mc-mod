package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawUse;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class TeslaClawItem extends Item {
    private static final int USE_DURATION = 72_000;

    private final Supplier<? extends Item> ammo;

    public TeslaClawItem(Properties properties, Supplier<? extends Item> ammo) {
        super(properties);
        this.ammo = Objects.requireNonNull(ammo);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer owner && !TeslaClawUse.begin(owner, stack, ammo.get())) {
            return InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return USE_DURATION;
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (user instanceof ServerPlayer player) TeslaClawUse.advance(player, stack, ammo.get());
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int ticksLeft) {
        if (user instanceof ServerPlayer player) TeslaClawUse.release(player);
    }
}
