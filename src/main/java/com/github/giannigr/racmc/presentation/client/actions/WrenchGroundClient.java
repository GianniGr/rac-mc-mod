package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundSwing;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Short-lived authority snapshots, bound to this level, entity and observed hand. */
final class WrenchGroundClient {
    private static final long MAX_AGE = WrenchGroundNetwork.MAX_SNAPSHOT_AGE;
    private static final Map<UUID, View> STATES = new HashMap<>();
    private static ClientLevel world;
    private static long presentationTick;

    private WrenchGroundClient() {}

    static boolean supported(Minecraft mc) {
        var connection = mc.getConnection();
        return connection != null && connection.hasChannel(WrenchGroundNetwork.Press.TYPE)
                && connection.hasChannel(WrenchGroundNetwork.Snapshot.TYPE);
    }

    static void receive(WrenchGroundNetwork.Snapshot snapshot) {
        receive(Minecraft.getInstance().level, snapshot);
    }

    static void receive(ClientLevel level, WrenchGroundNetwork.Snapshot snapshot) {
        setWorld(level);
        if (level == null || !level.dimension().location().equals(snapshot.dimension())) return;
        long worldTick = level.getGameTime();
        long ageAtReceipt = worldTick - snapshot.tick();
        if (ageAtReceipt < -MAX_AGE || ageAtReceipt > MAX_AGE
                || !(level.getEntity(snapshot.entityId()) instanceof Player player)
                || !player.getUUID().equals(snapshot.player())) return;
        var prior = STATES.get(snapshot.player());
        if (prior != null && prior.player != player) prior = null;
        if (!snapshot.supersedes(prior == null ? null : prior.snapshot)) return;
        if (prior != null) prior.observeTime(worldTick);
        STATES.put(snapshot.player(), new View(snapshot, player, prior, ageAtReceipt));
    }

    static void setWorld(ClientLevel level) {
        if (world == level) return;
        STATES.clear();
        world = level;
        presentationTick = 0;
    }

    static void tick(ClientLevel level) {
        setWorld(level);
        if (level == null) return;
        presentationTick++;
        long worldTick = level.getGameTime();
        STATES.entrySet().removeIf(entry -> {
            var state = entry.getValue();
            if (level.getEntity(state.snapshot.entityId()) != state.player) return true;
            // Keep the accepted snapshot for ordering, even after it stops drawing. A
            // backward world-clock correction must not make an older packet new again.
            state.observeTime(worldTick);
            state.observeHand();
            return false;
        });
    }

    static Frame frame(Player player, float partialTick) {
        var state = STATES.get(player.getUUID());
        if (state == null || state.player != player || world != player.level()) return null;
        // A time-sync packet can update the level even when this frame runs no client tick.
        state.observeTime(world.getGameTime());
        if (!state.fresh() || state.snapshot.swing() == null || state.stack == null
                || state.invalid || !state.handMatches()) return null;
        var snapshot = state.snapshot;
        double age = snapshot.age();
        if (state.previous != null && state.previous.action() == snapshot.action()
                && state.previous.tick() + 1 == snapshot.tick()) {
            // Network tasks can run before the next client tick. Hold the predecessor
            // until that tick is reached, then interpolate only during that tick.
            if (presentationTick < state.presentationTick) {
                return new Frame(state.previous, state.previous.age());
            }
            if (presentationTick == state.presentationTick) {
                age -= WrenchGroundSwing.UPDATES_PER_TICK * (1 - Math.clamp(partialTick, 0, 1));
                if (age < 0 && state.previous.swing() != snapshot.swing()) {
                    snapshot = state.previous;
                    age = state.snapshot.outgoingAge() + age + 1;
                }
            }
        }
        return new Frame(snapshot, Math.max(0, age));
    }

    record Frame(WrenchGroundNetwork.Snapshot snapshot, double age) {
        WrenchGroundSwing swing() { return snapshot.swing(); }
    }

    private static final class View {
        final WrenchGroundNetwork.Snapshot snapshot;
        final WrenchGroundNetwork.Snapshot previous;
        final Player player;
        final long presentationTick = WrenchGroundClient.presentationTick + 1;
        long lastFreshTick;
        ItemStack stack;
        ItemStack original;
        int slot;
        boolean invalid;

        View(WrenchGroundNetwork.Snapshot snapshot, Player player, View prior, long ageAtReceipt) {
            this.snapshot = snapshot;
            this.player = player;
            lastFreshTick = presentationTick + MAX_AGE - ageAtReceipt;
            if (prior != null && prior.player == player && prior.snapshot.action() == snapshot.action()) {
                previous = prior.fresh() ? prior.snapshot : null;
                stack = prior.stack;
                original = prior.original;
                slot = prior.slot;
                invalid = prior.invalid;
            } else {
                previous = null;
            }
            observeHand();
        }

        void observeTime(long worldTick) {
            long age = worldTick - snapshot.tick();
            // Client ticks spend the remaining grace; a forward world sync can spend
            // it faster, but a backward sync cannot extend the presentation deadline.
            if (age >= -MAX_AGE) {
                long now = WrenchGroundClient.presentationTick;
                // A still-timely snapshot starts its grace on its scheduled tick.
                // An already stale world timestamp retires it immediately.
                long anchor = age > MAX_AGE ? now : Math.max(now, presentationTick);
                lastFreshTick = Math.min(lastFreshTick, anchor + MAX_AGE - age);
            }
        }

        boolean fresh() {
            return WrenchGroundClient.presentationTick <= lastFreshTick;
        }

        void observeHand() {
            if (snapshot.swing() == null || invalid) return;
            if (stack != null) {
                invalid = !handMatches();
            } else if (WrenchActions.isWrench(player.getMainHandItem())
                    && (player.getMainArm() == HumanoidArm.LEFT) == snapshot.left()) {
                stack = player.getMainHandItem();
                original = stack.copy();
                slot = player.getInventory().selected;
                invalid = !handMatches();
            }
        }

        boolean handMatches() {
            return snapshot.swing() == null || player.isAlive() && !player.isRemoved()
                    && WrenchActions.isWrench(stack) && player.getMainHandItem() == stack
                    && ItemStack.matches(stack, original)
                    && (player.getMainArm() == HumanoidArm.LEFT) == snapshot.left()
                    && (!(player instanceof net.minecraft.client.player.LocalPlayer)
                        || player.getInventory().selected == slot && player.onGround()
                            && !player.isShiftKeyDown() && !player.isUsingItem());
        }
    }
}
