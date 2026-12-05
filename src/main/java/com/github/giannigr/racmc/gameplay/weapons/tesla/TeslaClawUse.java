package com.github.giannigr.racmc.gameplay.weapons.tesla;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.TeslaClawItem;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Server-thread held use. Payment and contact never depend on presentation availability. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class TeslaClawUse {
    static final float CONTACT_HP = 2.0f * 5.0f * 1.5f;
    private static final Map<ServerPlayer, Equipped> PLAYERS = new IdentityHashMap<>();

    private static final class Equipped {
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final TeslaClawClock clock;
        long drawStart = Long.MAX_VALUE;
        boolean drawFirstPlayed;
        boolean pulling;
        boolean active;
        boolean gold;
        LivingEntity target;

        Equipped(ServerPlayer player, ItemStack stack, TeslaClawClock previousClock) {
            level = player.serverLevel();
            this.stack = stack;
            slot = player.getInventory().selected;
            clock = previousClock == null ? new TeslaClawClock(level.getGameTime()) : previousClock;
            clock.equip(level.getGameTime());
        }

        boolean same(ServerPlayer player, ItemStack current) {
            return level == player.level() && stack == current && slot == player.getInventory().selected;
        }

        boolean using(ServerPlayer player) {
            return eligible(player) && pulling && same(player, player.getMainHandItem())
                    && player.isUsingItem() && player.getUseItem() == stack
                    && player.getUsedItemHand() == InteractionHand.MAIN_HAND;
        }
    }

    private TeslaClawUse() {}

    public static boolean begin(ServerPlayer player, ItemStack stack, Item ammo) {
        if (!eligible(player) || player.isUsingItem() || stack != player.getMainHandItem()
                || !(stack.getItem() instanceof TeslaClawItem) || player.getCooldowns().isOnCooldown(stack.getItem())) {
            return false;
        }
        Equipped current = observe(player);
        if (current == null || !current.same(player, stack)) return false;
        player.startUsingItem(InteractionHand.MAIN_HAND);
        current.pulling = true;
        if (!current.using(player)) {
            current.pulling = false;
            return false;
        }
        if (!current.clock.ready(current.level.getGameTime()) || !hasAmmo(player, ammo)) {
            TeslaClawNetwork.ownerCue(player, TeslaClawNetwork.Kind.DRY);
        }
        return true;
    }

    public static void advance(ServerPlayer player, ItemStack stack, Item ammo) {
        Equipped current = PLAYERS.get(player);
        if (current == null || !current.pulling) return;
        if (current.stack != stack || !current.using(player)) {
            release(player);
            return;
        }
        if (!hasAmmo(player, ammo)) {
            stopBeam(player, current);
            return;
        }
        if (!current.clock.update(current.level.getGameTime())) return;

        // A live beam keeps the admitted variant until that effect stops.
        if (!current.active)
            current.gold = Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.TESLA_CLAW, stack);
        boolean paidWake = current.clock.step(current.gold) >= 0;
        if (paidWake) spend(player, ammo);
        var contact = TeslaClawAim.resolve(player, current.target, current.clock.reach());
        if (contact == null) {
            stopBeam(player, current);
            return;
        }
        LivingEntity target = contact.target();
        var chain = current.gold ? TeslaClawAim.chain(player, contact) : null;
        boolean acquired = target != null && target != current.target;
        current.target = target;
        float damage = current.gold ? CONTACT_HP * 1.5f : CONTACT_HP;
        if (target != null && current.clock.targetReady() && TeslaClawAim.targetable(player, target)) {
            // Guard before the native damage event, including when a receiver refuses the hit.
            current.clock.guardTarget();
            target.hurt(player.damageSources().playerAttack(player), damage);
        } else if (paidWake && contact.blocked()) {
            var crate = contact.block() != null ? RangedCrateHits.capture(current.level, contact.block())
                    : RangedCrateHits.capture(current.level, contact.carrier());
            if (crate != null) {
                crate.commit(player, RangedCrateHits.Fuse.SHORT, () -> current.using(player)
                        && PLAYERS.get(player) == current
                        && contact.equals(TeslaClawAim.resolve(player, current.target, current.clock.reach())));
            }
        }
        if (!current.using(player) || PLAYERS.get(player) != current) {
            stopBeam(player, current);
            return;
        }
        Vec3 chainedEnd = null;
        if (chain != null && contact.equals(TeslaClawAim.resolve(player, target, current.clock.reach()))
                && TeslaClawAim.currentChain(player, contact, chain)) {
            if (current.clock.chainReady()) {
                current.clock.guardChain();
                chain.target().hurt(player.damageSources().playerAttack(player), damage);
            }
            if (!current.using(player) || PLAYERS.get(player) != current) {
                stopBeam(player, current);
                return;
            }
            if (TeslaClawAim.currentChain(player, contact, chain)) chainedEnd = chain.point();
        }

        current.active = true;
        TeslaClawNetwork.broadcast(player, acquired ? TeslaClawNetwork.Kind.LOCK : TeslaClawNetwork.Kind.BEAM,
                contact.from(), contact.end(), current.gold, chainedEnd);
    }

    private static boolean hasAmmo(ServerPlayer player, Item ammo) {
        return player.getAbilities().instabuild || Rac1AmmoPolicy.count(player.getInventory(), ammo) > 0;
    }

    private static void spend(ServerPlayer player, Item ammo) {
        if (player.getAbilities().instabuild) return;
        ItemStack payment = player.getOffhandItem();
        if (!payment.is(ammo)) {
            payment = player.getInventory().items.stream().filter(stack -> stack.is(ammo)).findFirst().orElseThrow();
        }
        payment.shrink(1);
        player.getInventory().setChanged();
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.hasDisconnected() && !player.isSpectator();
    }

    private static Equipped observe(ServerPlayer player) {
        Equipped previous = PLAYERS.get(player);
        ItemStack held = player.getMainHandItem();
        if (previous != null && previous.same(player, held)) return previous;
        boolean tesla = held.getItem() instanceof TeslaClawItem;
        boolean sameWorld = previous != null && previous.level == player.level();
        boolean wasTesla = sameWorld && previous.stack.getItem() instanceof TeslaClawItem;
        if (sameWorld && !tesla && !wasTesla) return previous;
        if (previous != null) stopBeam(player, previous);

        Equipped current = new Equipped(player, held, sameWorld ? previous.clock : null);
        PLAYERS.put(player, current);
        if (sameWorld && tesla && !wasTesla) {
            TeslaClawNetwork.ownerCue(player, TeslaClawNetwork.Kind.DRAW_START);
            current.drawStart = current.level.getGameTime();
        }
        return current;
    }

    public static void release(ServerPlayer player) {
        var current = PLAYERS.get(player);
        if (current == null) return;
        current.pulling = false;
        stopBeam(player, current);
    }

    private static void stopBeam(ServerPlayer player, Equipped current) {
        current.target = null;
        current.clock.resetBeam();
        if (!current.active) return;
        current.active = false;
        if (current.level == player.level()) {
            TeslaClawNetwork.broadcast(player, TeslaClawNetwork.Kind.STOP, Vec3.ZERO, Vec3.ZERO);
        }
    }

    private static void forget(ServerPlayer player) {
        Equipped current = PLAYERS.remove(player);
        if (current != null) stopBeam(player, current);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!eligible(player)) {
            forget(player);
            return;
        }
        var current = observe(player);
        if (current.pulling && !current.using(player)) release(player);
        long drawAge = current.level.getGameTime() - current.drawStart;
        if (!current.drawFirstPlayed && drawAge >= TeslaClawClock.DRAW_FIRST_SOUND_TICKS) {
            current.drawFirstPlayed = true;
            TeslaClawNetwork.ownerCue(player, TeslaClawNetwork.Kind.DRAW_FIRST_SOUND);
        }
        if (drawAge >= TeslaClawClock.DRAW_FINISH_TICKS) {
            current.drawStart = Long.MAX_VALUE;
            TeslaClawNetwork.ownerCue(player, TeslaClawNetwork.Kind.DRAW_FINISH);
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
        PLAYERS.keySet().removeIf(player -> player.serverLevel().getServer() == event.getServer());
    }
}
