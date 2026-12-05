package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import java.util.IdentityHashMap;
import java.util.Map;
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
import org.jetbrains.annotations.Nullable;

/** Server-side main-hand equip, held intent and synchronous missile admission. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class DevastatorLauncher {
    private static final Map<ServerPlayer, Session> SESSIONS = new IdentityHashMap<>();

    private static final class Session {
        final DevastatorTiming timing = new DevastatorTiming();
        Equip equipped;
        Equip held;
    }

    private static final class Equip {
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final DevastatorActionEvent.EquipIdentity identity;
        long presentedAt = Long.MIN_VALUE;
        Vec3 lastPosition;

        Equip(ServerPlayer player, ItemStack stack) {
            level = player.serverLevel();
            this.stack = stack;
            slot = player.getInventory().selected;
            identity = new DevastatorActionEvent.EquipIdentity(player.getUUID(), UUID.randomUUID(), level.getGameTime());
            lastPosition = player.position();
        }

        boolean matches(ServerPlayer player) {
            return validOwner(player, level) && player.getInventory().selected == slot
                    && player.getMainHandItem() == stack && stack.is(RacMcItems.DEVASTATOR.get());
        }
    }

    private DevastatorLauncher() {}

    public static boolean begin(ServerPlayer player, ItemStack stack) {
        if (!validOwner(player, player.serverLevel()) || player.getMainHandItem() != stack
                || !stack.is(RacMcItems.DEVASTATOR.get())) return false;
        var session = SESSIONS.computeIfAbsent(player, ignored -> new Session());
        var equip = observe(player, session);
        if (equip == null || equip.stack != stack || player.getCooldowns().isOnCooldown(stack.getItem())) return false;
        if (player.isUsingItem()) return validUse(player, session, equip);

        player.startUsingItem(InteractionHand.MAIN_HAND);
        if (SESSIONS.get(player) == session && session.equipped == equip && equip.matches(player)
                && nativeUse(player, stack)) {
            session.held = equip;
            return true;
        }
        if (nativeUse(player, stack)) player.stopUsingItem();
        return false;
    }

    public static void release(ServerPlayer player, ItemStack stack) {
        var session = SESSIONS.get(player);
        if (session != null && session.held != null && session.held.stack == stack) session.held = null;
    }

    public static void useTick(ServerPlayer player, ItemStack stack) {
        var session = SESSIONS.get(player);
        var equip = session == null ? null : session.held;
        if (equip == null || stack != equip.stack || !validUse(player, session, equip)) return;
        long now = equip.level.getGameTime();
        if (!session.timing.canAttempt(now, equip.identity.equipTick())) return;
        session.timing.beginAttempt(now);
        boolean creative = player.getAbilities().instabuild;
        if (!creative && DevastatorAmmo.paymentSlot(player.getInventory()) < 0) {
            session.timing.lockout(now);
            DevastatorActionEvent.held(DevastatorActionEvent.Kind.DRY, equip.level, equip.identity, player.position());
            return;
        }
        admit(player, session, equip, creative, now);
    }

    private static void admit(ServerPlayer player, Session session, Equip equip, boolean creative, long now) {
        var level = equip.level;
        FireService.fire(() -> validPayment(player, session, equip, creative)
                        ? DevastatorAmmo.reserve(player.getInventory(), creative) : null,
                new FireService.ProjectileFactory<Rac1DevastatorMissile>() {
                    @Override public @Nullable Rac1DevastatorMissile prepare() {
                        boolean gold = Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.DEVASTATOR, equip.stack);
                        var launch = DevastatorFlight.prepare(level, player, gold);
                        if (launch == null) return null;
                        var missile = new Rac1DevastatorMissile(RacMcEntities.DEVASTATOR_MISSILE.get(), level);
                        missile.prepare(player, equip.identity, launch, gold);
                        return missile;
                    }

                    @Override public boolean admit(Rac1DevastatorMissile missile) {
                        var eyes = player.getEyePosition();
                        var muzzle = missile.position();
                        var velocity = missile.getDeltaMovement();
                        return level.addFreshEntity(missile)
                                && validPayment(player, session, equip, creative)
                                && !missile.isRemoved() && missile.level() == level
                                && level.getEntity(missile.getUUID()) == missile
                                && missile.getOwner() == player
                                && missile.getDeltaMovement().equals(velocity) && missile.position().equals(muzzle)
                                && player.getEyePosition().equals(eyes) && DevastatorFlight.muzzle(player).equals(muzzle)
                                && level.isPositionEntityTicking(BlockPos.containing(muzzle))
                                && DevastatorFlight.clearMuzzle(level, player, eyes, muzzle);
                    }

                    @Override public void discard(Rac1DevastatorMissile missile) { missile.discard(); }
                }, missile -> {
                    session.timing.lockout(now);
                    missile.commit(level);
                });
    }

    private static boolean validPayment(ServerPlayer player, Session session, Equip equip, boolean creative) {
        return validUse(player, session, equip) && player.getAbilities().instabuild == creative;
    }

    private static boolean validUse(ServerPlayer player, Session session, Equip equip) {
        return SESSIONS.get(player) == session && session.equipped == equip && session.held == equip
                && equip.matches(player) && nativeUse(player, equip.stack)
                && !player.getCooldowns().isOnCooldown(equip.stack.getItem());
    }

    private static boolean nativeUse(ServerPlayer player, ItemStack stack) {
        return player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && player.getUseItem() == stack;
    }

    static boolean validOwner(ServerPlayer player, ServerLevel level) {
        return player.level() == level && player.isAlive() && !player.isRemoved() && !player.hasDisconnected()
                && !player.isSpectator() && level.getEntity(player.getUUID()) == player;
    }

    private static @Nullable Equip observe(ServerPlayer player, Session session) {
        var equip = session.equipped;
        if (equip != null && equip.matches(player)) {
            equip.lastPosition = player.position();
            if (!nativeUse(player, equip.stack)) session.held = null;
            return equip;
        }
        clear(player, session);
        var stack = player.getMainHandItem();
        if (SESSIONS.get(player) != session || !validOwner(player, player.serverLevel())
                || !stack.is(RacMcItems.DEVASTATOR.get())) return null;
        // A subscriber may have already observed a replacement during the old unequip.
        if (session.equipped != null) return session.equipped.matches(player) ? session.equipped : null;
        var next = new Equip(player, stack);
        session.equipped = next;
        DevastatorActionEvent.held(DevastatorActionEvent.Kind.EQUIP_START, next.level, next.identity, next.lastPosition);
        return session.equipped == next && next.matches(player) ? next : null;
    }

    private static void clear(ServerPlayer player, Session session) {
        var previous = session.equipped;
        session.held = null;
        session.equipped = null;
        if (previous != null) {
            if (nativeUse(player, previous.stack)) player.stopUsingItem();
            DevastatorActionEvent.held(DevastatorActionEvent.Kind.UNEQUIP, previous.level, previous.identity,
                    previous.lastPosition);
        }
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var session = SESSIONS.get(player);
        if (session == null) {
            if (!player.getMainHandItem().is(RacMcItems.DEVASTATOR.get())) return;
            session = SESSIONS.computeIfAbsent(player, ignored -> new Session());
        }
        var equip = observe(player, session);
        if (equip != null) {
            presentEquip(player, equip);
        } else if (session.equipped == null && !session.timing.coolingDown(player.serverLevel().getGameTime())) {
            SESSIONS.remove(player, session);
        }
    }

    private static void presentEquip(ServerPlayer player, Equip equip) {
        long now = equip.level.getGameTime();
        if (equip.presentedAt == now) return;
        long age = now - equip.identity.equipTick();
        if (age == DevastatorTiming.EQUIP_FIRST_TICK) {
            equip.presentedAt = now;
            DevastatorActionEvent.held(DevastatorActionEvent.Kind.EQUIP_FIRST, equip.level, equip.identity,
                    player.position());
        } else if (age == DevastatorTiming.EQUIP_SECOND_TICK) {
            equip.presentedAt = now;
            DevastatorActionEvent.held(DevastatorActionEvent.Kind.EQUIP_SECOND, equip.level, equip.identity,
                    player.position());
        }
    }

    @SubscribeEvent public static void changeLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var session = SESSIONS.get(player);
            if (session != null) clear(player, session);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) forget(player);
    }

    private static void forget(ServerPlayer player) {
        var session = SESSIONS.remove(player);
        if (session != null) clear(player, session);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        SESSIONS.keySet().removeIf(player -> player.getServer() == event.getServer());
    }
}
