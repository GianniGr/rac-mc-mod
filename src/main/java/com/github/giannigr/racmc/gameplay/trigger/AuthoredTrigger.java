package com.github.giannigr.racmc.gameplay.trigger;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * One server-owned binding from an authored input to a typed gameplay action.
 * The level owner installs the binding for a verified profile and supplies loaded-only observations.
 */
public record AuthoredTrigger<A>(Site source, Input input, Predicate<ServerLevel> sourceReady,
                                 List<Site> targets, A action, Receiver<A> receiver, Reset reset) {
    public record Site(ResourceKey<Level> level, ResourceLocation profile, ResourceLocation id) {
        public Site {
            Objects.requireNonNull(level);
            Objects.requireNonNull(profile);
            Objects.requireNonNull(id);
        }
    }

    public enum Reset {
        /** The receiver owns pending work, rearming, and any saved completion. */
        RECEIVER_OWNED,
        /** Accept once for this saved level, profile and source. */
        PERSISTENT_LATCH,
        /** A successful input and its first accepted receiver phase are saved in one record. */
        PERSISTENT_PHASE
    }

    public static final int UNTRIGGERED = -1;
    public static final int INCOMPATIBLE_PHASE = -2;

    @FunctionalInterface
    public interface Input {
        /** Match the authored shape and additional eligibility without changing source or receiver state. */
        boolean matches(ServerLevel level, ServerPlayer player);
    }

    @FunctionalInterface
    public interface Receiver<A> {
        /**
         * Verify readiness and accept the entire target group, or return false without publication.
         * The receiver owns physical motion and its collision, art and cue publication. For a
         * persistent phase this is a read-only preflight; publish only after the phase is accepted.
         */
        boolean tryAccept(ServerLevel level, ServerPlayer player, List<Site> targets, A action);
    }

    public AuthoredTrigger {
        Objects.requireNonNull(source);
        Objects.requireNonNull(input);
        Objects.requireNonNull(sourceReady);
        Objects.requireNonNull(action);
        Objects.requireNonNull(receiver);
        Objects.requireNonNull(reset);
        targets = List.copyOf(targets);
        if (targets.isEmpty() || targets.stream().distinct().count() != targets.size()
                || targets.stream().anyMatch(target -> !target.level.equals(source.level)
                        || !target.profile.equals(source.profile) || target.equals(source))) {
            throw new IllegalArgumentException("Invalid trigger targets for " + source);
        }
    }

    /**
     * Evaluate authoritative players in the owning level's server tick. A refused offer can be
     * retried while the input is held; acceptance of a latch consumes the edge until world reset.
     */
    public boolean offer(ServerLevel level, List<ServerPlayer> players) {
        return reset != Reset.PERSISTENT_PHASE && offer(level, players, UNTRIGGERED);
    }

    public boolean offerPhase(ServerLevel level, List<ServerPlayer> players, int firstPhase) {
        return reset == Reset.PERSISTENT_PHASE && firstPhase > 0 && offer(level, players, firstPhase);
    }

    private boolean offer(ServerLevel level, List<ServerPlayer> players, int firstPhase) {
        if (players.isEmpty() || !canChange(level)) return false;
        var latch = reset == Reset.RECEIVER_OWNED ? null : TriggerLatches.get(level);
        if (latch != null && (reset == Reset.PERSISTENT_PHASE ? latch.hasRecord(source) : latch.contains(source))) {
            return false;
        }
        for (var player : players) {
            if (player.level() != level || !player.isAlive() || player.isSpectator() || !input.matches(level, player)
                    || !receiver.tryAccept(level, player, targets, action)) continue;
            if (firstPhase > 0) latch.acceptPhase(source, targets, firstPhase);
            else if (latch != null) latch.accept(source);
            return true;
        }
        return false;
    }

    /** Read accepted state during restore, after the owning adapter has verified the same binding. */
    public boolean latched(ServerLevel level) {
        return reset == Reset.PERSISTENT_LATCH && owns(level) && TriggerLatches.get(level).contains(source);
    }

    public int acceptedPhase(ServerLevel level) {
        return reset == Reset.PERSISTENT_PHASE && owns(level)
                ? TriggerLatches.get(level).phase(source, targets) : INCOMPATIBLE_PHASE;
    }

    /** A continuation consumes no new player edge. Failure preserves the exact prior phase. */
    public boolean advancePhase(ServerLevel level, int previous, int next, BooleanSupplier clear) {
        if (reset != Reset.PERSISTENT_PHASE || previous < 1 || next <= previous || !canChange(level)) return false;
        var state = TriggerLatches.get(level);
        if (state.phase(source, targets) != previous || !clear.getAsBoolean()) return false;
        state.acceptPhase(source, targets, next);
        return true;
    }

    private boolean canChange(ServerLevel level) {
        return owns(level) && level.tickRateManager().runsNormally() && sourceReady.test(level);
    }

    private boolean owns(ServerLevel level) {
        return level.getServer().isSameThread() && level.dimension().equals(source.level);
    }
}
