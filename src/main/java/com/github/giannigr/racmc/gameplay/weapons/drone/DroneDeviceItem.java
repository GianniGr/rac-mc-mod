package com.github.giannigr.racmc.gameplay.weapons.drone;

import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Java Edition's explicit Use replaces the original quick-select activation. */
public final class DroneDeviceItem extends Item {
    private final Supplier<? extends Item> ammo;
    private final Supplier<EntityType<DroneEntity>> drones;

    public DroneDeviceItem(Properties properties, Supplier<? extends Item> ammo,
                           Supplier<EntityType<DroneEntity>> drones) {
        super(properties);
        this.ammo = Objects.requireNonNull(ammo);
        this.drones = Objects.requireNonNull(drones);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator())
            return InteractionResultHolder.pass(stack);
        if (level.isClientSide()) return InteractionResultHolder.success(stack);
        return player instanceof ServerPlayer owner && DroneSwarm.deploy(owner, stack, ammo.get(), drones.get())
                ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
    }
}
