package com.github.giannigr.racmc.gameplay.weapons.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.PyrocitorItem;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal.Kind;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class PyrocitorServer {
    private static final Map<ServerPlayer, Input> INPUT = new IdentityHashMap<>();
    private static long revision;

    private static final class Input {
        final ServerLevel level;
        boolean held;
        long draw = Long.MIN_VALUE;
        long attempt = Long.MIN_VALUE;
        long lastSample = Long.MIN_VALUE;
        Pull pull;

        Input(ServerPlayer owner) {
            level = owner.serverLevel();
            held = hasWeapon(owner);
        }
    }

    private static final class Pull {
        final ItemStack stack;
        final int slot;
        final long start;
        final GameType mode;
        final boolean creative;
        final boolean gold;
        long session;
        boolean empty;

        Pull(ServerPlayer owner, ItemStack stack, long start) {
            this.stack = stack;
            this.start = start;
            slot = owner.getInventory().selected;
            mode = owner.gameMode.getGameModeForPlayer();
            creative = owner.getAbilities().instabuild;
            gold = Rac1GoldWeaponVariants.isGoldForUse(owner, Rac1GoldWeapon.PYROCITOR, stack);
        }
    }

    private PyrocitorServer() {}

    public static void press(ServerPlayer player, ItemStack stack) {
        var level = player.serverLevel();
        if (!valid(player, level) || !hasWeapon(player) || player.getMainHandItem() != stack
                || player.isUsingItem()) return;
        var input = input(player);
        long tick = level.getGameTime();
        if (input.attempt == tick || input.lastSample == tick) return;
        input.attempt = tick;
        var pull = new Pull(player, stack, tick);
        boolean dry = withoutAmmo(player);
        var sample = dry ? null : PyrocitorFlame.prepare(player, level, pull.gold);
        if (!dry && sample == null) return;
        player.startUsingItem(InteractionHand.MAIN_HAND);
        if (INPUT.get(player) != input || level.getGameTime() != tick || !ownsUse(player, input, pull)) return;
        input.pull = pull;
        if (dry) runDry(player, input, pull);
        else commit(player, input, pull, sample, true, tick);
    }

    public static void hold(ServerPlayer player, ItemStack stack) {
        var input = INPUT.get(player);
        var pull = input == null ? null : input.pull;
        if (pull == null || pull.stack != stack || !ownsUse(player, input, pull) || pull.empty) return;
        long tick = input.level.getGameTime();
        if (input.lastSample == tick) return;
        if (tick - input.lastSample != 1) {
            finish(player, input, true);
            return;
        }
        boolean charge = chargeDue(tick - pull.start);
        if (charge && withoutAmmo(player)) {
            runDry(player, input, pull);
            return;
        }
        var sample = PyrocitorFlame.prepare(player, input.level, pull.gold);
        if (sample == null) {
            finish(player, input, true);
            return;
        }
        commit(player, input, pull, sample, charge, tick);
    }

    // At 20 Hz the original 10/60-second quanta start on ticks 0, 4, 7, 10, ...
    static boolean chargeDue(long elapsed) {
        return elapsed == 0 || elapsed > 0 && elapsed * 3 / 10 != (elapsed - 1) * 3 / 10;
    }

    private static void commit(ServerPlayer player, Input input, Pull pull, PyrocitorFlame.Sample sample,
                               boolean charge, long tick) {
        BooleanSupplier current = () -> INPUT.get(player) == input && input.pull == pull
                && input.level.getGameTime() == tick && ownsUse(player, input, pull)
                && sample.clearMuzzle(player, input.level);
        boolean accepted = FireService.fire(() -> PyrocitorAmmo.reserve(player, charge),
                new FireService.ProjectileFactory<PyrocitorFlame.Sample>() {
                    @Override public PyrocitorFlame.Sample prepare() { return sample; }
                    @Override public boolean admit(PyrocitorFlame.Sample prepared) {
                        return current.getAsBoolean();
                    }
                    @Override public void discard(PyrocitorFlame.Sample discarded) {
                        // The immutable contact sample was never spawned.
                    }
                }, admitted -> {
                    input.lastSample = tick;
                    if (!admitted.deliver(current)) {
                        finishIfCurrent(player, input, pull);
                        return;
                    }
                    long edge = ++revision;
                    if (pull.session == 0) pull.session = edge;
                    PyrocitorSignal.send(player, input.level, Kind.SAMPLE, edge, pull.session,
                            admitted.muzzle(), admitted.end(), pull.gold);
                });
        if (!accepted) finishIfCurrent(player, input, pull);
    }

    private static void finishIfCurrent(ServerPlayer player, Input input, Pull pull) {
        if (INPUT.get(player) == input && input.pull == pull) finish(player, input, true);
    }

    public static void release(ServerPlayer player, ItemStack stack) {
        var input = INPUT.get(player);
        if (input != null && input.pull != null && input.pull.stack == stack) finish(player, input, false);
    }

    private static boolean hasWeapon(ServerPlayer player) {
        return player.getMainHandItem().getItem() instanceof PyrocitorItem;
    }

    private static boolean withoutAmmo(ServerPlayer player) {
        return !player.getAbilities().instabuild && PyrocitorAmmo.count(player) == 0;
    }

    private static boolean valid(ServerPlayer player, ServerLevel level) {
        return player.level() == level && level.getServer().isSameThread() && !player.hasDisconnected()
                && player.isAlive() && !player.isRemoved() && !player.isSpectator();
    }

    private static boolean ownsUse(ServerPlayer player, Input input, Pull pull) {
        return valid(player, input.level) && !pull.stack.isEmpty() && pull.stack == player.getMainHandItem()
                && pull.slot == player.getInventory().selected && player.isUsingItem()
                && player.getUseItemRemainingTicks() > 0
                && player.getUsedItemHand() == InteractionHand.MAIN_HAND && player.getUseItem() == pull.stack
                && pull.mode == player.gameMode.getGameModeForPlayer()
                && pull.creative == player.getAbilities().instabuild;
    }

    private static void runDry(ServerPlayer player, Input input, Pull pull) {
        stopSession(player, input, pull);
        pull.empty = true; // hold-to-use packets must not replay the dry click
        edge(player, input, Kind.DRY, 0);
    }

    private static void stopSession(ServerPlayer player, Input input, Pull pull) {
        if (pull.session == 0) return;
        edge(player, input, Kind.STOP, pull.session);
        pull.session = 0;
    }

    private static void finish(ServerPlayer player, Input input, boolean stopNativeUse) {
        var pull = input.pull;
        if (pull == null) return;
        input.pull = null;
        stopSession(player, input, pull);
        if (stopNativeUse && player.getUseItem() == pull.stack) player.stopUsingItem();
    }

    private static void edge(ServerPlayer player, Input input, Kind kind, long session) {
        var position = player.position();
        PyrocitorSignal.send(player, input.level, kind, ++revision, session, position, position, false);
    }

    private static Input input(ServerPlayer player) {
        var current = INPUT.get(player);
        if (current != null && current.level == player.level()) return current;
        if (current != null) finish(player, current, true);
        var input = new Input(player);
        INPUT.put(player, input);
        return input;
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var input = input(player);
        long tick = input.level.getGameTime();
        var pull = input.pull;
        if (pull != null && (!ownsUse(player, input, pull)
                || !pull.empty && tick - input.lastSample > 1)) finish(player, input, true);
        boolean held = hasWeapon(player);
        if (!valid(player, input.level)) {
            input.held = held;
            input.draw = Long.MIN_VALUE;
            return;
        }
        if (held != input.held) {
            input.held = held;
            input.draw = held ? tick : Long.MIN_VALUE;
            if (held) edge(player, input, Kind.DRAW_START, 0);
        } else if (input.draw != Long.MIN_VALUE) {
            long elapsed = tick - input.draw;
            // Sequence 0 has two distinct crossings of slot 3, at key16 208 and 224.
            if (elapsed == 4 || elapsed == 5) edge(player, input, Kind.DRAW_FINISH, 0);
            if (elapsed >= 5) input.draw = Long.MIN_VALUE;
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) detach(player);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) detach(player);
    }

    private static void detach(ServerPlayer player) {
        var input = INPUT.remove(player);
        if (input != null) finish(player, input, false);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        INPUT.keySet().removeIf(player -> player.getServer() == event.getServer());
    }
}
