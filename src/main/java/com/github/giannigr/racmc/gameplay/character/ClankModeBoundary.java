package com.github.giannigr.racmc.gameplay.character;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.O2_MASK_ITEM;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.PoseLink;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ClankModeSources.Section;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cuboid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import java.util.Optional;
import java.util.function.IntPredicate;

/** Source-space decisions only; the existing body/placement owner would apply any fitted transition. */
public final class ClankModeBoundary {
    private ClankModeBoundary() {}

    public enum Body { RATCHET, CLANK, OTHER }
    public enum Action {
        ENTER_CLANK, RETURN_TO_RATCHET, ALREADY_RATCHET, ALREADY_CLANK, RESTORE_PENDING, COMPETING_BODY, INVALID_POSE
    }

    public record Decision(Action action, Optional<Cuboid> destination) {}

    public static Decision relocation(Section section, IntPredicate ownsItem, boolean missionDone,
                                      boolean alreadyVisited, Body current, Optional<Body> restoring) {
        if (restoring.isPresent()) return unchanged(Action.RESTORE_PENDING);
        if (current == Body.OTHER) return unchanged(Action.COMPETING_BODY);
        // The retail controller has a separate +8 sentinel guard before either relocation.
        if (section.firstClank().cuboidIndex() == -1) return unchanged(Action.INVALID_POSE);
        if (ownsItem.test(O2_MASK_ITEM)) {
            return current == Body.CLANK ? relocate(Action.RETURN_TO_RATCHET, section.ratchetReturn())
                    : unchanged(Action.ALREADY_RATCHET);
        }
        if (current == Body.CLANK && alreadyVisited) return unchanged(Action.ALREADY_CLANK);
        var selected = !missionDone && section.alternateClank().cuboidIndex() != -1
                ? section.firstClank() : section.alternateClank();
        return relocate(Action.ENTER_CLANK, selected);
    }

    public enum Command {
        FOLLOW(1, 3), WAIT(2, 4), ATTACK(3, 5), SEEK_PAD(4, 7);

        private final int word;
        private final int nextState;

        Command(int word, int nextState) {
            this.word = word;
            this.nextState = nextState;
        }

        public int word() { return word; }
    }

    public record ReceiverOrder(Command command, int nextState, boolean resetSubstate) {}

    /** ReRAC ae1e343 blarg_gadgetbot.rs: receiver distances are RaC XY and absolute Z in source units. */
    public static Optional<ReceiverOrder> receive(int commandWord, int state, Point heroFeet, Point botPosition) {
        double x = (double) heroFeet.x() - botPosition.x();
        double y = (double) heroFeet.y() - botPosition.y();
        double z = (double) heroFeet.z() - botPosition.z();
        if (state < 2 || state > 7 || !(x * x + y * y < 16 * 16 && Math.abs(z) < 1.5)) {
            return Optional.empty();
        }
        for (var command : Command.values()) {
            if (command.word == commandWord) {
                boolean reset = switch (command) {
                    case FOLLOW, ATTACK -> state != command.nextState;
                    case WAIT -> false;
                    case SEEK_PAD -> true;
                };
                return Optional.of(new ReceiverOrder(command, command.nextState, reset));
            }
        }
        return Optional.empty();
    }

    private static Decision relocate(Action action, PoseLink selected) {
        return selected.pose().isPresent() ? new Decision(action, selected.pose()) : unchanged(Action.INVALID_POSE);
    }

    private static Decision unchanged(Action action) {
        return new Decision(action, Optional.empty());
    }
}
