package com.github.giannigr.racmc.client.actions;

import com.github.giannigr.racmc.actions.WrenchActions;
import com.github.giannigr.racmc.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.actions.WrenchGroundSwing;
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
        if (level == null || !level.dimension().location().equals(snapshot.dimension())
                || !timely(level, snapshot)
                || !(level.getEntity(snapshot.entityId()) instanceof Player player)
                || !player.getUUID().equals(snapshot.player())) return;
        var prior = STATES.get(snapshot.player());
        if (!snapshot.supersedes(prior == null ? null : prior.snapshot)) return;
        STATES.put(snapshot.player(), new View(snapshot, player, prior));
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
        STATES.entrySet().removeIf(entry -> {
            var state = entry.getValue();
            if (level.getEntity(state.snapshot.entityId()) != state.player
                    || level.getGameTime() - state.snapshot.tick() > 25) return true;
            state.observeHand();
            return false;
        });
    }

    private static boolean timely(ClientLevel level, WrenchGroundNetwork.Snapshot snapshot) {
        long offset = level.getGameTime() - snapshot.tick();
        return offset >= -WrenchGroundNetwork.MAX_SNAPSHOT_AGE
                && offset <= WrenchGroundNetwork.MAX_SNAPSHOT_AGE;
    }

    static Frame frame(Player player, float partialTick) {
        var state = STATES.get(player.getUUID());
        if (state == null || state.player != player || world != player.level()
                || state.snapshot.swing() == null || state.stack == null || state.invalid || !state.handMatches()
                || !timely(world, state.snapshot)) return null;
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
        ItemStack stack;
        ItemStack original;
        int slot;
        boolean invalid;

        View(WrenchGroundNetwork.Snapshot snapshot, Player player, View prior) {
            this.snapshot = snapshot;
            this.player = player;
            if (prior != null && prior.player == player && prior.snapshot.action() == snapshot.action()) {
                previous = prior.snapshot;
                stack = prior.stack;
                original = prior.original;
                slot = prior.slot;
                invalid = prior.invalid;
            } else {
                previous = null;
            }
            observeHand();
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
