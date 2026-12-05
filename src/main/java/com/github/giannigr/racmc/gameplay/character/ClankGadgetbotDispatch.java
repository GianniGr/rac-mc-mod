package com.github.giannigr.racmc.gameplay.character;

import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.Body;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.Command;
import com.github.giannigr.racmc.gameplay.character.ClankModeBoundary.ReceiverOrder;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.BotPad;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.Gadgetbot;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.StationGroup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Single-dispatch witness for one authored 1302 pad and one of its class 0x404 targets.
 * A caller supplies the existing owner's loaded observations. This boundary cannot load actors,
 * move a body, or apply a target state, mission, or effect.
 */
public final class ClankGadgetbotDispatch {
    private static final int GATE_CLASS = 0x404;
    private static final int PAD_LISTENING = 1;
    private static final int BOT_MERGING = 8;

    public record Scope(StationGroup group, UUID installation, long attempt, UUID owner) {
        public Scope {
            Objects.requireNonNull(group);
            Objects.requireNonNull(installation);
            Objects.requireNonNull(owner);
            if (attempt < 0) throw new IllegalArgumentException("Invalid Gadgetbot attempt");
        }
    }

    public record Instance(Rac1ClankModeSources source, Moby placement, long incarnation) {
        public Instance {
            Objects.requireNonNull(source);
            Objects.requireNonNull(placement);
            if (incarnation < 0) throw new IllegalArgumentException("Invalid MOBY incarnation");
        }
    }

    /** A completed merge observed by the loaded owner; entering state 8 alone is insufficient. */
    public record Merge(Dispatch dispatch, Instance destination) {}

    public record Loaded(Scope scope, boolean admitted, Body body, boolean restoring, Point heroFeet,
                         Instance bot, int botState, Point botPosition, Instance pad, int padState,
                         Instance target, int targetState, Optional<Merge> completedMerge) {}

    public static final class Dispatch {
        private final ReceiverOrder order;
        private final Instance bot;
        private final Instance pad;

        private Dispatch(ReceiverOrder order, Instance bot, Instance pad) {
            this.order = order;
            this.bot = bot;
            this.pad = pad;
        }

        public ReceiverOrder order() { return order; }
        public Instance bot() { return bot; }
        public Instance pad() { return pad; }
    }

    public record GateTransition(Instance target, int fromState, int toState) {}
    public record AcceptedArrival(Dispatch dispatch, int remaining, Optional<GateTransition> gate) {}

    private final Gadgetbot bot;
    private final BotPad pad;
    private final Moby gate;
    private final StationGroup group;
    private final UUID installation;
    private final Supplier<Optional<Loaded>> live;
    private final Thread ownerThread = Thread.currentThread();
    private long latestAttempt = -1;
    private Loaded admission;
    private Dispatch pending;
    private boolean consumed;
    private int remaining;

    /** Keep one instance per witness for the installation; attempt numbers must increase on reset. */
    public ClankGadgetbotDispatch(Gadgetbot bot, BotPad pad, int targetSlot, UUID installation,
                                  Supplier<Optional<Loaded>> live) {
        var target = pad.targetSlots().get(targetSlot).orElseThrow(
                () -> new IllegalArgumentException("Pad target slot is empty"));
        if (!(bot.stationSearch() instanceof StationGroup search) || bot.source() != pad.source()
                || search.source() != pad.source() || !search.orderedMembers().contains(pad.placement())
                || pad.targetSlots().getFirst().isEmpty() || target.classId() != GATE_CLASS || pad.required() < 1) {
            throw new IllegalArgumentException("Expected a scoped 1302 pad with an authored 0x404 target");
        }
        this.bot = bot;
        this.pad = pad;
        this.gate = target;
        this.group = search;
        this.installation = Objects.requireNonNull(installation);
        this.live = Objects.requireNonNull(live);
    }

    public boolean admit(Scope scope) {
        if (Thread.currentThread() != ownerThread || scope.attempt() <= latestAttempt
                || !group.equals(scope.group()) || !installation.equals(scope.installation())) return false;
        var loaded = observe(scope);
        if (loaded.isEmpty()) return false;
        admission = loaded.orElseThrow();
        latestAttempt = scope.attempt();
        remaining = pad.required();
        pending = null;
        consumed = false;
        return true;
    }

    public Optional<Dispatch> dispatch(Scope scope) {
        if (Thread.currentThread() != ownerThread || pending != null || consumed) return Optional.empty();
        return current(scope).flatMap(loaded -> ClankModeBoundary.receive(
                Command.SEEK_PAD.word(), loaded.botState(), loaded.heroFeet(), loaded.botPosition())
                .map(order -> {
                    pending = new Dispatch(order, loaded.bot(), loaded.pad());
                    return pending;
                }));
    }

    /** Verify and commit on the same thread, using the current loaded owner rather than a caller's count. */
    public Optional<AcceptedArrival> acceptArrival(Scope scope, Dispatch dispatch) {
        if (Thread.currentThread() != ownerThread || dispatch == null || dispatch != pending) return Optional.empty();
        var observation = current(scope);
        if (observation.isEmpty()) return Optional.empty();
        var loaded = observation.orElseThrow();
        if (loaded.botState() != BOT_MERGING || loaded.completedMerge().filter(merge ->
                merge.dispatch() == dispatch && merge.destination().equals(loaded.pad())).isEmpty()) {
            return Optional.empty();
        }

        remaining--;
        pending = null;
        consumed = true;
        var transition = remaining == 0 && loaded.targetState() == 1
                ? Optional.of(new GateTransition(loaded.target(), 1, 2)) : Optional.<GateTransition>empty();
        return Optional.of(new AcceptedArrival(dispatch, remaining, transition));
    }

    /** End an unloaded or reset attempt without turning an in-flight seek into an arrival. */
    public boolean retire(Scope scope) {
        if (Thread.currentThread() != ownerThread || admission == null || !admission.scope().equals(scope)) return false;
        admission = null;
        pending = null;
        return true;
    }

    public int remaining() { return remaining; }

    private Optional<Loaded> current(Scope scope) {
        if (admission == null || !admission.scope().equals(scope)) return Optional.empty();
        return observe(scope).filter(loaded -> admission.bot().equals(loaded.bot())
                && admission.pad().equals(loaded.pad()) && admission.target().equals(loaded.target()));
    }

    private Optional<Loaded> observe(Scope scope) {
        return live.get().filter(loaded -> loaded.admitted() && scope.equals(loaded.scope())
                && loaded.body() == Body.CLANK && !loaded.restoring() && loaded.padState() == PAD_LISTENING
                && matches(loaded.bot(), bot.placement()) && matches(loaded.pad(), pad.placement())
                && matches(loaded.target(), gate));
    }

    private boolean matches(Instance instance, Moby placement) {
        return instance != null && instance.source() == group.source() && placement.equals(instance.placement());
    }
}
