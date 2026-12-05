package com.github.giannigr.racmc.gameplay.weapons.taunter;

import com.github.giannigr.racmc.RacMcConstants;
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
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class TaunterUse {
    // Whistles occupy one source cue at a time; the clock is independent of client media.
    private static final int[] WHISTLE_TICKS = {12, 23, 19, 24, 32, 22};
    static final int WHISTLES = WHISTLE_TICKS.length;
    private static final int RETRY_TICKS = 6;
    private static final int PRESS_GUARD = 10;
    private static final Map<ServerPlayer, Input> INPUT = new IdentityHashMap<>();

    private static final class Input {
        final ServerLevel level;
        long lastPress = Long.MIN_VALUE / 2;
        int nextCue;
        Pull pull;

        Input(ServerLevel level) { this.level = level; }
    }

    private static final class Pull {
        final ItemStack stack;
        final int slot;
        final GameType mode;
        long lastTick;
        long whistle;
        long ends;
        boolean sounding;

        Pull(ServerPlayer owner, ItemStack stack, long now) {
            this.stack = stack;
            slot = owner.getInventory().selected;
            mode = owner.gameMode.getGameModeForPlayer();
            lastTick = now;
        }
    }

    private TaunterUse() {}

    static boolean begin(ServerPlayer owner, ItemStack stack) {
        var level = owner.serverLevel();
        if (!canUse(owner, level) || owner.getMainHandItem() != stack || stack.isEmpty()
                || !(stack.getItem() instanceof TaunterItem) || owner.isUsingItem()) return false;
        var input = INPUT.get(owner);
        if (input == null || input.level != level) {
            input = new Input(level);
            INPUT.put(owner, input);
        }
        long now = level.getGameTime();
        if (input.pull != null || now - input.lastPress < PRESS_GUARD) return false;
        input.lastPress = now;
        owner.startUsingItem(InteractionHand.MAIN_HAND);
        var pull = new Pull(owner, stack, now);
        if (INPUT.get(owner) != input || !holds(owner, input, pull)) return false;
        input.pull = pull;
        whistle(owner, input, pull, now);
        return true;
    }

    static void advance(ServerPlayer owner, ItemStack stack) {
        var input = INPUT.get(owner);
        var pull = input == null ? null : input.pull;
        if (pull == null || pull.stack != stack || !holds(owner, input, pull)) return;
        long now = input.level.getGameTime();
        if (now == pull.lastTick) return;
        if (now - pull.lastTick != 1) {
            finish(owner, input, true);
            return;
        }
        pull.lastTick = now;
        if (now >= pull.ends + RETRY_TICKS) {
            whistle(owner, input, pull, now);
        } else if (now < pull.ends) {
            long age = now - pull.whistle;
            boolean ring = crossing(age, 10);
            if (ring || crossing(age, 4)) {
                sample(owner, input, pull, now, crossing(age, 4), ring, TaunterFrame.NO_CUE);
            }
        } else if (pull.sounding) {
            pull.sounding = false;
            TaunterFrame.send(owner, input.level, false, TaunterFrame.STOP);
        }
    }

    /** Convert a 60 Hz periodic edge to 20 Hz without losing its fractional remainder. */
    static boolean crossing(long age, int period) {
        return age == 0 || age > 0 && age * 3 / period != (age - 1) * 3 / period;
    }

    private static void whistle(ServerPlayer owner, Input input, Pull pull, long now) {
        int cue = input.nextCue;
        input.nextCue = (cue + 1) % WHISTLE_TICKS.length;
        pull.whistle = now;
        pull.ends = now + WHISTLE_TICKS[cue];
        pull.sounding = true;
        sample(owner, input, pull, now, true, true, cue);
    }

    private static void sample(ServerPlayer owner, Input input, Pull pull, long now, boolean lure, boolean ring, int cue) {
        var position = owner.position();
        float yaw = owner.getYRot();
        BooleanSupplier current = () -> INPUT.get(owner) == input && input.pull == pull
                && input.level.getGameTime() == now && holds(owner, input, pull)
                && owner.position().equals(position) && owner.getYRot() == yaw;
        if (lure) TaunterContacts.pulse(owner, input.level, pull.stack, pull.mode, current);
        if (current.getAsBoolean()) {
            if (ring || cue != TaunterFrame.NO_CUE) TaunterFrame.send(owner, input.level, ring, cue);
        }
        else if (INPUT.get(owner) == input && input.pull == pull) finish(owner, input, true);
    }

    static boolean canUse(ServerPlayer owner, ServerLevel level) {
        return owner.level() == level && level.getServer().isSameThread() && !owner.hasDisconnected()
                && owner.isAlive() && !owner.isRemoved() && !owner.isSpectator() && !owner.isSleeping();
    }

    private static boolean holds(ServerPlayer owner, Input input, Pull pull) {
        return canUse(owner, input.level) && !pull.stack.isEmpty() && owner.getMainHandItem() == pull.stack
                && owner.getInventory().selected == pull.slot && owner.gameMode.getGameModeForPlayer() == pull.mode
                && owner.isUsingItem() && owner.getUsedItemHand() == InteractionHand.MAIN_HAND
                && owner.getUseItem() == pull.stack && owner.getUseItemRemainingTicks() > 0;
    }

    static void release(ServerPlayer owner, ItemStack stack) {
        var input = INPUT.get(owner);
        if (input != null && input.pull != null && input.pull.stack == stack) finish(owner, input, false);
    }

    private static void finish(ServerPlayer owner, Input input, boolean stopNativeUse) {
        var pull = input.pull;
        if (pull == null) return;
        input.pull = null;
        if (pull.sounding) TaunterFrame.send(owner, input.level, false, TaunterFrame.STOP);
        if (stopNativeUse && owner.getUseItem() == pull.stack) owner.stopUsingItem();
    }

    @SubscribeEvent public static void playerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        var input = INPUT.get(owner);
        if (input == null) return;
        var pull = input.pull;
        long now = input.level.getGameTime();
        if (pull != null && (!holds(owner, input, pull) || now - pull.lastTick > 1)) finish(owner, input, true);
        if (!canUse(owner, input.level) || (input.pull == null && !(owner.getMainHandItem().getItem() instanceof TaunterItem)
                && now - input.lastPress >= PRESS_GUARD)) INPUT.remove(owner);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) INPUT.remove(owner);
    }

    @SubscribeEvent public static void levelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) TaunterContacts.expire(level);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        INPUT.keySet().removeIf(owner -> owner.serverLevel().getServer() == event.getServer());
        TaunterContacts.clear(event.getServer());
    }
}
