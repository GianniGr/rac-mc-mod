package com.github.giannigr.racmc.item.weapon.suckcannon;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

public final class SuckCannonItem extends Item {
    private final Supplier<DataComponentType<SuckCannonMagazine>> magazineType;
    private final Supplier<EntityType<SuckCannonShot>> shotType;

    public SuckCannonItem(Properties properties, Supplier<DataComponentType<SuckCannonMagazine>> magazineType,
                          Supplier<EntityType<SuckCannonShot>> shotType) {
        super(properties.stacksTo(1));
        this.magazineType = magazineType;
        this.shotType = shotType;
    }

    public SuckCannonMagazine magazine(ItemStack stack) {
        return stack.getOrDefault(magazineType.get(), SuckCannonMagazine.EMPTY);
    }

    void magazine(ItemStack stack, SuckCannonMagazine value) {
        if (value.isEmpty()) stack.remove(magazineType.get());
        else stack.set(magazineType.get(), value);
    }

    SuckCannonShot newShot(Level level) {
        return shotType.get().create(level);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer server) SuckCannonUse.press(server, this, stack);
        else player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72_000;
    }

    @Override public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (entity instanceof ServerPlayer server) SuckCannonUse.hold(server, this, stack);
    }

    @Override public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer server) SuckCannonUse.release(server, stack);
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines,
                                          TooltipFlag flags) {
        lines.add(Component.translatable("item.racmc.suck_cannon.loaded", magazine(stack).size(),
                SuckCannonMagazine.CAPACITY));
    }

    @Override public boolean isBarVisible(ItemStack stack) { return !magazine(stack).isEmpty(); }
    @Override public int getBarWidth(ItemStack stack) {
        return Math.round(13f * magazine(stack).size() / SuckCannonMagazine.CAPACITY);
    }
    @Override public int getBarColor(ItemStack stack) { return 0x009e82; }
}
