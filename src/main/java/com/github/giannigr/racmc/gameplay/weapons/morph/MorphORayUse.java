package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayAction.Kind.*;

/** One server-owned charge per pull and per target. A missed contact never advances the meter. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
final class MorphORayUse {
    private static final int DRAW_TICKS = 12; // Original draw key time 6 at ten keys per second.
    private static final int CRATE_CONTACT_TICKS = 3; // Minecraft adaptation; crate contact never uses morph damage.
    private static final Map<ServerPlayer, Pull> PULLS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Equipped> EQUIPPED = new IdentityHashMap<>();
    private static final Set<ServerPlayer> STARTING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static long nextSerial;

    private record Equipped(ServerLevel level, boolean held, long readyAt) {}

    private static final class Pull {
        final long serial = ++nextSerial;
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final boolean gold;
        long lastSample = Long.MIN_VALUE;
        long retryAfter;
        boolean visible;
        Mob target;
        int ticks;
        int needed;
        RangedCrateHits.Contact crate;
        int crateTicks;

        Pull(ServerPlayer owner, ItemStack stack) {
            this.level = owner.serverLevel();
            this.stack = stack;
            this.slot = owner.getInventory().selected;
            gold = Rac1GoldWeaponVariants.isGoldForUse(owner, Rac1GoldWeapon.MORPH_O_RAY, stack);
        }

        boolean current(ServerPlayer owner) {
            return PULLS.get(owner) == this && eligible(owner) && level == owner.level()
                    && slot == owner.getInventory().selected && !stack.isEmpty() && stack == owner.getMainHandItem()
                    && owner.isUsingItem() && owner.getUseItem() == stack
                    && owner.getUsedItemHand() == InteractionHand.MAIN_HAND;
        }

        void target(Mob candidate) {
            if (target == candidate) return;
            target = candidate;
            ticks = 0;
            needed = candidate == null ? 0 : MorphORayConversion.contactTicks(candidate, gold);
        }

        boolean touchCrate(RangedCrateHits.Contact candidate) {
            if (crate == null || !crate.sameTarget(candidate)) crateTicks = 0;
            crate = candidate;
            return candidate != null && crateTicks < CRATE_CONTACT_TICKS && ++crateTicks == CRATE_CONTACT_TICKS;
        }
    }

    private MorphORayUse() {}

    static boolean begin(ServerPlayer owner, ItemStack stack) {
        if (!eligible(owner) || owner.isUsingItem() || stack != owner.getMainHandItem()
                || !(stack.getItem() instanceof MorphORayItem) || owner.getCooldowns().isOnCooldown(stack.getItem())) {
            return false;
        }
        if (!STARTING.add(owner)) return false;
        release(owner);
        var pull = new Pull(owner, stack);
        PULLS.put(owner, pull);
        try {
            owner.startUsingItem(InteractionHand.MAIN_HAND);
            if (pull.current(owner)) {
                observeEquipped(owner);
                advance(owner, stack);
                return true;
            }
            PULLS.remove(owner, pull);
            return false;
        } finally {
            STARTING.remove(owner);
        }
    }

    static void advance(ServerPlayer owner, ItemStack stack) {
        var pull = PULLS.get(owner);
        if (pull == null) return;
        if (pull.stack != stack || !pull.current(owner)) {
            release(owner);
            return;
        }
        long now = pull.level.getGameTime();
        if (now == pull.lastSample) return;
        if (pull.lastSample != Long.MIN_VALUE && now != pull.lastSample + 1) {
            pull.target(null);
            pull.touchCrate(null);
        }
        pull.lastSample = now;
        if (now < observeEquipped(owner).readyAt()) return;
        var contact = MorphORayAim.resolve(owner, pull.target);
        if (contact == null || (contact.target() == null && contact.start().distanceToSqr(contact.end()) < .0001)) {
            pull.target(null);
            pull.touchCrate(null);
            stopBeam(owner, pull);
            return;
        }
        var target = contact.target();
        pull.target(target);
        if (pull.touchCrate(contact.crate())) {
            var selected = contact;
            selected.crate().commit(owner, RangedCrateHits.Fuse.SHORT, () -> {
                if (!pull.current(owner) || pull.level.getGameTime() != now) return false;
                var recheck = MorphORayAim.resolve(owner, null);
                return recheck != null && selected.crate().sameTarget(recheck.crate())
                        && selected.start().equals(recheck.start()) && selected.end().equals(recheck.end());
            });
            if (!pull.current(owner)) return;
            contact = MorphORayAim.resolve(owner, null);
            if (contact == null || contact.start().distanceToSqr(contact.end()) < .0001) {
                stopBeam(owner, pull);
                return;
            }
        }
        int charge = 0;
        if (target != null && now >= pull.retryAfter) {
            pull.ticks++;
            charge = 100 * pull.ticks / pull.needed;
            if (pull.ticks >= pull.needed) {
                boolean converted = MorphORayConversion.replace(owner, target, pull.gold, () -> {
                    if (!pull.current(owner)) return false;
                    var recheck = MorphORayAim.resolve(owner, target);
                    return recheck != null && recheck.target() == target;
                });
                if (!pull.current(owner)) return;
                if (converted) {
                    // Bound the cue position to the same contact segment; the chicken itself is native-tracked.
                    MorphORayAction.send(owner, pull.serial, CONVERTED, contact.start(), contact.end(), 0, pull.gold);
                } else {
                    pull.retryAfter = now + 10;
                    charge = 0;
                }
                pull.target(null);
                // Never send a stale line if a protection callback moved or removed the contact.
                contact = MorphORayAim.resolve(owner, null);
                if (contact == null || contact.start().distanceToSqr(contact.end()) < .0001) {
                    stopBeam(owner, pull);
                    return;
                }
            }
        }
        pull.visible = true;
        MorphORayAction.send(owner, pull.serial, BEAM, contact.start(), contact.end(), charge, pull.gold);
    }

    private static boolean eligible(ServerPlayer owner) {
        return owner.serverLevel().getServer().isSameThread() && owner.isAlive()
                && !owner.isRemoved() && !owner.hasDisconnected() && !owner.isSpectator();
    }

    private static void stopBeam(ServerPlayer owner, Pull pull) {
        if (!pull.visible) return;
        pull.visible = false;
        if (owner.level() == pull.level && !owner.hasDisconnected()) {
            MorphORayAction.send(owner, pull.serial, STOP, Vec3.ZERO, Vec3.ZERO, 0, pull.gold);
        }
    }

    static void release(ServerPlayer owner) {
        var pull = PULLS.remove(owner);
        if (pull != null) stopBeam(owner, pull);
    }

    private static Equipped observeEquipped(ServerPlayer owner) {
        var old = EQUIPPED.get(owner);
        var level = owner.serverLevel();
        boolean held = owner.getMainHandItem().getItem() instanceof MorphORayItem;
        if (old != null && old.level() == level && old.held() == held) return old;
        long ready = level.getGameTime();
        if (held && old != null && old.level() == level) ready += DRAW_TICKS;
        var equipped = new Equipped(level, held, ready);
        EQUIPPED.put(owner, equipped);
        return equipped;
    }

    private static void forget(ServerPlayer owner) {
        release(owner);
        EQUIPPED.remove(owner);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        if (!eligible(owner)) {
            forget(owner);
            return;
        }
        observeEquipped(owner);
        var pull = PULLS.get(owner);
        if (pull != null && (!pull.current(owner) || pull.lastSample != pull.level.getGameTime())) release(owner);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) forget(owner);
    }

    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) forget(owner);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer owner) forget(owner);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        PULLS.keySet().removeIf(owner -> owner.serverLevel().getServer() == event.getServer());
        EQUIPPED.keySet().removeIf(owner -> owner.serverLevel().getServer() == event.getServer());
    }
}
