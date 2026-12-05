package com.github.giannigr.racmc.gameplay.weapons.drone;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** One server-thread controller per owner, independent of the selected slot after activation. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class DroneSwarm {
    private static final Map<ServerPlayer, DroneSwarm> ACTIVE = new IdentityHashMap<>();
    private final ServerLevel level;
    private final DroneEntity[] slots = new DroneEntity[DroneGeometry.CAPACITY];
    private boolean launching;
    private List<Entity> candidates = List.of();

    private DroneSwarm(ServerLevel level) {
        this.level = level;
    }

    static boolean deploy(ServerPlayer owner, ItemStack held, Item ammo, EntityType<DroneEntity> type) {
        if (!eligible(owner) || held.isEmpty() || owner.getMainHandItem() != held
                || owner.getCooldowns().isOnCooldown(held.getItem())) return false;
        var level = owner.serverLevel();
        var swarm = ACTIVE.computeIfAbsent(owner, player -> new DroneSwarm(level));
        if (swarm.launching || swarm.level != level) return false;
        swarm.prune();
        if (Arrays.stream(swarm.slots).allMatch(drone -> drone != null) || payment(owner, ammo) == null)
            return false;
        Vec3 start = deploymentPoint(owner);
        if (!DroneGeometry.clear(level, owner, owner.getEyePosition(), start)) return false;
        var crate = DroneCrateContact.aimed(owner);

        var joined = new ArrayList<DroneEntity>(DroneGeometry.CAPACITY);
        swarm.launching = true;
        boolean committed = false;
        try {
            for (int slot = 0; slot < swarm.slots.length; slot++) {
                if (swarm.slots[slot] != null) continue;
                var drone = type.create(level);
                if (drone == null) return false;
                drone.prepare(owner, slot, start);
                joined.add(drone);
                if (!level.noCollision(drone) || !level.addFreshEntity(drone)) return false;
            }
            ItemStack paid = payment(owner, ammo);
            if (paid == null || !eligible(owner) || owner.serverLevel() != level || owner.getMainHandItem() != held
                    || held.isEmpty() || ACTIVE.get(owner) != swarm
                    || joined.stream().anyMatch(drone -> drone.isRemoved() || drone.getOwner() != owner
                            || !drone.position().equals(start) || !level.noCollision(drone))) return false;
            if (!owner.getAbilities().instabuild) {
                paid.shrink(1);
                owner.getInventory().setChanged();
            }
            for (var drone : joined) {
                swarm.slots[drone.slot()] = drone;
                drone.commit();
            }
            if (crate != null && !joined.isEmpty()) joined.getFirst().aimCrate(crate);
            committed = true;
            owner.getCooldowns().addCooldown(held.getItem(), 8);
            DroneCue.send(owner, DroneCue.Kind.DEPLOY, start);
            return true;
        } finally {
            swarm.launching = false;
            if (!committed) joined.forEach(Entity::discard);
        }
    }

    static Vec3 deploymentPoint(ServerPlayer owner) {
        var view = owner.getLookAngle();
        double yaw = Math.toRadians(owner.getYRot());
        var right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        double side = owner.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1 : 1;
        return owner.getEyePosition().add(view.scale(.86)).add(right.scale(.26 * side)).add(0, -.38, 0);
    }

    static ItemStack payment(ServerPlayer owner, Item ammo) {
        if (owner.getAbilities().instabuild) return ItemStack.EMPTY;
        if (owner.getOffhandItem().is(ammo)) return owner.getOffhandItem();
        return owner.getInventory().items.stream().filter(stack -> stack.is(ammo)).findFirst().orElse(null);
    }

    static boolean eligible(ServerPlayer owner) {
        return DroneTargets.live(owner) && !owner.hasDisconnected()
                && owner.serverLevel().getServer().getPlayerList().getPlayer(owner.getUUID()) == owner;
    }

    static List<Entity> candidates(ServerPlayer owner) {
        var swarm = ACTIVE.get(owner);
        return swarm == null ? List.of() : swarm.candidates;
    }

    static boolean reserved(ServerPlayer owner, DroneEntity except, Entity target) {
        var swarm = ACTIVE.get(owner);
        return swarm != null && Arrays.stream(swarm.slots)
                .anyMatch(drone -> drone != null && drone != except && !drone.isRemoved() && drone.target() == target);
    }

    private void prune() {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] != null && slots[i].isRemoved()) slots[i] = null;
        }
    }

    private void update(ServerPlayer owner) {
        prune();
        if (Arrays.stream(slots).allMatch(drone -> drone == null)) {
            if (!launching) ACTIVE.remove(owner, this);
            return;
        }
        candidates = DroneTargets.scan(owner, level);
        for (var target : candidates) {
            if (reserved(owner, null, target)) continue;
            var nearest = Arrays.stream(slots).filter(drone -> drone != null && drone.canAcquire(target))
                    .min(Comparator.comparingDouble(drone -> drone.distanceToSqr(target))).orElse(null);
            if (nearest != null) {
                nearest.acquire(target);
                break; // Original round assigns at most one new target.
            }
        }
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        var swarm = ACTIVE.get(owner);
        if (swarm == null) return;
        if (!eligible(owner) || owner.serverLevel() != swarm.level) clear(owner);
        else swarm.update(owner);
    }

    private static void clear(ServerPlayer owner) {
        var swarm = ACTIVE.remove(owner);
        if (swarm != null) for (var drone : swarm.slots) if (drone != null) drone.discard();
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void transfer(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer owner) clear(owner);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        for (var owner : List.copyOf(ACTIVE.keySet()))
            if (owner.serverLevel().getServer() == event.getServer()) clear(owner);
    }
}
