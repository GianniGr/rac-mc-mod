package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.StagedPickup;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.End;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Key;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Start;
import com.github.giannigr.racmc.content.item.Rac1BlasterServer;
import com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGloveThrows;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionKnockbackEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Ephemeral server actor guard. A presentation packet cannot create, extend or resume it. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Rac1GoldBoltStage {
    static final int RECOVERY_TICKS = 20;
    private static final Map<UUID, Slot> SLOTS = new HashMap<>();
    private static long nextToken;

    private Rac1GoldBoltStage() {}

    record Window(int start) {
        boolean active(int now) {
            int elapsed = now - start;
            return elapsed >= 0 && elapsed < Rac1GoldBoltNetwork.STAGE_TICKS;
        }

        boolean canRestart(int now) {
            return now - start >= Rac1GoldBoltNetwork.STAGE_TICKS + RECOVERY_TICKS;
        }
    }

    private record Active(ServerPlayer player, ServerLevel level, ServerGamePacketListenerImpl connection,
                          StagedPickup event, boolean authored) {
        boolean valid() {
            return present(player, level) && player.connection == connection
                    && canStand(player) && atAnchor(player.position(), event.feet()) && hasSupport(player, authored);
        }

        @Nullable Start observerStart() {
            long tick = level.getGameTime();
            return tick < event.startTick() || tick >= event.endTick() ? null
                    : new Start(observerKey(), event.pos(), event.feet(), event.yaw(), tick);
        }

        Key observerKey() {
            return new Key(event.dimension(), player.getId(), player.getUUID(), event.incarnation(), event.startTick());
        }
    }

    private static final class Slot {
        final MinecraftServer server;
        final Window window;
        @Nullable Active active;
        boolean published;

        Slot(MinecraftServer server, int now, Active active) {
            this.server = server;
            this.window = new Window(now);
            this.active = active;
        }
    }

    static boolean present(ServerPlayer player, ServerLevel level) {
        var connection = player.connection;
        return player.level() == level && !player.isRemoved() && connection != null
                && connection.player == player && connection.isAcceptingMessages();
    }

    static boolean defersPickup(ServerPlayer player) {
        var slot = SLOTS.get(player.getUUID());
        return slot != null && slot.server == player.server && !slot.window.canRestart(player.server.getTickCount());
    }

    /** Called only after the block or personal-site receipt is durably accepted. */
    static void presentPickup(ServerPlayer player, ServerLevel level, long count, BlockPos pos, UUID receipt,
                              BooleanSupplier eligible) {
        if (!present(player, level)) return;
        StagedPickup stage = null;
        try {
            if (eligible.getAsBoolean() && present(player, level)) stage = begin(player, level, pos, receipt);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.error("Gold Bolt stage admission failed at {}", pos, failure);
        }
        if (!present(player, level)) return;
        Rac1GoldBoltNetwork.pickup(player, count, level.dimension().location(), stage);
        if (stage != null) {
            cancelHeldActions(player, stage);
            publish(player, stage);
        }
    }

    @Nullable
    private static StagedPickup begin(ServerPlayer player, ServerLevel level, BlockPos pos, UUID receipt) {
        int now = player.server.getTickCount();
        var prior = SLOTS.get(player.getUUID());
        if (defersPickup(player)) return null;
        var dimension = level.dimension().location();
        boolean authored = Rac1AuthoredGoldBoltSites.matchingSite(dimension, pos, receipt) != null;
        if (!present(player, level) || !onFoot(player, authored) || Rac1ClankRuntime.ownsTravel(player)
                || !(player.gameMode instanceof Rac1GoldBoltMiningAccess)) return null;
        if (!stableMotion(player.getDeltaMovement(), player.getYRot())) return null;
        if (!present(player, level) || SLOTS.get(player.getUUID()) != prior) return null;

        var event = new StagedPickup(++nextToken, dimension, pos, receipt,
                level.getGameTime(), Rac1GoldBoltNetwork.STAGE_TICKS, player.position(), player.getYRot());
        var active = new Active(player, level, player.connection, event, authored);
        SLOTS.put(player.getUUID(), new Slot(player.server, now, active));
        // Establish both native movement baselines once, without a teleport or a client ack.
        player.connection.resetPosition();
        return event;
    }

    private static void cancelHeldActions(ServerPlayer player, StagedPickup event) {
        var slot = SLOTS.get(player.getUUID());
        if (slot == null || slot.active == null || slot.active.player() != player
                || slot.active.event() != event || !blocks(player)) return;
        try {
            ((Rac1GoldBoltMiningAccess) player.gameMode).racmc$cancelGoldBoltMining();
            stopMovement(player);
            boolean blasterHeld = Rac1BlasterServer.isFiring(player);
            player.stopUsingItem(); // Do not release a drawn bow or queued throw.
            BombGloveThrows.cancel(player);
            if (blasterHeld) Rac1BlasterServer.resetBurst(player);
            RangedFireSessions.reject(player);
            WrenchActions.cancelForGoldBolt(player);
            blocks(player); // A synchronous stop hook may have displaced or removed the actor.
        } catch (RuntimeException failure) {
            end(slot, true);
            RacMcMod.LOGGER.error("Gold Bolt stage could not start for {}", player.getUUID(), failure);
        }
    }

    private static void publish(ServerPlayer player, StagedPickup event) {
        var slot = SLOTS.get(player.getUUID());
        var active = slot == null ? null : slot.active;
        // cancelHeldActions has already retired any stage it invalidated.
        if (active == null || active.player != player || active.event != event || slot.published) return;
        var start = active.observerStart();
        if (start == null) return;
        slot.published = true;
        Rac1GoldBoltObserverNetwork.tracking(active.level, player, start);
    }

    private static boolean onFoot(ServerPlayer player, boolean authored) {
        return canStand(player) && player.onGround()
                && (player.getPose() == Pose.STANDING || player.getPose() == Pose.CROUCHING)
                // Native onGround alone can be claimed by the movement packet. Require real support.
                && hasSupport(player, authored);
    }

    private static boolean canStand(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isChangingDimension()
                && player.connection instanceof Rac1ClankConnectionAccess access
                && !access.racmc$clankAwaitingTeleport()
                && !player.isPassenger() && !player.isVehicle()
                && !player.isSleeping() && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isAutoSpinAttack()
                && !player.isInWaterOrBubble() && !player.isInLava() && !player.isInPowderSnow
                && !player.onClimbable();
    }

    static boolean atAnchor(Vec3 position, Vec3 feet) {
        // Signed zero is the same spatial coordinate. A direct server relocation still retires the stage.
        return position.x == feet.x && position.y == feet.y && position.z == feet.z;
    }

    private static boolean hasSupport(ServerPlayer player, boolean authored) {
        var box = player.getBoundingBox();
        if (player.level().findSupportingBlock(player, new AABB(box.minX, box.minY - 1.0E-6,
                box.minZ, box.maxX, box.minY, box.maxZ)).isPresent()) return true;
        if (!authored) return false;
        var area = box.inflate(1e-4);
        var level = player.serverLevel();
        if (!Rac1AuthoredObjects.loadedArea(level, area)) return false;
        var surface = MovingTriangleViews.movement(level, area);
        return supportedByAuthoredMesh(surface, box)
                || surface.ready() && TriangleMovement.supportedByReceiver(player, box);
    }

    static boolean supportedByAuthoredMesh(MovingTriangleViews.Query surface, AABB body) {
        return surface.ready() && surface.mesh() != null && TriangleMovement.supported(surface.mesh(), body);
    }

    static boolean stableMotion(Vec3 velocity, float yaw) {
        return Math.abs(velocity.y) <= .15 && velocity.horizontalDistanceSqr() <= 1.0 && Float.isFinite(yaw);
    }

    public static boolean blocks(ServerPlayer player) {
        return movementAnchor(player) != null;
    }

    @Nullable
    public static Vec3 movementAnchor(ServerPlayer player) {
        var slot = SLOTS.get(player.getUUID());
        if (slot == null || slot.active == null || slot.active.player() != player) return null;
        update(slot, player.server.getTickCount());
        return slot.active == null ? null : slot.active.event().feet();
    }

    private static void update(Slot slot, int now) {
        if (slot.active != null && (!slot.window.active(now) || !slot.active.valid())) {
            end(slot, true);
        }
    }

    public static ServerboundMovePlayerPacket pinPosition(ServerboundMovePlayerPacket packet,
            Vec3 feet, float yaw, float pitch) {
        return new ServerboundMovePlayerPacket.PosRot(feet.x, feet.y, feet.z,
                packet.getYRot(yaw), packet.getXRot(pitch), true);
    }

    private static void stopMovement(ServerPlayer player) {
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(false);
    }

    private static void end(Slot slot, boolean notify) {
        var active = slot.active;
        slot.active = null;
        if (active == null) return;
        if (slot.published) {
            slot.published = false;
            Rac1GoldBoltObserverNetwork.tracking(active.level, active.player, new End(active.observerKey()));
        }
        if (notify && present(active.player, active.level)
                && active.player.connection == active.connection) {
            Rac1GoldBoltNetwork.ended(active.player, active.event);
        }
    }

    public static void teleport(ServerPlayer player) {
        invalidate(player, true);
    }

    private static void invalidate(ServerPlayer player, boolean notify) {
        var slot = SLOTS.get(player.getUUID());
        if (slot != null && slot.active != null && slot.active.player == player) end(slot, notify);
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher)
                || !(event.getTarget() instanceof ServerPlayer player)) return;
        var slot = SLOTS.get(player.getUUID());
        var active = slot == null ? null : slot.active;
        if (active == null || active.player != player || !slot.published
                || !slot.window.active(player.server.getTickCount()) || !active.valid()) return;
        // NeoForge emits this after the native spawn bundle on the same connection.
        var start = active.observerStart();
        if (start != null) Rac1GoldBoltObserverNetwork.send(active.level, player, watcher, start);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent
    public static void before(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) stopMovement(player);
    }

    @SubscribeEvent
    public static void after(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) stopMovement(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) && blocks(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void knockback(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void explosionKnockback(ExplosionKnockbackEvent event) {
        // Explosions also send the impulse to a player's client and bypass LivingKnockBackEvent.
        if (event.getAffectedEntity() instanceof ServerPlayer player && blocks(player)) {
            event.setKnockbackVelocity(Vec3.ZERO);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void startUsing(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interactAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getEntity() instanceof ServerPlayer player && blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent
    public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) invalidate(player, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player, true);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (SLOTS.isEmpty()) return;
        int now = event.getServer().getTickCount();
        for (var entry : new ArrayList<>(SLOTS.entrySet())) {
            var slot = entry.getValue();
            if (slot.server != event.getServer()) continue;
            update(slot, now);
            if (slot.window.canRestart(now)) SLOTS.remove(entry.getKey(), slot);
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        SLOTS.values().removeIf(slot -> slot.server == event.getServer());
    }
}
