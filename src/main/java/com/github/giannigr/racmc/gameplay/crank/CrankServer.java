package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot.Phase;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Level-thread authority. Packets refresh intent; only the level tick winds or unwinds. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class CrankServer {
    public static final int REQUEST_AGE = 20;
    private static final int MOVE_AGE = 4;
    private static final int LEASE_AGE = 12;
    private static final int HEARTBEAT = 5;
    private static final Map<ServerLevel, LevelCranks> LEVELS = new HashMap<>();
    private static final Map<ServerPlayer, Session> OWNERS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, InputOrder> ORDER = new WeakHashMap<>();

    private CrankServer() {}

    private static final class InputOrder {
        long sequence;
        long lastPressTick = Long.MIN_VALUE;
        long lastMoveTick = Long.MIN_VALUE;
    }

    private static final class LevelCranks {
        final UUID run = UUID.randomUUID();
        final CrankProgress progress;
        final CrankMechanism mechanism;
        final Map<ResourceLocation, State> cranks = new HashMap<>();

        LevelCranks(ServerLevel level, CrankRegistry.Installation installation) {
            progress = CrankProgress.get(level);
            mechanism = installation.mechanism();
            for (var placement : installation.placements()) {
                cranks.put(placement.id(), new State(placement, progress.get(placement.id()), level.getGameTime()));
            }
        }
    }

    private static final class Session {
        final ServerPlayer player;
        final ServerLevel level;
        final State crank;
        final ItemStack stack;
        final ItemStack original;
        final int slot;
        final GameType mode;
        final long latchTick;
        final long firstChange;
        final float startYaw;
        final float startPitch;
        Vec3 input = Vec3.ZERO;
        long inputTick;

        Session(ServerPlayer player, State crank, long tick) {
            this.player = player;
            level = player.serverLevel();
            this.crank = crank;
            stack = player.getMainHandItem();
            original = stack.copy();
            slot = player.getInventory().selected;
            mode = player.gameMode.getGameModeForPlayer();
            firstChange = crank.change + 1;
            startYaw = player.getYRot();
            startPitch = player.getXRot();
            latchTick = tick;
            inputTick = tick;
        }

        boolean valid(long tick) {
            return player.level() == level && level.getEntity(player.getId()) == player
                    && player.gameMode.getGameModeForPlayer() == mode && player.getInventory().selected == slot
                    && player.getMainHandItem() == stack && ItemStack.matches(stack, original)
                    && player.position().distanceToSqr(crank.feet) < .001
                    && tick >= inputTick && tick - inputTick <= LEASE_AGE
                    && !player.isShiftKeyDown() && eligible(player) && permitted(player, crank.placement);
        }
    }

    private static final class State {
        final CrankPlacement placement;
        Phase phase;
        long phaseTick;
        long change = 1;
        long unheldChange = 1;
        long nextLatch;
        double progress;
        double previous;
        double angle;
        double speed;
        Vec3 feet = Vec3.ZERO;
        float yaw;
        Session holder;

        State(CrankPlacement placement, double progress, long tick) {
            this.placement = placement;
            previous = this.progress = progress;
            phase = restPhase(progress);
            phaseTick = tick;
            nextLatch = tick + CrankControl.IDLE_TICKS;
        }

        void changePhase(Phase next, long tick) {
            if (next != phase) {
                phase = next;
                phaseTick = tick;
            }
        }

        private static Phase restPhase(double progress) {
            if (progress == 1) return Phase.COMPLETE;
            return progress > 0 ? Phase.ROLLBACK : Phase.READY;
        }

        CrankSnapshot snapshot(UUID run, long now) {
            return new CrankSnapshot(placement.level(), placement.id(), run, change, now, phaseTick,
                    holder == null ? 0 : holder.latchTick, phase, previous, progress,
                    holder == null ? null : holder.player.getUUID(), holder == null ? -1 : holder.player.getId(),
                    feet, yaw, angle, speed, holder == null ? 0 : holder.startYaw,
                    holder == null ? 0 : holder.startPitch);
        }
    }

    private static LevelCranks get(ServerLevel level) {
        var existing = LEVELS.get(level);
        if (existing != null) return existing;
        var registration = CrankRegistry.get(level);
        if (registration == null) return null;
        var state = new LevelCranks(level, registration);
        LEVELS.put(level, state);
        return state;
    }

    /** Level-thread lookup for loaded/reloaded target collision; does not access target chunks. */
    public static double progress(ServerLevel level, ResourceLocation placement) {
        var cranks = get(level);
        return cranks == null ? 0 : cranks.progress.get(placement);
    }

    // The channel checks the live connection before entry; tests can exercise the same authority directly.
    static void request(ServerPlayer player, CrankRequest packet) {
        var level = player.serverLevel();
        long now = level.getGameTime();
        if (!wellFormed(packet, now) || !level.dimension().location().equals(packet.level())) return;
        var cranks = get(level);
        if (cranks == null || !cranks.run.equals(packet.run())) return;
        var state = cranks.cranks.get(packet.placement());
        if (state == null || packet.observedChange() > state.change) return;
        var order = ORDER.computeIfAbsent(player, ignored -> new InputOrder());
        if (packet.sequence() <= order.sequence) return;
        order.sequence = packet.sequence();

        var active = OWNERS.get(player);
        if (active == null) {
            if (packet.action() != CrankRequest.Action.PRESS || packet.observedChange() < state.unheldChange
                    || state.holder != null || state.phase == Phase.COMPLETE || now < state.nextLatch
                    || now == order.lastPressTick || !level.tickRateManager().runsNormally()) return;
            order.lastPressTick = now;
            latch(level, cranks, state, player, now);
            return;
        }
        if (active.level != level || active.crank != state || packet.observedChange() < active.firstChange
                || packet.observedTick() < active.latchTick) return;
        if (packet.action() == CrankRequest.Action.MOVE) {
            if (order.lastMoveTick == now || now - packet.observedTick() > MOVE_AGE + HEARTBEAT) return;
            order.lastMoveTick = now;
        }
        if (packet.action() == CrankRequest.Action.SNEAK || !active.valid(now)
                || packet.action() == CrankRequest.Action.PRESS && now - active.latchTick > CrankControl.ORDINARY_RELEASE_TICKS) {
            detach(active, cranks, now);
        } else if (packet.action() == CrankRequest.Action.MOVE) {
            active.input = CrankControl.direction(packet);
            active.inputTick = now;
        }
    }

    static boolean wellFormed(CrankRequest packet, long now) {
        return packet.sequence() > 0 && packet.observedChange() > 0
                && packet.observedTick() >= 0 && packet.observedTick() <= now && now - packet.observedTick() <= REQUEST_AGE
                && Float.isFinite(packet.side()) && Math.abs(packet.side()) <= 1
                && Float.isFinite(packet.forward()) && Math.abs(packet.forward()) <= 1
                && Float.isFinite(packet.cameraYaw()) && Math.abs(packet.cameraYaw()) <= 180
                && (packet.action() == CrankRequest.Action.MOVE || packet.side() == 0 && packet.forward() == 0);
    }

    private static boolean eligible(ServerPlayer player) {
        return CrankEngagement.onFoot(player) && !Rac1GoldBoltStage.blocks(player)
                && !com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.ownsTravel(player)
                && !SwingshotServer.ownsTravel(player) && !Rac1ClankRuntime.ownsTravel(player)
                && (!(player.connection instanceof Rac1ClankConnectionAccess access)
                        || !access.racmc$clankAwaitingTeleport());
    }

    private static boolean permitted(ServerPlayer player, CrankPlacement placement) {
        var level = player.serverLevel();
        var pos = BlockPos.containing(placement.anchor());
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && !level.isOutsideBuildHeight(pos) && level.mayInteract(player, pos)
                && !player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer());
    }

    private static void latch(ServerLevel level, LevelCranks cranks, State state, ServerPlayer player, long now) {
        if (!eligible(player) || level.getEntity(player.getId()) != player || !permitted(player, state.placement)
                || !CrankEngagement.canApproach(player, state.placement)) return;
        double angle = state.placement.angle(player.position());
        Vec3 feet = ringFeet(state.placement, angle, player.getY());
        Vec3 accepted = validate(level, cranks, state, state.progress, player, player.position(), feet);
        if (accepted == null) return;
        var holder = new Session(player, state, now);
        state.holder = holder;
        OWNERS.put(player, holder);
        state.angle = angle;
        state.yaw = player.getYRot();
        state.feet = accepted;
        state.previous = state.progress;
        state.changePhase(Phase.LATCH, now);
        applyFeet(holder);
        if (state.holder == holder) changed(level, cranks, state, now);
    }

    private static Vec3 ringFeet(CrankPlacement placement, double angle, double y) {
        var xz = placement.anchor().add(placement.radial(angle).scale(placement.radius()));
        return new Vec3(xz.x, y, xz.z);
    }

    private static Vec3 validate(ServerLevel level, LevelCranks cranks, State state, double progress,
            ServerPlayer player, Vec3 from, Vec3 desired) {
        var motion = player == null ? null : new CrankMechanism.Motion(from, desired);
        var result = cranks.mechanism.tryApply(level, state.placement, state.progress, progress, player, motion);
        var feet = result.orElse(null);
        if (feet == null || player != null && (!CrankPlacement.finite(feet)
                || Math.abs(feet.x - desired.x) > 1e-6 || Math.abs(feet.z - desired.z) > 1e-6
                || Math.abs(feet.y - from.y) > .6)) return null;
        return feet;
    }

    private static void applyFeet(Session session) {
        var player = session.player;
        var state = session.crank;
        player.setPos(state.feet);
        player.setYRot(state.yaw);
        player.setYHeadRot(state.yaw);
        player.setYBodyRot(state.yaw);
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(false);
        player.setOnGround(true);
        player.fallDistance = 0;
        if (player.connection != null) player.connection.resetPosition();
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var cranks = get(level);
        if (cranks == null) return;
        long now = level.getGameTime();
        for (var state : cranks.cranks.values()) {
            long before = state.change;
            if (state.holder != null) advance(level, cranks, state, now);
            else if (state.phase == Phase.ROLLBACK) rollback(level, cranks, state, now);
            if (state.change == before && now % HEARTBEAT == 0) send(level, cranks, state, now);
        }
    }

    private static void advance(ServerLevel level, LevelCranks cranks, State state, long now) {
        var holder = state.holder;
        if (!holder.valid(now)) {
            detach(holder, cranks, now);
            return;
        }
        if (now - holder.latchTick < CrankControl.LATCH_TICKS) {
            if (!standing(level, cranks, state, holder)) {
                detach(holder, cranks, now);
                return;
            }
            float yaw = tangentYaw(state, state.angle);
            if (yaw != state.yaw) {
                state.yaw = yaw;
                applyFeet(holder);
                if (state.holder == holder) changed(level, cranks, state, now);
            }
            return;
        }
        var input = now - holder.inputTick <= MOVE_AGE ? holder.input : Vec3.ZERO;
        var step = CrankControl.turn(state.placement, state.progress, state.angle, state.speed, input);
        Vec3 desired = ringFeet(state.placement, step.angle(), state.feet.y);
        Vec3 feet = step.progress() == state.progress ? null
                : validate(level, cranks, state, step.progress(), holder.player, state.feet, desired);
        if (feet == null) {
            if (standing(level, cranks, state, holder)) brake(level, cranks, state, now);
            else detach(holder, cranks, now);
            return;
        }
        setProgress(cranks, state, step.progress());
        state.feet = feet;
        state.speed = step.speed();
        state.angle = step.angle();
        state.yaw = tangentYaw(state, state.angle);
        state.changePhase(Phase.TURN, now);
        applyFeet(holder);
        if (state.holder != holder) return;
        if (state.progress == 1) {
            detach(holder, cranks, now);
        } else {
            changed(level, cranks, state, now);
        }
    }

    private static boolean standing(ServerLevel level, LevelCranks cranks, State state, Session holder) {
        var supported = validate(level, cranks, state, state.progress, holder.player, state.feet, state.feet);
        return supported != null && Math.abs(state.feet.y - supported.y) < .001;
    }

    private static float tangentYaw(State state, double angle) {
        var tangent = state.placement.tangent(angle);
        float target = (float) Math.toDegrees(Math.atan2(-tangent.x, tangent.z));
        return Mth.approachDegrees(state.yaw, target, 18);
    }

    private static void brake(ServerLevel level, LevelCranks cranks, State state, long now) {
        if (state.phase == Phase.HOLD) return;
        state.changePhase(Phase.HOLD, now);
        state.speed = 0;
        state.previous = state.progress;
        changed(level, cranks, state, now);
    }

    private static void rollback(ServerLevel level, LevelCranks cranks, State state, long now) {
        double proposed = Math.max(0, state.progress - 1.0 / CrankControl.WIND_DOWN_TICKS);
        if (validate(level, cranks, state, proposed, null, null, null) == null) return;
        setProgress(cranks, state, proposed);
        state.changePhase(State.restPhase(proposed), now);
        changed(level, cranks, state, now);
    }

    private static void setProgress(LevelCranks cranks, State state, double progress) {
        state.previous = state.progress;
        state.progress = progress;
        cranks.progress.accept(state.placement.id(), progress);
    }

    private static void detach(Session holder, LevelCranks cranks, long now) {
        var state = holder.crank;
        OWNERS.remove(holder.player);
        state.holder = null;
        state.speed = 0;
        state.unheldChange = state.change + 1;
        state.nextLatch = now + CrankControl.IDLE_TICKS;
        state.changePhase(State.restPhase(state.progress), now);
        if (state.phase != Phase.COMPLETE) state.previous = state.progress;
        changed(holder.level, cranks, state, now);
    }

    private static void changed(ServerLevel level, LevelCranks cranks, State state, long now) {
        state.change++;
        send(level, cranks, state, now);
    }

    private static void send(ServerLevel level, LevelCranks cranks, State state, long now) {
        var frame = state.snapshot(cranks.run, now);
        // Two Novalis installations, one group state each; includes remote #672 and late entrants.
        for (var observer : level.players()) CrankNetwork.send(observer, frame);
    }

    static CrankSnapshot snapshot(ServerLevel level, ResourceLocation placement) {
        var cranks = get(level);
        var state = cranks == null ? null : cranks.cranks.get(placement);
        return state == null ? null : state.snapshot(cranks.run, level.getGameTime());
    }

    public static boolean ownsTravel(ServerPlayer player) {
        return OWNERS.containsKey(player);
    }

    public static ServerboundMovePlayerPacket authoritativePacket(ServerPlayer player, ServerboundMovePlayerPacket raw) {
        var holder = OWNERS.get(player);
        if (holder == null) return raw;
        if (!holder.valid(holder.level.getGameTime())) {
            invalidate(player);
            return raw;
        }
        var state = holder.crank;
        return new ServerboundMovePlayerPacket.PosRot(state.feet.x, state.feet.y, state.feet.z,
                state.yaw, holder.startPitch, true);
    }

    public static void invalidate(ServerPlayer player) {
        var holder = OWNERS.get(player);
        if (holder != null) detach(holder, LEVELS.get(holder.level), holder.level.getGameTime());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            invalidate(player);
            ORDER.remove(player);
        }
    }

    @SubscribeEvent
    public static void removed(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damage(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getNewDamage() > 0) invalidate(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        LEVELS.remove(level);
        OWNERS.values().removeIf(holder -> holder.level == level);
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ownsTravel(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void mining(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && ownsTravel(player)) event.setCanceled(true);
    }
}
