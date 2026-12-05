package com.github.giannigr.racmc.gameplay.weapons.suckcannon;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork.Kind;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class SuckCannonUse {
    static final int EMPTY_READY = 6, LOADED_READY = 8, WINDUP = 4, MIN_PULL = 7, FLIGHT_KEY = 1;
    static final int SHOT_COOLDOWN = 9, EMPTY_COOLDOWN = 7;
    private static final int MAX_INCOMING_TICKS = 24;
    private static final double SWALLOW_DISTANCE = .85;
    private static final Map<ServerPlayer, Hand> HANDS = new IdentityHashMap<>();

    private enum Phase { ARMING, WINDUP, SUCTION, FIRING, SPAWNING, SPENT }

    private static final class Hand {
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final long equipped;
        long cooldown;
        long transition;
        long advanced = Long.MIN_VALUE;
        Phase phase;
        boolean loadedPress;
        boolean released;
        boolean goldSuction;
        Mob incoming;
        long expires;

        Hand(ServerPlayer player, long cooldown) {
            level = player.serverLevel();
            stack = player.getMainHandItem();
            slot = player.getInventory().selected;
            equipped = level.getGameTime();
            this.cooldown = cooldown;
        }

        boolean same(ServerPlayer player) {
            return level == player.level() && stack == player.getMainHandItem()
                    && slot == player.getInventory().selected;
        }
    }

    private SuckCannonUse() {}

    static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.hasDisconnected();
    }

    static void press(ServerPlayer player, SuckCannonItem cannon, ItemStack stack) {
        if (!eligible(player) || stack != player.getMainHandItem() || player.isUsingItem()) return;
        Hand hand = observe(player);
        if (hand.phase != null && hand.phase != Phase.SPENT) return;
        hand.loadedPress = !cannon.magazine(stack).isEmpty();
        hand.released = false;
        hand.phase = Phase.ARMING;
        player.startUsingItem(InteractionHand.MAIN_HAND);
    }

    static void hold(ServerPlayer player, SuckCannonItem cannon, ItemStack stack) {
        Hand hand = HANDS.get(player);
        if (hand == null || hand.stack != stack || !current(player, hand) || hand.released || hand.phase == null
                || !player.isUsingItem() || player.getUseItem() != stack
                || player.getUsedItemHand() != InteractionHand.MAIN_HAND) return;
        advance(player, cannon, hand);
    }

    static void release(ServerPlayer player, ItemStack stack) {
        Hand hand = HANDS.get(player);
        if (hand == null || hand.stack != stack) return;
        hand.released = true;
        if (hand.phase != Phase.FIRING && hand.phase != Phase.SUCTION && hand.phase != Phase.SPAWNING) stop(player, hand);
    }

    private static void advance(ServerPlayer player, SuckCannonItem cannon, Hand hand) {
        long now = hand.level.getGameTime();
        if (hand.advanced == now) return;
        hand.advanced = now;
        switch (hand.phase) {
            case ARMING -> {
                if (now < hand.cooldown || now - hand.equipped < (hand.loadedPress ? LOADED_READY : EMPTY_READY)) return;
                var mouth = SuckCannonAim.mouth(player);
                if (mouth == null) {
                    stop(player, hand);
                } else if (hand.loadedPress) {
                    hand.phase = Phase.FIRING;
                    hand.transition = now + FLIGHT_KEY;
                } else {
                    hand.goldSuction = Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.SUCK_CANNON, hand.stack);
                    hand.phase = Phase.WINDUP;
                    hand.transition = now + WINDUP;
                    SuckCannonNetwork.send(player, Kind.WINDUP, mouth.point(), mouth.point(), hand.goldSuction);
                }
            }
            case WINDUP -> {
                if (now >= hand.transition) {
                    hand.phase = Phase.SUCTION;
                    hand.transition = now + MIN_PULL;
                    suck(player, cannon, hand, now);
                }
            }
            case SUCTION -> suck(player, cannon, hand, now);
            case FIRING -> {
                if (now >= hand.transition) fire(player, cannon, hand, now);
            }
            case SPAWNING, SPENT -> { }
        }
    }

    private static void suck(ServerPlayer player, SuckCannonItem cannon, Hand hand, long now) {
        var magazine = cannon.magazine(hand.stack);
        var mouth = SuckCannonAim.mouth(player);
        if (mouth == null || !magazine.canCapture(hand.goldSuction) || hand.released && now >= hand.transition) {
            stop(player, hand);
            return;
        }
        Mob target = hand.incoming;
        if (target != null && (now >= hand.expires || !SuckCannonAim.captureCandidate(player, mouth, target, false))) {
            hand.incoming = null;
            target = null;
        }
        if (target == null && !hand.released) {
            target = SuckCannonAim.choose(player, mouth, mob -> HANDS.values().stream().noneMatch(h -> h.incoming == mob));
            hand.incoming = target;
            hand.expires = now + MAX_INCOMING_TICKS;
            if (target != null && !permits(player, hand, mouth, target, true)) {
                hand.incoming = null;
                target = null;
            }
        }
        if (!current(player, hand) || hand.phase != Phase.SUCTION) return;
        SuckCannonNetwork.send(player, Kind.SUCTION, mouth.point(), mouth.end(), hand.goldSuction);
        if (target == null) return;

        Vec3 toward = mouth.point().subtract(SuckCannonAim.center(target));
        if (toward.lengthSqr() > SWALLOW_DISTANCE * SWALLOW_DISTANCE) {
            // A protected target must never receive sustained motion after the acquisition gate.
            if (!permits(player, hand, mouth, target, false)) {
                hand.incoming = null;
                return;
            }
            Vec3 motion = toward.scale(Math.min(.65, 1.15 / toward.length()));
            target.setDeltaMovement(motion);
            target.hurtMarked = true;
            return;
        }
        hand.incoming = null;
        if (!permits(player, hand, mouth, target, false) || cannon.magazine(hand.stack) != magazine) return;
        var creature = SuckCannonMagazine.Creature.snapshot(target).orElseThrow();
        // Remove the one live creature before publishing its token. A reentrant remove listener
        // cannot credit this target twice; it has already been marked removed by Entity.
        target.discard();
        if (!target.isRemoved() || !current(player, hand) || cannon.magazine(hand.stack) != magazine) return;
        var captured = magazine.capture(creature, hand.goldSuction);
        cannon.magazine(hand.stack, captured);
        player.getInventory().setChanged();
        SuckCannonNetwork.send(player, Kind.SWALLOW, mouth.point(), mouth.point(), hand.goldSuction);
        if (!captured.canCapture(hand.goldSuction)) stop(player, hand);
    }

    private static boolean permits(ServerPlayer player, Hand hand, SuckCannonAim.Mouth mouth, Mob target,
                                   boolean acquire) {
        var source = player.damageSources().playerAttack(player);
        var admission = new DamageContainer(source, 1);
        // The same cancellable attack and incoming-damage checks as native combat, without
        // applying artificial damage/knockback, loot, or ordinary death side effects.
        return !target.isInvulnerableTo(source) && CommonHooks.onPlayerAttackTarget(player, target)
                && current(player, hand) && hand.phase == Phase.SUCTION
                && !CommonHooks.onEntityIncomingDamage(target, admission) && admission.getNewDamage() > 0
                && current(player, hand) && hand.phase == Phase.SUCTION
                && SuckCannonAim.captureCandidate(player, mouth, target, acquire);
    }

    private static void fire(ServerPlayer player, SuckCannonItem cannon, Hand hand, long now) {
        hand.phase = Phase.SPAWNING; // Seal the press across the admission callback.
        try {
            launch(player, cannon, hand, now);
        } finally {
            if (hand.phase == Phase.SPAWNING) hand.phase = Phase.SPENT;
        }
    }

    private static void launch(ServerPlayer player, SuckCannonItem cannon, Hand hand, long now) {
        var mouth = SuckCannonAim.mouth(player);
        var magazine = cannon.magazine(hand.stack);
        if (mouth == null || magazine.isEmpty()) return;
        var shot = cannon.newShot(hand.level);
        if (shot == null) return;
        boolean gold = Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.SUCK_CANNON, hand.stack);
        shot.prepare(player, mouth, SuckCannonAim.homingTarget(player, mouth), gold);
        var velocity = shot.getDeltaMovement();
        // Add an inert projectile first. A veto or an intervening inventory mutation does not consume ammunition.
        if (!hand.level.addFreshEntity(shot) || shot.isRemoved()) return;
        if (!current(player, hand) || cannon.magazine(hand.stack) != magazine || shot.getOwner() != player
                || !mouth.point().equals(shot.position()) || !velocity.equals(shot.getDeltaMovement())
                || !mouth.equals(SuckCannonAim.mouth(player))) {
            shot.discard();
            return;
        }
        var remaining = magazine.spendFirst();
        cannon.magazine(hand.stack, remaining);
        player.getInventory().setChanged();
        hand.cooldown = now + (remaining.isEmpty() ? EMPTY_COOLDOWN : SHOT_COOLDOWN);
        shot.arm(magazine.creatures().getFirst());
        SuckCannonNetwork.send(player, Kind.SHOT, mouth.point(), mouth.point().add(mouth.forward()), gold);
    }

    private static boolean current(ServerPlayer player, Hand hand) {
        return HANDS.get(player) == hand && eligible(player) && hand.same(player);
    }

    private static void stop(ServerPlayer player, Hand hand) {
        var previous = hand.phase;
        hand.phase = Phase.SPENT;
        hand.incoming = null;
        if ((previous == Phase.WINDUP || previous == Phase.SUCTION) && player.level() == hand.level) {
            SuckCannonNetwork.send(player, Kind.STOP, player.position(), player.position(), hand.goldSuction);
        }
    }

    private static Hand observe(ServerPlayer player) {
        Hand previous = HANDS.get(player);
        if (previous != null && previous.same(player)) return previous;
        boolean sameWorld = previous != null && previous.level == player.level();
        Hand hand = new Hand(player, sameWorld ? previous.cooldown : 0);
        HANDS.put(player, hand);
        if (previous != null) stop(player, previous);
        if (sameWorld && hand.stack.getItem() instanceof SuckCannonItem
                && !(previous.stack.getItem() instanceof SuckCannonItem)) {
            SuckCannonNetwork.send(player, Kind.DRAW, player.position());
        }
        return hand;
    }

    private static void forget(ServerPlayer player) {
        Hand old = HANDS.remove(player);
        if (old != null) stop(player, old);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!eligible(player)) {
            forget(player);
            return;
        }
        var hand = observe(player);
        if (hand.phase == null || hand.phase == Phase.SPENT || !(hand.stack.getItem() instanceof SuckCannonItem cannon)) return;
        if (!player.isUsingItem() || player.getUseItem() != hand.stack || player.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            if (!hand.released) {
                stop(player, hand);
            } else if (hand.phase == Phase.FIRING || hand.phase == Phase.SUCTION) {
                advance(player, cannon, hand);
            }
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        HANDS.keySet().removeIf(player -> player.serverLevel().getServer() == event.getServer());
    }
}
