package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankConnectionAccess;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankRuntime;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame.Phase;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** One server-thread controller per live native player. Neither tracking nor input packets step motion. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class SwingshotServer {
    private static final long INPUT_LEASE = 6;
    private static final long AIM_INTERVAL = 3;
    private static final Map<ServerPlayer, State> STATES = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Set<ServerPlayer>> TRACKERS = new IdentityHashMap<>();
    private static long nextSerial;

    private static final class State {
        final ServerLevel level;
        final ServerGamePacketListenerImpl connection;
        long lastTick = -1;
        long controlledTick = -1;
        long readyTick;
        boolean swingFall;
        ItemStack main = ItemStack.EMPTY;
        ItemStack off = ItemStack.EMPTY;
        long mainReady;
        long offReady;
        Use use;
        Retraction retracting;

        State(ServerPlayer player) {
            this.level = player.serverLevel();
            this.connection = player.connection;
        }

        void observeHands(ServerPlayer player, long tick) {
            if (player.getMainHandItem() != main) {
                main = player.getMainHandItem();
                mainReady = tick;
            }
            if (player.getOffhandItem() != off) {
                off = player.getOffhandItem();
                offReady = tick;
            }
        }

        long readySince(InteractionHand hand) {
            return hand == InteractionHand.MAIN_HAND ? mainReady : offReady;
        }
    }

    private static final class Use {
        final InteractionHand hand;
        final ItemStack stack;
        final int slot;
        long lastHeld;
        long nextAim;
        int directions;
        boolean fired;
        Action action;

        Use(InteractionHand hand, ItemStack stack, int slot, long now) {
            this.hand = hand;
            this.stack = stack;
            this.slot = slot;
            this.lastHeld = now;
            this.nextAim = now;
        }

        boolean heldBy(ServerPlayer player) {
            return player.isUsingItem() && player.getUsedItemHand() == hand && player.getUseItem() == stack
                    && sameStack(player);
        }

        boolean sameStack(ServerPlayer player) {
            return player.getItemInHand(hand) == stack && !stack.isEmpty() && player.getInventory().selected == slot;
        }
    }

    private record Retraction(Use use, Action action) {}

    private static final class Action {
        final SwingshotTarget target;
        final long serial = ++nextSerial;
        final long firedTick;
        final double hookSpeed;
        Phase phase = Phase.FIRE;
        long phaseTick;
        Vec3 hook;
        Vec3 expectedPosition;
        Vec3 expectedVelocity;
        SwingshotMotion motion;

        Action(SwingshotTarget target, long now, Vec3 origin, double hookSpeed) {
            this.target = target;
            this.firedTick = now;
            this.phaseTick = now;
            this.hook = origin;
            this.hookSpeed = hookSpeed;
        }
    }

    private SwingshotServer() {}

    static boolean begin(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        if (stack != player.getItemInHand(hand) || !stack.is(RacMcItems.SWINGSHOT.get())
                || !SwingshotNetwork.supported(player) || !eligible(player)) return false;
        var state = STATES.computeIfAbsent(player, State::new);
        if (!sameOwner(player, state) || state.use != null) return false;
        long now = state.level.getGameTime();
        state.observeHands(player, now);
        state.use = new Use(hand, stack, player.getInventory().selected, now);
        return true;
    }

    static void held(ServerPlayer player, SwingshotNetwork.Held sample) {
        State state = STATES.get(player);
        if (state == null || !sameOwner(player, state)) return;
        Use use = state.use;
        long now = state.level.getGameTime();
        if (use == null || use.hand != sample.hand() || !use.heldBy(player)) return;
        if (sample.cancel()) {
            invalidate(player);
            return;
        }
        if (now <= use.lastHeld || now - use.lastHeld > INPUT_LEASE) return;
        use.lastHeld = now;
        use.directions = sample.directions();
    }

    static void release(ServerPlayer player, ItemStack released) {
        State state = STATES.get(player);
        if (state == null || state.use == null || state.use.stack != released) return;
        Use use = state.use;
        boolean valid = sameOwner(player, state) && use.heldBy(player) && eligible(player)
                && use.action != null && tetherClear(player, use.action);
        end(player, state, use, valid, valid);
        state.use = null;
        state.controlledTick = -1;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void before(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player) stepTick(player);
    }

    static void stepTick(ServerPlayer player) {
        State state = STATES.get(player);
        if (state == null) {
            if (!hasSwingshot(player)) return;
            state = new State(player);
            STATES.put(player, state);
        }
        if (!sameOwner(player, state)) {
            invalidate(player);
            return;
        }
        long now = state.level.getGameTime();
        if (now == state.lastTick) return;
        state.lastTick = now;
        state.controlledTick = -1;
        state.observeHands(player, now);
        if (player.onGround()) state.swingFall = false;
        Use use = state.use;
        if (use == null) {
            stepRetraction(player, state);
            if (now >= state.readyTick && !state.swingFall && state.retracting == null && !hasSwingshot(player)) {
                STATES.remove(player);
            }
            return;
        }
        if (!use.heldBy(player) || now - use.lastHeld > INPUT_LEASE || !eligible(player)) {
            end(player, state, use, false, false);
            clearRetraction(player, state);
            state.use = null;
            if (use.heldBy(player)) player.stopUsingItem();
            return;
        }
        if (use.action == null) {
            if (!use.fired && now >= state.readyTick && now >= use.nextAim) fire(player, state, use, now);
            stepRetraction(player, state);
            return;
        }

        Action action = use.action;
        if (action.expectedPosition != null && (player.position().distanceToSqr(action.expectedPosition) > 1e-8
                || player.getDeltaMovement().distanceToSqr(action.expectedVelocity) > 1e-6)) {
            end(player, state, use, false, false);
            return;
        }
        if (!tetherClear(player, action)) {
            end(player, state, use, true, false);
            return;
        }
        switch (action.phase) {
            case FIRE -> flyHook(player, state, use, now);
            case LATCH -> {
                var kind = action.target.kind();
                if (now - action.phaseTick < SwingshotMotion.latchTicks(kind)
                        || kind == SwingshotTarget.Kind.SWING && now - action.firedTick < SwingshotMotion.SWING_MIN_RELEASE) {
                    broadcast(player, state, use, false);
                    return;
                }
                if (kind == SwingshotTarget.Kind.PULL && player.position().distanceTo(action.target.anchor())
                        <= SwingshotMotion.PULL_MIN_LATCH_DISTANCE) {
                    end(player, state, use, false, false);
                    return;
                }
                action.motion = new SwingshotMotion(kind, player.position(), action.target.anchor(),
                        player.getDeltaMovement(), player.getYRot());
                action.phase = action.target.kind() == SwingshotTarget.Kind.PULL ? Phase.PULL : Phase.SWING;
                action.phaseTick = now;
                move(player, state, use, action.phase == Phase.PULL);
            }
            case PULL, SWING -> move(player, state, use, false);
            case RETRACT, RESET -> throw new IllegalStateException("Terminal phase cannot own a Swingshot action");
        }
    }

    private static void fire(ServerPlayer player, State state, Use use, long now) {
        use.nextAim = now + AIM_INTERVAL;
        Vec3 origin = SwingshotSpace.handOrigin(player, use.hand);
        var candidate = SwingshotAim.select(player.position(), player.getEyePosition(), player.getYRot(),
                player.getXRot(), state.swingFall,
                SwingshotTargets.loadedIn(state.level, player.position(), SwingshotTargets.MAX_QUERY_RADIUS),
                target -> SwingshotSpace.clear(player, SwingshotSpace.lineOrigin(player), target.anchor())
                        && SwingshotSpace.clear(player, origin, target.anchor()));
        if (candidate == null) return;
        double hookSpeed = SwingshotMotion.hookSpeed(candidate.kind(), origin.distanceTo(candidate.anchor()),
                candidate.kind() == SwingshotTarget.Kind.PULL && !player.onGround() && SwingshotSpace.airborneAbove(player, 2),
                now - state.readySince(use.hand));
        use.fired = true;
        use.action = new Action(candidate, now, origin, hookSpeed);
        state.retracting = null; // A new FIRE supersedes a passive old cable in the same frame stream.
        if (candidate.kind() == SwingshotTarget.Kind.SWING) state.readyTick = now + SwingshotMotion.SWING_LOCKOUT;
        broadcast(player, state, use, true);
    }

    private static void flyHook(ServerPlayer player, State state, Use use, long now) {
        Action action = use.action;
        Vec3 remaining = action.target.anchor().subtract(action.hook);
        double stride = action.hookSpeed * SwingshotMotion.STEPS_PER_TICK;
        boolean reaches = remaining.lengthSqr() <= stride * stride;
        Vec3 next = reaches ? action.target.anchor() : action.hook.add(remaining.normalize().scale(stride));
        if (!SwingshotSpace.clear(player, action.hook, next)
                || !SwingshotSpace.clear(player, SwingshotSpace.handOrigin(player, use.hand), next)) {
            end(player, state, use, false, false);
            return;
        }
        action.hook = next;
        if (reaches) {
            action.phase = Phase.LATCH;
            action.phaseTick = now;
            broadcast(player, state, use, true);
        } else {
            broadcast(player, state, use, false);
        }
    }

    private static boolean tetherClear(ServerPlayer player, Action action) {
        var target = action.target;
        double range = SwingshotAim.range(target.kind());
        return sameTarget(player, target)
                && player.position().distanceToSqr(target.anchor()) <= range * range
                && SwingshotSpace.clear(player, SwingshotSpace.lineOrigin(player), target.anchor());
    }

    private static boolean sameTarget(ServerPlayer player, SwingshotTarget target) {
        return SwingshotTargets.resolve(player.serverLevel(), target.identity()).filter(target::equals).isPresent();
    }

    private static void move(ServerPlayer player, State state, Use use, boolean cue) {
        Action action = use.action;
        Vec3 hand = SwingshotSpace.handOrigin(player, use.hand);
        if (!SwingshotSpace.clear(player, hand, action.target.anchor())) {
            end(player, state, use, true, false);
            return;
        }
        for (int step = 0; step < SwingshotMotion.STEPS_PER_TICK; step++) {
            Vec3 requested = action.motion.next(player.position(), player.getYRot(), use.directions);
            if (!SwingshotMotion.bounded(requested) || !SwingshotSpace.swept(player, requested)) {
                end(player, state, use, true, false);
                return;
            }
            Vec3 before = player.position();
            player.move(MoverType.SELF, requested);
            if (!sameOwner(player, state) || state.use != use || use.action != action) return;
            Vec3 actual = player.position().subtract(before);
            player.doCheckFallDamage(actual.x, actual.y, actual.z, player.onGround());
            if (!sameOwner(player, state) || state.use != use || use.action != action) return;
            if (!eligible(player)) {
                end(player, state, use, false, false);
                return;
            }
            boolean blocked = actual.distanceToSqr(requested) > 1e-8;
            Vec3 resolved = blocked ? collisionVelocity(requested, actual) : actual;
            action.motion.resolved(resolved);
            action.expectedPosition = player.position();
            // aiStep still runs while Swingshot owns travel. Publish the exact velocity it will retain.
            action.expectedVelocity = SwingshotMotion.checkpointVelocity(resolved.scale(SwingshotMotion.STEPS_PER_TICK));
            player.setDeltaMovement(action.expectedVelocity);
            player.connection.resetPosition();
            state.controlledTick = state.level.getGameTime();
            if (blocked || !tetherClear(player, action)) {
                end(player, state, use, true, false);
                return;
            }
            if (action.motion.arrived(player.position())) {
                end(player, state, use, true, true);
                return;
            }
        }
        broadcast(player, state, use, cue);
    }

    private static Vec3 collisionVelocity(Vec3 requested, Vec3 actual) {
        // Native steps may lift across a ledge; actual travel is valid, but that lift is not an impulse.
        return new Vec3(retainedAxis(requested.x, actual.x), retainedAxis(requested.y, actual.y),
                retainedAxis(requested.z, actual.z));
    }

    private static double retainedAxis(double requested, double actual) {
        return Math.signum(requested) == Math.signum(actual)
                ? Math.copySign(Math.min(Math.abs(requested), Math.abs(actual)), requested) : 0;
    }

    private static void end(ServerPlayer player, State state, Use use, boolean handoff, boolean retract) {
        Action action = use.action;
        if (action == null) return;
        use.action = null;
        if (!sameOwner(player, state)) return;
        handoff &= action.expectedVelocity != null;
        if (handoff) {
            player.setDeltaMovement(action.motion.releaseVelocity(player.getDeltaMovement()));
            state.swingFall = action.phase == Phase.SWING && !player.onGround();
        }
        Vec3 origin = SwingshotSpace.handOrigin(player, use.hand);
        retract &= action.hook.distanceToSqr(origin) > 1e-8 && SwingshotSpace.clear(player, origin, action.hook);
        action.phase = retract ? Phase.RETRACT : Phase.RESET;
        action.phaseTick = state.level.getGameTime();
        if (retract) state.retracting = new Retraction(use, action);
        broadcastFrame(player, frame(player, state, use, action, false, handoff));
    }

    private static void stepRetraction(ServerPlayer player, State state) {
        Retraction retraction = state.retracting;
        if (retraction == null) return;
        Use use = retraction.use;
        Action action = retraction.action;
        Vec3 origin = SwingshotSpace.handOrigin(player, use.hand);
        Vec3 remaining = origin.subtract(action.hook);
        if (state.level.getGameTime() - action.phaseTick >= SwingshotMotion.MAX_RETRACT_TICKS
                || !use.sameStack(player) || !eligible(player) || !sameTarget(player, action.target)
                || !SwingshotSpace.clear(player, origin, action.hook)
                || remaining.lengthSqr() <= SwingshotMotion.RETRACT_PER_TICK * SwingshotMotion.RETRACT_PER_TICK) {
            clearRetraction(player, state);
            return;
        }
        action.hook = action.hook.add(remaining.normalize().scale(SwingshotMotion.RETRACT_PER_TICK));
        broadcastFrame(player, frame(player, state, use, action, false, false));
    }

    private static void clearRetraction(ServerPlayer player, State state) {
        Retraction retraction = state.retracting;
        if (retraction == null) return;
        state.retracting = null;
        if (!sameOwner(player, state)) return;
        Action action = retraction.action;
        action.phase = Phase.RESET;
        action.phaseTick = state.level.getGameTime();
        broadcastFrame(player, frame(player, state, retraction.use, action, false, false));
    }

    private static boolean eligible(ServerPlayer player) {
        return player.connection instanceof Rac1ClankConnectionAccess access && !access.racmc$clankAwaitingTeleport()
                && player.connection.isAcceptingMessages() && freeContext(player)
                && Float.isFinite(player.getYRot()) && Float.isFinite(player.getXRot())
                && SwingshotSpace.swept(player, Vec3.ZERO) && Rac1ClankNativeCollision.compatible(player);
    }

    private static boolean freeContext(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isFallFlying() && !player.isSleeping()
                && player.getCamera() == player && player.inventoryMenu == player.containerMenu && player.hurtTime == 0
                && !Rac1GoldBoltStage.blocks(player) && !Rac1ClankRuntime.ownsTravel(player) && !WrenchActions.busy(player)
                && !com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.ownsTravel(player);
    }

    private static boolean sameOwner(ServerPlayer player, State state) {
        return state.level == player.level() && state.connection == player.connection;
    }

    private static boolean hasSwingshot(ServerPlayer player) {
        var item = RacMcItems.SWINGSHOT.get();
        return player.getMainHandItem().is(item) || player.getOffhandItem().is(item);
    }

    private static void broadcast(ServerPlayer player, State state, Use use, boolean cue) {
        broadcastFrame(player, frame(player, state, use, use.action, cue, false));
    }

    private static void broadcastFrame(ServerPlayer player, SwingshotFrame frame) {
        SwingshotNetwork.send(player, frame);
        for (ServerPlayer observer : TRACKERS.getOrDefault(player, Set.of())) {
            if (observer.level() == player.level()) SwingshotNetwork.send(observer, frame);
        }
    }

    private static SwingshotFrame frame(ServerPlayer player, State state, Use use, Action action,
                                        boolean cue, boolean handoff) {
        Vec3 velocity = SwingshotMotion.capNative(player.getDeltaMovement());
        return new SwingshotFrame(player.getUUID(), player.getId(), state.level.dimension().location(), action.serial,
                action.phaseTick, state.level.getGameTime(), use.hand, action.phase, action.target.kind(), cue,
                SwingshotSpace.handOrigin(player, use.hand), action.hook, action.target.anchor(),
                (action.phase == Phase.PULL || action.phase == Phase.SWING) && action.expectedPosition != null, handoff,
                player.position(), velocity, player.onGround());
    }

    public static boolean ownsTravel(ServerPlayer player) {
        State state = STATES.get(player);
        return state != null && sameOwner(player, state) && state.use != null && state.use.heldBy(player)
                && state.use.action != null && state.use.action.expectedPosition != null && freeContext(player);
    }

    public static boolean replacesTravel(ServerPlayer player) {
        State state = STATES.get(player);
        // A terminal step can already have moved the native body before Player.travel this tick.
        return state != null && sameOwner(player, state)
                && (state.controlledTick == state.level.getGameTime() || ownsTravel(player));
    }

    public static ServerboundMovePlayerPacket authoritativePacket(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        if (!ownsTravel(player)) return packet;
        return new ServerboundMovePlayerPacket.PosRot(player.getX(), player.getY(), player.getZ(),
                packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()), player.onGround());
    }

    public static boolean floatingCredit(ServerPlayer player) {
        State state = STATES.get(player);
        return state != null && state.controlledTick == state.level.getGameTime() && ownsTravel(player);
    }

    public static void invalidate(ServerPlayer player) {
        State state = STATES.remove(player);
        if (state == null) return;
        clearRetraction(player, state);
        if (state.use != null) {
            end(player, state, state.use, false, false);
            if (state.use.heldBy(player)) player.stopUsingItem();
        }
    }

    @SubscribeEvent
    public static void track(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer player) {
            if (observer.connection == null || !observer.connection.hasChannel(SwingshotFrame.TYPE)) return;
            TRACKERS.computeIfAbsent(player, ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(observer);
            State state = STATES.get(player);
            if (state == null || !sameOwner(player, state)) return;
            if (state.use != null && state.use.action != null) {
                SwingshotNetwork.send(observer, frame(player, state, state.use, state.use.action, false, false));
            } else if (state.retracting != null) {
                var retraction = state.retracting;
                SwingshotNetwork.send(observer, frame(player, state, retraction.use, retraction.action, false, false));
            }
        }
    }

    @SubscribeEvent
    public static void untrack(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer player) {
            Set<ServerPlayer> observers = TRACKERS.get(player);
            if (observers != null && observers.remove(observer) && observers.isEmpty()) TRACKERS.remove(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            invalidate(player);
            TRACKERS.remove(player);
            TRACKERS.values().removeIf(observers -> observers.remove(player) && observers.isEmpty());
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        STATES.keySet().removeIf(player -> player.getServer() == event.getServer());
        TRACKERS.keySet().removeIf(player -> player.getServer() == event.getServer());
    }
}
