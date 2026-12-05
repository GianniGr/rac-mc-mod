package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Control;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Kind;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** The actual player object, not just its UUID, owns a single live paid missile. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class VisibombServer {
    private static final Map<ServerPlayer, Pilot> PILOTS = new IdentityHashMap<>();

    static final class Flight {
        final ServerPlayer owner;
        final ServerLevel level;
        final ItemStack stack;
        final int slot;
        final GameType mode;
        final boolean creative;
        final Vec3 anchor;
        VisibombMissile missile;
        Control input;
        long lastInput;
        boolean paid;
        boolean camera;
        boolean detonate;

        Flight(ServerPlayer owner, ItemStack stack, long now) {
            this.owner = owner;
            level = owner.serverLevel();
            this.stack = stack;
            slot = owner.getInventory().selected;
            mode = owner.gameMode.getGameModeForPlayer();
            creative = owner.getAbilities().instabuild;
            anchor = owner.position();
            lastInput = now;
        }

        boolean current() {
            var pilot = PILOTS.get(owner);
            return pilot != null && pilot.flight == this && eligible(owner, level)
                    && owner.getInventory().selected == slot && owner.getMainHandItem() == stack && !stack.isEmpty()
                    && (!owner.isUsingItem() || owner.getUseItem() == stack && owner.getUsedItemHand() == InteractionHand.MAIN_HAND)
                    && owner.gameMode.getGameModeForPlayer() == mode && owner.getAbilities().instabuild == creative
                    && anchor.distanceToSqr(owner.position()) <= 4;
        }

        boolean active() {
            return paid && missile != null && !missile.isRemoved() && current();
        }

        void closeView() {
            if (!camera) return;
            camera = false;
            VisibombNetwork.owner(owner, level, missile, Kind.STOP);
        }
    }

    private static final class Pilot {
        ServerLevel level;
        Flight flight;
        long attempt = Long.MIN_VALUE;
        ItemStack held;

        Pilot(ServerPlayer owner) {
            level = owner.serverLevel();
            held = owner.getMainHandItem();
        }
    }

    private VisibombServer() {}

    static boolean launch(ServerPlayer owner, ItemStack stack, Supplier<? extends Item> ammo,
                          Supplier<? extends EntityType<VisibombMissile>> missileType) {
        var level = owner.serverLevel();
        if (!eligible(owner, level) || owner.isUsingItem() || !VisibombNetwork.supported(owner)
                || stack != owner.getMainHandItem() || !(stack.getItem() instanceof VisibombGunItem)
                || owner.getCooldowns().isOnCooldown(stack.getItem())) return false;
        var pilot = pilot(owner);
        long now = level.getGameTime();
        if (pilot.flight != null || pilot.attempt == now) return false;
        pilot.attempt = now;
        var ammoItem = ammo.get();
        if (!owner.getAbilities().instabuild && paymentSlot(owner.getInventory(), ammoItem) < 0) {
            VisibombNetwork.owner(owner, level, null, Kind.DRY);
            owner.getCooldowns().addCooldown(stack.getItem(), VisibombMotion.REARM_TICKS);
            return false;
        }
        var flight = new Flight(owner, stack, now);
        pilot.flight = flight; // blocks reentry from spawn or protection callbacks
        try {
            return FireService.fire(() -> reserve(owner, ammoItem), new FireService.ProjectileFactory<VisibombMissile>() {
                @Override public VisibombMissile prepare() {
                    if (!VisibombMissile.clearMuzzle(owner)) return null;
                    var missile = new VisibombMissile(missileType.get(), level);
                    missile.prepare(flight, VisibombMotion.muzzle(owner));
                    flight.missile = missile;
                    return missile;
                }

                @Override public boolean admit(VisibombMissile missile) {
                    return flight.current() && level.addFreshEntity(missile) && flight.current()
                            && !missile.isRemoved() && level.getEntity(missile.getUUID()) == missile
                            && VisibombMissile.clearMuzzle(owner) && missile.position().equals(VisibombMotion.muzzle(owner));
                }

                @Override public void discard(VisibombMissile missile) { missile.discard(); }
            }, missile -> {
                flight.paid = true;
                missile.commitPresentation();
                flight.camera = true;
                owner.getCooldowns().addCooldown(stack.getItem(), VisibombMotion.REARM_TICKS);
                VisibombNetwork.nearby(owner, level, missile, Kind.LAUNCH, missile.position());
                VisibombNetwork.owner(owner, level, missile, Kind.START);
            });
        } finally {
            if (!flight.paid && pilot.flight == flight) pilot.flight = null;
        }
    }

    static void control(ServerPlayer owner, Control control) {
        var pilot = PILOTS.get(owner);
        var flight = pilot == null ? null : pilot.flight;
        if (flight == null || !flight.paid || !flight.camera || !flight.missile.getUUID().equals(control.token())) return;
        if (!flight.active() || control.has(VisibombNetwork.CANCEL)) {
            end(pilot, flight);
            return;
        }
        // A second packet in a server tick may carry a press edge, but cannot take another steering step.
        if (control.has(VisibombNetwork.DETONATE) && flight.missile.armed()) flight.detonate = true;
        long now = flight.level.getGameTime();
        if (flight.lastInput == now) return;
        flight.lastInput = now;
        flight.input = control;
    }

    static void end(Flight flight) {
        var pilot = PILOTS.get(flight.owner);
        if (pilot != null && pilot.flight == flight) end(pilot, flight);
    }

    private static void end(Pilot pilot, Flight flight) {
        pilot.flight = null;
        flight.closeView();
        if (flight.missile != null && !flight.missile.isRemoved()) flight.missile.discard();
    }

    private static boolean eligible(ServerPlayer owner, ServerLevel level) {
        return level.getServer().isSameThread() && owner.level() == level && owner.isAlive() && !owner.isRemoved()
                && !owner.hasDisconnected() && !owner.isSpectator() && !owner.isSleeping() && !owner.isPassenger()
                && owner.onGround() && !owner.getAbilities().flying
                && owner.containerMenu == owner.inventoryMenu && owner.getCamera() == owner
                && level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner;
    }

    private static Pilot pilot(ServerPlayer owner) {
        var current = PILOTS.get(owner);
        if (current != null && current.level == owner.level()) return current;
        clear(owner);
        var next = new Pilot(owner);
        PILOTS.put(owner, next);
        return next;
    }

    private static int paymentSlot(Inventory inventory, Item ammo) {
        if (inventory.getItem(Inventory.SLOT_OFFHAND).is(ammo)) return Inventory.SLOT_OFFHAND;
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            if (inventory.getItem(slot).is(ammo)) return slot;
        }
        return -1;
    }

    private static FireService.AmmoReservation reserve(ServerPlayer owner, Item ammo) {
        if (owner.getAbilities().instabuild) return new FireService.AmmoReservation() {
            @Override public void commit() {}
            @Override public void refund() {}
        };
        var inventory = owner.getInventory();
        int slot = paymentSlot(inventory, ammo);
        if (slot < 0) return null;
        var payment = inventory.getItem(slot).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}

            @Override public void refund() {
                var existing = inventory.getItem(slot);
                if (existing.isEmpty()) inventory.setItem(slot, payment);
                else if (ItemStack.isSameItemSameComponents(existing, payment)
                        && existing.getCount() < existing.getMaxStackSize()) existing.grow(1);
                else inventory.placeItemBackInInventory(payment);
                inventory.setChanged();
            }
        };
    }

    @SubscribeEvent public static void playerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        var pilot = pilot(owner);
        var flight = pilot.flight;
        if (flight != null && (!flight.active() || !flight.missile.inTickingChunk()
                || pilot.level.getGameTime() - flight.lastInput > VisibombMotion.LEASE_TICKS)) end(pilot, flight);
        var current = owner.getMainHandItem();
        if (current == pilot.held) return;
        pilot.held = current;
        if (current.getItem() instanceof VisibombGunItem) VisibombNetwork.owner(owner, pilot.level, null, Kind.DRAW);
    }

    @SubscribeEvent public static void removed(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof VisibombMissile missile) {
            var flight = missile.flight();
            if (flight != null) end(flight);
        }
    }

    @SubscribeEvent public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner && !event.isCanceled()) clear(owner);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        PILOTS.keySet().removeIf(owner -> owner.getServer() == event.getServer());
    }

    private static void clear(ServerPlayer owner) {
        var pilot = PILOTS.remove(owner);
        if (pilot != null && pilot.flight != null) end(pilot, pilot.flight);
    }
}
