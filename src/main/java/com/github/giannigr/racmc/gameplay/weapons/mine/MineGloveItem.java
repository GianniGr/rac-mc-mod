package com.github.giannigr.racmc.gameplay.weapons.mine;

import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Native discrete use; this item does not accept a client-selected aim point or target. */
public final class MineGloveItem extends Item {
    public static final int WINDUP_TICKS = 6;
    public static final int USE_DURATION = 72000;
    static final int COOLDOWN_TICKS = 7; // ceil(20 original frames / 3)

    private final Supplier<? extends Item> ammo;
    private final Supplier<? extends EntityType<MineGloveMine>> mineType;
    private final WeakHashMap<ServerPlayer, Windup> windups = new WeakHashMap<>();

    private record Windup(ResourceKey<Level> dimension, ItemStack stack, int slot) {}

    public MineGloveItem(Properties properties, Supplier<? extends Item> ammo,
                         Supplier<? extends EntityType<MineGloveMine>> mineType) {
        super(properties);
        this.ammo = ammo;
        this.mineType = mineType;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer owner) {
            if (!owner.isAlive() || owner.isSpectator() || owner.isUsingItem()
                    || owner.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            if (!hasAmmo(owner)) {
                owner.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
                MineGloveAction.dry(owner);
                return InteractionResultHolder.fail(stack);
            }
            var windup = new Windup(level.dimension(), stack, owner.getInventory().selected);
            owner.startUsingItem(hand);
            if (!valid(owner, level, stack, windup.slot())) return InteractionResultHolder.fail(stack);
            windups.put(owner, windup);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return USE_DURATION; }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (!(user instanceof ServerPlayer owner) || USE_DURATION - remaining != WINDUP_TICKS - 1) return;
        var windup = windups.remove(owner);
        if (windup == null || windup.dimension() != level.dimension() || windup.stack() != stack
                || !valid(owner, level, stack, windup.slot())) return;
        int slot = windup.slot();
        var server = owner.serverLevel();
        boolean gold = Rac1GoldWeaponVariants.isGoldForUse(owner, Rac1GoldWeapon.MINE_GLOVE, stack);
        FireService.fire(() -> valid(owner, server, stack, slot) ? reserve(owner, ammo.get()) : null,
                new FireService.ProjectileFactory<MineGloveMine>() {
                    @Override public MineGloveMine prepare() {
                        var cast = MineGloveCast.resolve(owner, gold);
                        if (cast == null) return null;
                        var mine = new MineGloveMine(mineType.get(), server);
                        mine.prepare(owner, cast, gold);
                        return mine;
                    }

                    @Override public boolean admit(MineGloveMine mine) {
                        var at = mine.position();
                        var velocity = mine.getDeltaMovement();
                        return server.addFreshEntity(mine) && !mine.isRemoved() && mine.level() == server
                                && valid(owner, server, stack, slot) && mine.getOwner() == owner
                                && at.equals(mine.position()) && velocity.equals(mine.getDeltaMovement())
                                && new MineGloveCast(at, velocity).equals(MineGloveCast.resolve(owner, gold));
                    }

                    @Override public void discard(MineGloveMine mine) { mine.discard(); }
                }, mine -> {
                    owner.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
                    mine.commit(server, owner);
                });
    }

    @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int ticksLeft) {
        if (user instanceof ServerPlayer owner) windups.remove(owner);
    }

    private boolean valid(ServerPlayer player, Level level, ItemStack stack, int slot) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.hasDisconnected()
                && level instanceof ServerLevel && player.level() == level && player.getInventory().selected == slot
                && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && stack.is(this) && player.getUseItem() == stack && player.getMainHandItem() == stack
                && !player.getCooldowns().isOnCooldown(this);
    }

    public boolean hasAmmo(Player player) {
        return player.getAbilities().instabuild || Rac1AmmoPolicy.count(player.getInventory(), ammo.get()) != 0;
    }

    static FireService.AmmoReservation reserve(Player player, Item ammo) {
        if (player.getAbilities().instabuild) return new FireService.AmmoReservation() {
            @Override public void commit() {}
            @Override public void refund() {}
        };
        var inventory = player.getInventory();
        int slot = Inventory.SLOT_OFFHAND;
        if (!inventory.getItem(slot).is(ammo)) {
            for (slot = 0; slot < inventory.items.size(); slot++) {
                if (inventory.items.get(slot).is(ammo)) break;
            }
            if (slot == inventory.items.size()) return null;
        }
        int source = slot;
        var round = inventory.getItem(source).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}

            @Override public void refund() {
                var current = inventory.getItem(source);
                if (current.isEmpty()) inventory.setItem(source, round);
                else if (ItemStack.isSameItemSameComponents(current, round)
                        && current.getCount() < current.getMaxStackSize()) current.grow(1);
                else inventory.placeItemBackInInventory(round);
                inventory.setChanged();
            }
        };
    }
}
