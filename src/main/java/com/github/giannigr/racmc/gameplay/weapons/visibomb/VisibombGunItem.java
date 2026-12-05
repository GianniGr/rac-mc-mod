package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class VisibombGunItem extends Item {
    private final Supplier<? extends Item> ammo;
    private final Supplier<? extends EntityType<VisibombMissile>> missile;

    public VisibombGunItem(Properties properties, Supplier<? extends Item> ammo,
                           Supplier<? extends EntityType<VisibombMissile>> missile) {
        super(properties);
        this.ammo = Objects.requireNonNull(ammo);
        this.missile = Objects.requireNonNull(missile);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer owner && !VisibombServer.launch(owner, stack, ammo, missile)) {
            return InteractionResultHolder.fail(stack);
        }
        if (level.isClientSide()) VisibombNetwork.localLaunchAttempt(player, stack);
        player.startUsingItem(hand); // Native release gives one launch per press, not automatic repeat fire.
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity owner) { return 72_000; }
}
