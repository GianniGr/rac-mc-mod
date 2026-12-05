package com.github.giannigr.racmc.gameplay.weapons.doom;

import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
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
import net.minecraft.world.phys.Vec3;

/** Main-hand native use, one paid cast after the Bomb Glove's six-tick wearable marker. */
public final class GloveOfDoomItem extends Item {
    private static final Map<ServerPlayer, Windup> PENDING = new IdentityHashMap<>();
    private static final FireService.AmmoReservation CREATIVE = new FireService.AmmoReservation() {
        @Override public void commit() {}
        @Override public void refund() {}
    };

    private final Supplier<? extends Item> ammo;
    private final Supplier<? extends EntityType<DoomCanister>> canister;
    private final Supplier<? extends EntityType<DoomBot>> bot;

    public GloveOfDoomItem(Properties properties, Supplier<? extends Item> ammo,
                           Supplier<? extends EntityType<DoomCanister>> canister,
                           Supplier<? extends EntityType<DoomBot>> bot) {
        super(properties);
        this.ammo = ammo;
        this.canister = canister;
        this.bot = bot;
    }

    private record Windup(ServerLevel level, ItemStack stack, int slot) {
        boolean valid(ServerPlayer player) {
            return DoomRules.active(player, level) && player.getInventory().selected == slot
                    && player.getMainHandItem() == stack && player.getUseItem() == stack && player.isUsingItem()
                    && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                    && !player.getCooldowns().isOnCooldown(stack.getItem());
        }
    }

    public boolean loaded(Player player) {
        return player.getAbilities().instabuild || Rac1AmmoPolicy.count(player.getInventory(), ammo.get()) > 0;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer server) {
            if (!DoomRules.active(server, server.serverLevel()) || server.isUsingItem()
                    || server.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            Windup windup = new Windup(server.serverLevel(), stack, server.getInventory().selected);
            player.startUsingItem(hand);
            if (!windup.valid(server)) return InteractionResultHolder.fail(stack);
            PENDING.put(server, windup);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return DoomRules.USE_DURATION; }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (!(user instanceof ServerPlayer owner) || DoomRules.USE_DURATION - remaining < DoomRules.WINDUP - 1) return;
        var windup = PENDING.remove(owner);
        if (windup == null || windup.stack() != stack || !windup.valid(owner)) return;
        if (!loaded(owner)) {
            owner.getCooldowns().addCooldown(this, DoomRules.COOLDOWN);
            DoomCue.send(owner, DoomCue.Kind.DRY, owner.position());
            return;
        }
        fire(owner, windup);
    }

    private void fire(ServerPlayer owner, Windup windup) {
        var level = windup.level();
        boolean gold = Rac1GoldWeaponVariants.isGoldForUse(owner, Rac1GoldWeapon.GLOVE_OF_DOOM, windup.stack());
        FireService.fire(() -> windup.valid(owner) ? reserve(owner) : null,
                new FireService.ProjectileFactory<DoomCanister>() {
                    @Override public DoomCanister prepare() {
                        var palm = DoomRules.palm(owner.position(), owner.getEyeHeight(), owner.getYRot(), owner.getMainArm());
                        var root = DoomRules.palmRoot(owner.position(), owner.getEyeHeight());
                        var capsule = new DoomCanister(canister.get(), level);
                        if (!capsule.release(owner, root, palm, DoomRules.launch(owner.getYRot(), owner.getXRot()), bot,
                                gold)) {
                            capsule.discard();
                            return null;
                        }
                        return capsule;
                    }

                    @Override public boolean admit(DoomCanister capsule) {
                        Vec3 position = capsule.position(), velocity = capsule.getDeltaMovement();
                        return DoomDeployments.reserve(level, owner, capsule)
                                && level.addFreshEntity(capsule) && !capsule.isRemoved() && windup.valid(owner)
                                && owner == DoomDeployments.owner(level, capsule)
                                && position.equals(capsule.position()) && velocity.equals(capsule.getDeltaMovement())
                                && DoomRules.loaded(level, capsule.getBoundingBox()) && level.noCollision(capsule);
                    }

                    @Override public void discard(DoomCanister capsule) {
                        DoomDeployments.release(capsule);
                        capsule.discard();
                    }
                }, capsule -> {
                    capsule.committed(owner);
                    owner.getCooldowns().addCooldown(this, DoomRules.COOLDOWN);
                    DoomCue.send(owner, DoomCue.Kind.RELEASE, capsule.position(), capsule.isGold());
                });
    }

    private FireService.AmmoReservation reserve(Player player) {
        if (player.getAbilities().instabuild) return CREATIVE;
        var inventory = player.getInventory();
        var expected = ammo.get();
        int slot = Inventory.SLOT_OFFHAND;
        if (!player.getOffhandItem().is(expected)) {
            for (slot = 0; slot < inventory.items.size(); slot++) {
                if (inventory.items.get(slot).is(expected)) break;
            }
            if (slot == inventory.items.size()) return null;
        }
        int origin = slot;
        ItemStack round = inventory.getItem(origin).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}

            @Override public void refund() {
                var existing = inventory.getItem(origin);
                if (existing.isEmpty()) inventory.setItem(origin, round);
                else if (ItemStack.isSameItemSameComponents(existing, round) && existing.getCount() < existing.getMaxStackSize())
                    existing.grow(1);
                else inventory.placeItemBackInInventory(round);
                inventory.setChanged();
            }
        };
    }

    @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int ticksLeft) {
        if (user instanceof ServerPlayer player) cancel(player);
    }

    static void cancel(ServerPlayer player) { PENDING.remove(player); }
    static void clearWindups() { PENDING.clear(); }

    static void checkWindup(ServerPlayer player) {
        Windup pending = PENDING.get(player);
        if (pending != null && !pending.valid(player)) cancel(player);
    }
}
