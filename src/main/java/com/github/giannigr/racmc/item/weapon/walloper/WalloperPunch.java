package com.github.giannigr.racmc.item.weapon.walloper;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WalloperPunch {
    public static final int RECOVERY_TICKS = 17;
    public static final int FIRST_CONTACT_TICK = 4;
    public static final int LAST_CONTACT_TICK = 7;
    static final float DAMAGE = 3 * 5 * 1.5F;
    private static final Map<ServerPlayer, Punch> ACTIVE = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Boolean> EQUIPPED = new IdentityHashMap<>();

    private static final class Punch {
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final int started;
        final Vec3 aim;
        final Set<UUID> entities = new HashSet<>();
        final Set<BlockPos> blocks = new HashSet<>();
        boolean heardImpact;
        boolean lunged;
        boolean accepted;
        int bursts;

        Punch(ServerPlayer player, ItemStack stack) {
            level = player.serverLevel();
            this.stack = stack;
            slot = player.getInventory().selected;
            started = level.getServer().getTickCount();
            aim = player.getLookAngle();
        }

        boolean current(ServerPlayer player) {
            return ACTIVE.get(player) == this && eligible(player) && player.level() == level
                    && player.getInventory().selected == slot && player.getMainHandItem() == stack;
        }

        void impact(ServerPlayer player, Vec3 point, boolean living) {
            if (!current(player)) return;
            if (!heardImpact) {
                heardImpact = true;
                WalloperSignal.send(player, WalloperSignal.Kind.IMPACT, aim, point);
            }
            if (living && bursts < 8) {
                bursts++;
                WalloperSignal.send(player, WalloperSignal.Kind.SPARKLE, aim, point);
            }
        }
    }

    private WalloperPunch() {}

    static boolean begin(ServerPlayer player, ItemStack stack) {
        if (!eligible(player) || player.isUsingItem() || player.getMainHandItem() != stack
                || !(stack.getItem() instanceof WalloperItem) || !player.onGround()
                || player.getCooldowns().isOnCooldown(stack.getItem())) return false;
        var existing = ACTIVE.get(player);
        if (existing != null && existing.current(player)) return false;
        var punch = new Punch(player, stack);
        ACTIVE.put(player, punch);
        try {
            player.startUsingItem(InteractionHand.MAIN_HAND);
            if (!punch.current(player) || !player.isUsingItem() || player.getUseItem() != stack
                    || player.getUsedItemHand() != InteractionHand.MAIN_HAND
                    || player.getCooldowns().isOnCooldown(stack.getItem())) return false;
            punch.accepted = true;
        } finally {
            if (!punch.accepted) ACTIVE.remove(player, punch);
        }
        player.getCooldowns().addCooldown(stack.getItem(), RECOVERY_TICKS);
        WalloperSignal.send(player, WalloperSignal.Kind.PUNCH, punch.aim, player.position());
        return true;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.hasDisconnected()
                && !player.isPassenger() && !player.isSleeping() && !player.isFallFlying()
                && !player.getAbilities().flying && !player.isSwimming();
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean held = player.isAlive() && !player.isSpectator()
                && player.getMainHandItem().getItem() instanceof WalloperItem;
        var prior = EQUIPPED.put(player, held);
        if (held && Boolean.FALSE.equals(prior)) {
            WalloperSignal.send(player, WalloperSignal.Kind.DRAW, player.getLookAngle(), player.position());
        }
        var punch = ACTIVE.get(player);
        if (punch == null || !punch.accepted) return;
        int age = punch.level.getServer().getTickCount() - punch.started;
        if (!punch.current(player) || age >= RECOVERY_TICKS) {
            stop(player);
            return;
        }
        if (age < FIRST_CONTACT_TICK || age > LAST_CONTACT_TICK) return;
        var horizontal = new Vec3(punch.aim.x, 0, punch.aim.z);
        if (age <= 5 && player.onGround() && horizontal.lengthSqr() > .04) {
            var velocity = horizontal.normalize().scale(age == FIRST_CONTACT_TICK ? .35 : .65);
            if (WalloperContacts.canLunge(player, velocity)) {
                player.setDeltaMovement(velocity.x, player.getDeltaMovement().y, velocity.z);
                player.hurtMarked = true;
                punch.lunged = true;
            }
        } else if (age == 6 && punch.lunged) {
            var velocity = player.getDeltaMovement();
            var coast = new Vec3(velocity.x, 0, velocity.z);
            if (coast.dot(horizontal) > .18 && WalloperContacts.canLunge(player, coast.normalize().scale(.18))) {
                var brake = coast.normalize().scale(.18);
                player.setDeltaMovement(brake.x, velocity.y, brake.z);
                player.hurtMarked = true;
            }
        }
        WalloperContacts.deliver(player, punch.aim, punch.entities, punch.blocks,
                () -> punch.current(player), (point, living) -> punch.impact(player, point, living));
    }

    private static void stop(ServerPlayer player) {
        var punch = ACTIVE.remove(player);
        if (punch != null && player.level() == punch.level && !player.hasDisconnected()) {
            WalloperSignal.send(player, WalloperSignal.Kind.STOP, punch.aim, player.position());
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) forget(player);
    }

    private static void forget(ServerPlayer player) {
        ACTIVE.remove(player);
        EQUIPPED.remove(player);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        ACTIVE.clear();
        EQUIPPED.clear();
    }
}
