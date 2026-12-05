package com.github.giannigr.racmc.gameplay.weapons.decoy;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** One server-validated wearable cast per native main-hand use. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class DecoyGloveItem extends Item {
    private static final Map<ServerPlayer, Windup> PENDING = new IdentityHashMap<>();

    private record Windup(DecoyGloveItem item, ServerLevel world, ItemStack stack, int slot) {
        boolean valid(ServerPlayer player) {
            return item.eligible(player, stack) && player.level() == world && player.getInventory().selected == slot
                    && player.isUsingItem() && player.getUseItem() == stack
                    && player.getUsedItemHand() == InteractionHand.MAIN_HAND;
        }
    }

    private static final FireService.AmmoReservation CREATIVE = new FireService.AmmoReservation() {
        @Override public void commit() {}
        @Override public void refund() {}
    };

    private final Supplier<? extends Item> ammo;
    private final Supplier<EntityType<Rac1Decoy>> decoyType;

    public DecoyGloveItem(Properties properties, Supplier<? extends Item> ammo,
                          Supplier<EntityType<Rac1Decoy>> decoyType) {
        super(properties);
        this.ammo = ammo;
        this.decoyType = decoyType;
    }

    public boolean loaded(Player player) {
        return player.getAbilities().instabuild || Rac1AmmoPolicy.count(player.getInventory(), ammo.get()) > 0;
    }

    /** Display-only first-contact prediction. The server independently tests the swept native entity. */
    public static BlockHitResult preview(Player player) {
        var level = player.level();
        var point = BombGlovePose.palm(player);
        var velocity = DecoyRules.launch(player.getYRot(), player.getXRot());
        var root = BombGlovePose.palmRoot(player);
        if (!level.hasChunkAt(BlockPos.containing(root)) || !level.hasChunkAt(BlockPos.containing(point))) return null;
        var release = level.clip(new ClipContext(root, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (release.getType() != HitResult.Type.MISS) return null;
        for (int tick = 0; tick < DecoyRules.FLIGHT_LIMIT; tick++) {
            velocity = velocity.add(0, -DecoyRules.GRAVITY, 0);
            var next = point.add(velocity);
            var block = BlockPos.containing(next);
            if (level.isOutsideBuildHeight(block) || !level.hasChunkAt(block)) return null;
            var hit = level.clip(new ClipContext(point, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
            if (hit.getType() != HitResult.Type.MISS) {
                return level.getFluidState(hit.getBlockPos()).isEmpty() ? hit : null;
            }
            point = next;
        }
        return null;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer serverPlayer) {
            if (!eligible(serverPlayer, stack) || player.isUsingItem()) return InteractionResultHolder.fail(stack);
            var windup = new Windup(this, serverPlayer.serverLevel(), stack, player.getInventory().selected);
            player.startUsingItem(hand);
            if (!windup.valid(serverPlayer)) return InteractionResultHolder.fail(stack);
            if (loaded(player)) {
                PENDING.put(serverPlayer, windup);
            } else {
                player.getCooldowns().addCooldown(this, DecoyRules.CAST_LOCK);
                DecoySignal.dry(serverPlayer);
            }
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) {
        return BombGlovePose.USE_DURATION;
    }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (!(user instanceof ServerPlayer player)) return;
        var windup = PENDING.get(player);
        if (windup == null) return;
        if (stack != windup.stack() || !windup.valid(player)) {
            PENDING.remove(player);
            return;
        }
        if (BombGlovePose.USE_DURATION - remaining < BombGlovePose.WINDUP_TICKS - 1) return;
        PENDING.remove(player); // consume this press before callbacks can reenter admission
        var world = windup.world();
        var palm = BombGlovePose.palm(player);
        var root = BombGlovePose.palmRoot(player);
        var launch = DecoyRules.launch(player.getYRot(), player.getXRot());
        boolean gold = Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.DECOY_GLOVE, stack);
        FireService.fire(() -> windup.valid(player) ? reserve(player) : null,
                new FireService.ProjectileFactory<Rac1Decoy>() {
            @Override public Rac1Decoy prepare() {
                var decoy = new Rac1Decoy(decoyType.get(), world);
                decoy.release(player, palm, launch, gold);
                if (!decoy.withinLoadedWorld(world, decoy.getBoundingBox()
                        .minmax(decoy.getBoundingBox().move(root.subtract(palm))))) return null;
                decoy.probeRelease(player);
                return decoy;
            }

            @Override public boolean admit(Rac1Decoy decoy) {
                var at = decoy.position();
                var velocity = decoy.getDeltaMovement();
                return world.addFreshEntity(decoy) && decoy.isAlive() && windup.valid(player)
                        && palm.equals(BombGlovePose.palm(player)) && root.equals(BombGlovePose.palmRoot(player))
                        && launch.equals(DecoyRules.launch(player.getYRot(), player.getXRot()))
                        && at.equals(decoy.position()) && velocity.equals(decoy.getDeltaMovement());
            }

            @Override public void discard(Rac1Decoy decoy) { decoy.discard(); }
        }, decoy -> {
            player.getCooldowns().addCooldown(this, DecoyRules.CAST_LOCK);
            decoy.commit(world);
        });
    }

    private boolean eligible(ServerPlayer player, ItemStack stack) {
        return stack.is(this) && stack == player.getMainHandItem() && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isPassenger() && !player.hasDisconnected()
                && !player.getCooldowns().isOnCooldown(this)
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    @Override public void onStopUsing(ItemStack stack, LivingEntity user, int remaining) {
        if (user instanceof ServerPlayer player) PENDING.remove(player);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var windup = PENDING.get(player);
        if (windup != null && !windup.valid(player)) PENDING.remove(player);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PENDING.remove(player);
    }

    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PENDING.remove(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) PENDING.remove(player);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { PENDING.clear(); }

    private FireService.AmmoReservation reserve(Player player) {
        if (player.getAbilities().instabuild) return CREATIVE;
        var inventory = player.getInventory();
        var round = ammo.get();
        int source = Inventory.SLOT_OFFHAND;
        if (!player.getOffhandItem().is(round)) {
            for (source = 0; source < inventory.items.size(); source++) {
                if (inventory.items.get(source).is(round)) break;
            }
            if (source == inventory.items.size()) return null;
        }
        int slot = source;
        var paid = inventory.getItem(slot).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}
            @Override public void refund() {
                var current = inventory.getItem(slot);
                if (current.isEmpty()) inventory.setItem(slot, paid);
                else if (ItemStack.isSameItemSameComponents(current, paid)
                        && current.getCount() < current.getMaxStackSize()) current.grow(1);
                else inventory.placeItemBackInInventory(paid);
                inventory.setChanged();
            }
        };
    }
}
